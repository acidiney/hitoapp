package app.hito.android.core

import android.content.Context
import app.hito.android.player.ExoPlaybackEngine
import app.hito.android.player.HitoPlayer
import app.hito.android.player.SharedPrefsKeyValueStore
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.PinnedPlaylists
import app.hito.kit.catalog.Playlist
import app.hito.kit.connection.FoundServer
import app.hito.kit.connection.NextStep
import app.hito.kit.connection.ServerAddress
import app.hito.kit.connection.ServerAddressInput
import app.hito.kit.connection.ServerConnection
import app.hito.kit.copies.PhoneCopyStore
import app.hito.kit.library.RecentSearches
import app.hito.kit.playback.KeyValueStore
import app.hito.kit.plugins.PluginSignIn
import app.hito.kit.session.AccountSession
import app.hito.kit.session.SignedIn
import app.hito.kit.session.UnlockResult
import app.hito.kit.session.User
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AppModel(
    private val store: ServerStore,
    val keyValueStore: KeyValueStore,
    private val playerFactory: (api: HitoAPI, account: String, artworkCache: ArtworkCache, store: KeyValueStore) -> HitoPlayer,
    private val connection: ServerConnection = ServerConnection(),
    private val account: AccountSession = AccountSession(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val phoneRoot: File? = null,
    private val coverRoot: File? = null,
    private val playable: suspend (File) -> Boolean = PhoneAudio::plays
) {
    constructor(context: Context) : this(
        store = ServerStore(context.applicationContext),
        keyValueStore = SharedPrefsKeyValueStore(context.applicationContext),
        playerFactory = { api, accountId, cache, kvStore ->
            HitoPlayer(
                api = api,
                account = accountId,
                artworkCache = cache,
                store = kvStore,
                engine = ExoPlaybackEngine(context.applicationContext, api)
            )
        },
        phoneRoot = File(context.applicationContext.noBackupFilesDir, "phone-copies"),
        coverRoot = File(context.applicationContext.cacheDir, "covers")
    )

    data class AccountDeletionContext(
        internal val generation: Int,
        val address: ServerAddress,
        val userID: String,
        internal val username: String,
        internal val token: String,
        internal val player: HitoPlayer
    )

    data class AccountSync(
        val api: HitoAPI,
        val device: String
    )

    data class PluginReturnEvent(
        val uri: String,
        val sequence: Long
    )

    sealed interface Step {
        data object Opening : Step
        data class Connecting(val address: ServerAddress) : Step
        data object Choose : Step
        data object Address : Step
        data class Unencrypted(val found: FoundServer) : Step
        data class CreateAdministrator(val address: ServerAddress) : Step
        data class SignIn(val address: ServerAddress, val reason: String? = null) : Step
        data class Unreachable(val address: ServerAddress) : Step
        data class Locked(val address: ServerAddress, val user: User) : Step
        data class SignedIn(val address: ServerAddress, val user: User) : Step
    }

    private val _step = MutableStateFlow<Step>(Step.Opening)
    val step: StateFlow<Step> = _step.asStateFlow()

    private val _api = MutableStateFlow<HitoAPI?>(null)
    val api: StateFlow<HitoAPI?> = _api.asStateFlow()

    private val _player = MutableStateFlow<HitoPlayer?>(null)
    val player: StateFlow<HitoPlayer?> = _player.asStateFlow()

    private val _pins = MutableStateFlow(PinnedPlaylists())
    val pins: StateFlow<PinnedPlaylists> = _pins.asStateFlow()

    private val _recentSearches = MutableStateFlow(RecentSearches())
    val recentSearches: StateFlow<RecentSearches> = _recentSearches.asStateFlow()

    private val _recent = MutableStateFlow<List<RecentServer>>(emptyList())
    val recent: StateFlow<List<RecentServer>> = _recent.asStateFlow()

    private val _serverUnreachable = MutableStateFlow(false)
    val serverUnreachable: StateFlow<Boolean> = _serverUnreachable.asStateFlow()

    private val _artworkCache = MutableStateFlow(ArtworkCache())
    val artworkCache: StateFlow<ArtworkCache> = _artworkCache.asStateFlow()

    private val _artworkRetries = MutableStateFlow(ArtworkRetries())
    val artworkRetries: StateFlow<ArtworkRetries> = _artworkRetries.asStateFlow()

    private val _artworkSessionID = MutableStateFlow(UUID.randomUUID().toString())
    val artworkSessionID: StateFlow<String> = _artworkSessionID.asStateFlow()

    private val _pluginReturnEvent = MutableStateFlow<PluginReturnEvent?>(null)
    val pluginReturnEvent: StateFlow<PluginReturnEvent?> = _pluginReturnEvent.asStateFlow()

    private val _phone = MutableStateFlow<PhoneLibrary?>(null)
    val phone: StateFlow<PhoneLibrary?> = _phone.asStateFlow()

    private val _openedOffline = MutableStateFlow(false)
    val openedOffline: StateFlow<Boolean> = _openedOffline.asStateFlow()

    private var reconnecting: Job? = null
    private var generation = 0
    private var pluginReturnSequence = 0L

    val accountSync: AccountSync?
        get() {
            val currentApi = _api.value ?: return null
            val currentPlayer = _player.value ?: return null
            return AccountSync(api = currentApi, device = currentPlayer.device)
        }

    val pendingSignIn: PluginSignIn.Attempt?
        get() = _api.value?.let { store.pendingSignIn(it.address) }

    private fun setStep(next: Step) {
        _step.value = next
        follow(next)
    }

    suspend fun open() {
        _recent.value = store.recent
        val server = store.current
        if (server == null) {
            setStep(Step.Choose)
            return
        }
        setStep(Step.Connecting(server.address))
        reopen(server.address, generation = begin())
    }

    suspend fun find(input: ServerAddressInput) {
        val current = begin()
        val found = connection.find(input)
        if (current != generation) throw CancellationException()
        HitoLogger.info(CATEGORY, "connection.found")
        proceed(found)
    }

    suspend fun choose(server: RecentServer) {
        val current = begin()
        val next = connection.check(server.address)
        if (current != generation) throw CancellationException()
        if (store.token(server.address) != null && !store.needsUnencryptedNotice(server.address)) {
            store.use(server.address)
            _recent.value = store.recent
            reopen(server.address, generation = current)
            return
        }
        proceed(FoundServer(address = server.address, next = next))
    }

    fun alreadySetUp(address: ServerAddress) {
        setStep(Step.SignIn(address, reason = "This server is already set up. Sign in instead."))
    }

    fun connectAnyway(found: FoundServer) {
        store.acceptUnencrypted(found.address)
        proceed(found)
    }

    fun changeAddress() {
        begin()
        setStep(Step.Address)
    }

    fun cancelConnectionSearch() {
        begin()
    }

    fun chooseServer() {
        begin()
        setStep(Step.Address)
    }

    fun backToChoice() {
        begin()
        setStep(Step.Choose)
    }

    fun forget(server: RecentServer) {
        begin()
        clearPhoneData(server.address)
        store.forget(server.address)
        _recent.value = store.recent
    }

    suspend fun createAdministrator(address: ServerAddress, username: String, password: String) {
        val current = begin()
        val created = account.createAdministrator(at = address, username = username, password = password)
        if (current != generation) {
            endSession(created.token, at = address)
            throw CancellationException()
        }
        try {
            finish(created, at = address)
        } catch (_: Exception) {
            setStep(
                Step.SignIn(
                    address,
                    reason = "Your account is ready, but this phone couldn't keep you signed in. Sign in to continue."
                )
            )
        }
    }

    suspend fun signIn(address: ServerAddress, username: String, password: String) {
        val current = begin()
        val signedIn = account.signIn(at = address, username = username, password = password)
        if (current != generation) {
            endSession(signedIn.token, at = address)
            throw CancellationException()
        }
        finish(signedIn, at = address)
    }

    fun signOut() {
        val currentStep = _step.value as? Step.SignedIn ?: return
        begin()
        val token = store.token(currentStep.address)
        store.forgetToken(currentStep.address)
        setStep(Step.SignIn(currentStep.address, reason = "You signed out."))
        if (token != null) endSession(token, at = currentStep.address)
    }

    private fun endSession(token: String, at: ServerAddress) {
        scope.launch {
            try {
                account.signOut(at = at, token = token)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                HitoLogger.info(CATEGORY, "connection.sign_out_unconfirmed")
            }
        }
    }

    fun handle(error: Throwable) {
        when (error) {
            is HitoAPI.Problem.SignedOut -> {
                val currentStep = _step.value as? Step.SignedIn ?: return
                begin()
                store.forgetToken(currentStep.address)
                setStep(Step.SignIn(currentStep.address, reason = "Your session ended. Sign in again."))
            }
            is HitoAPI.Problem.Locked -> {
                scope.launch { checkLock() }
            }
            is HitoAPI.Problem.NoAnswer -> {
                _serverUnreachable.value = true
            }
        }
    }

    fun keep(attempt: PluginSignIn.Attempt) {
        val currentApi = _api.value ?: return
        store.keepSignIn(attempt, on = currentApi.address)
    }

    fun forgetSignIn() {
        val currentApi = _api.value ?: return
        store.forgetSignIn(on = currentApi.address)
    }

    fun handleDeepLink(uriString: String?) {
        if (uriString.isNullOrEmpty()) return
        val currentApi = _api.value
        val kept = currentApi?.let { store.pendingSignIn(it.address) }
        if (kept != null) {
            val secret = PluginSignIn.returnSecret(from = uriString, forAttempt = kept.id)
            if (secret != null) {
                store.keepSignIn(kept.copy(returnSecret = secret), on = currentApi.address)
            }
        }
        pluginReturnSequence += 1L
        _pluginReturnEvent.value = PluginReturnEvent(uri = uriString, sequence = pluginReturnSequence)
    }

    fun consumePluginReturn() {
        _pluginReturnEvent.value = null
    }

    fun renamed(user: User) {
        val currentStep = _step.value as? Step.SignedIn ?: return
        setStep(Step.SignedIn(currentStep.address, user))
    }

    fun pin(playlist: Playlist, pinned: Boolean) {
        val account = _player.value?.account ?: return
        val pins = _pins.value.setting(playlist.id, pinned)
        pins.save(keyValueStore, account)
        _pins.value = pins
    }

    fun remember(item: RecentSearches.Item) = keepSearches { it.remembering(item) }

    fun forget(item: RecentSearches.Item) = keepSearches { it.forgetting(item) }

    fun forgetSearches() = keepSearches { RecentSearches() }

    private fun keepSearches(change: (RecentSearches) -> RecentSearches) {
        val account = _player.value?.account ?: return
        val kept = change(_recentSearches.value)
        kept.save(keyValueStore, account)
        _recentSearches.value = kept
    }

    private fun follow(step: Step) {
        when (step) {
            is Step.SignedIn -> {
                val accountId = "${step.address.origin}|${step.user.id}"
                val existingApi = _api.value
                val existingPlayer = _player.value
                val token = store.token(step.address)
                if ((existingApi?.address == step.address && existingPlayer?.account == accountId) || token == null) {
                    return
                }
                existingPlayer?.stop()
                closePhone()
                val copies = phoneRoot?.let { PhoneCopyStore(it, accountId) }
                resetArtworkSession(copies, coverRoot?.let { CoverDisk(it, accountId) })
                val newApi = HitoAPI(address = step.address, token = token)
                _api.value = newApi
                val newPlayer = playerFactory(newApi, accountId, _artworkCache.value, keyValueStore)
                _player.value = newPlayer
                _pins.value = PinnedPlaylists.load(keyValueStore, accountId)
                _recentSearches.value = RecentSearches.load(keyValueStore, accountId)
                newPlayer.playedFromSearch = { remember(RecentSearches.Item.of(it)) }
                newPlayer.sessionFailure = { problem ->
                    playbackSessionFailed(problem, from = newPlayer)
                }
                if (copies != null) {
                    val newPhone = PhoneLibrary(
                        api = newApi,
                        account = accountId,
                        store = copies,
                        scope = scope,
                        playable = playable
                    )
                    newPhone.report = { problem ->
                        if (_phone.value === newPhone) handle(problem)
                    }
                    newPlayer.copyOnPhone = newPhone::file
                    newPlayer.copyGain = newPhone::gain
                    _phone.value = newPhone
                }
                scope.launch { newPlayer.restore() }
            }
            is Step.Locked -> {
                _player.value?.stop()
                _player.value = null
                closePhone()
                keepPhoneClosed(step.address)
                _api.value = null
                resetArtworkSession()
            }
            else -> {
                _player.value?.stop()
                _player.value = null
                closePhone()
                _api.value = null
                resetArtworkSession()
            }
        }
    }

    private fun closePhone() {
        _phone.value?.stop()
        _phone.value = null
    }

    private fun accountKey(on: ServerAddress): String? =
        store.recent.firstOrNull { it.address == on }?.userID?.let { "${on.origin}|$it" }

    private fun clearPhoneData(on: ServerAddress) {
        val account = accountKey(on) ?: return
        phoneStore(on)?.clear()
        RecentSearches.clear(keyValueStore, account)
    }

    private fun phoneStore(on: ServerAddress): PhoneCopyStore? {
        val root = phoneRoot ?: return null
        return accountKey(on)?.let { PhoneCopyStore(root, it) }
    }

    private fun keepPhoneClosed(on: ServerAddress) {
        val copies = phoneStore(on) ?: return
        val list = copies.load()
        if (!list.opensOffline) return
        try {
            copies.save(list.copy(opensOffline = false))
        } catch (_: IOException) {
            HitoLogger.error(CATEGORY, "phone_copies.list_not_saved")
        }
    }

    data class PhoneMusic(
        val user: User,
        val allowed: Boolean
    )

    fun phoneMusic(on: ServerAddress): PhoneMusic? {
        if (store.token(on) == null) return null
        val server = remembered(on) ?: return null
        val id = server.userID ?: return null
        val username = server.username ?: return null
        val copies = phoneStore(on)?.load() ?: return null
        if (copies.files.isEmpty()) return null
        return PhoneMusic(
            user = User(id = id, username = username, admin = server.admin ?: false, displayName = server.displayName),
            allowed = copies.opensOffline
        )
    }

    fun openOffline(address: ServerAddress) {
        if ((_step.value as? Step.Unreachable)?.address != address) return
        val music = phoneMusic(address)?.takeIf { it.allowed } ?: return
        begin()
        HitoLogger.info(CATEGORY, "connection.opened_offline")
        _openedOffline.value = true
        _serverUnreachable.value = true
        setStep(Step.SignedIn(address, music.user))
    }

    private fun playbackSessionFailed(problem: HitoAPI.Problem, from: HitoPlayer) {
        if (_player.value !== from) return
        val currentStep = _step.value as? Step.SignedIn ?: return
        if (from.account != "${currentStep.address.origin}|${currentStep.user.id}") return
        when (problem) {
            is HitoAPI.Problem.SignedOut -> {
                begin()
                store.forgetToken(currentStep.address)
                setStep(Step.SignIn(currentStep.address, reason = "Your session ended. Sign in again."))
            }
            is HitoAPI.Problem.Locked -> {
                begin()
                setStep(Step.Locked(currentStep.address, currentStep.user))
            }
            else -> Unit
        }
    }

    fun changeServer() {
        begin()
        _recent.value = store.recent
        setStep(Step.Choose)
    }

    private fun begin(): Int {
        reconnecting?.cancel()
        reconnecting = null
        generation += 1
        return generation
    }

    fun remembered(on: ServerAddress): RecentServer? =
        _recent.value.firstOrNull { it.address == on && it.username != null }

    fun forgetMe(on: ServerAddress) {
        clearPhoneData(on)
        store.forgetAccount(on)
        _recent.value = store.recent
    }

    fun accountDeletionContext(): AccountDeletionContext? {
        val currentStep = _step.value as? Step.SignedIn ?: return null
        val token = store.token(currentStep.address) ?: return null
        val currentPlayer = _player.value ?: return null
        return AccountDeletionContext(
            generation = generation,
            address = currentStep.address,
            userID = currentStep.user.id,
            username = currentStep.user.username,
            token = token,
            player = currentPlayer
        )
    }

    fun isCurrent(context: AccountDeletionContext): Boolean {
        if (context.generation != generation) return false
        val currentStep = _step.value as? Step.SignedIn ?: return false
        return currentStep.address == context.address && currentStep.user.id == context.userID
    }

    fun deleteCompleted(context: AccountDeletionContext) {
        context.player.clearAccountData()
        if (_phone.value?.account == context.player.account) closePhone()
        phoneRoot?.let { PhoneCopyStore(it, context.player.account).clear() }
        store.forgetDeletedAccount(
            on = context.address,
            userID = context.userID,
            username = context.username,
            token = context.token
        )
        _recent.value = store.recent
        if (!isCurrent(context)) return
        begin()
        setStep(Step.SignIn(context.address, reason = "Your account was deleted."))
    }

    private fun resetArtworkSession(copies: PhoneCopyStore? = null, disk: CoverDisk? = null) {
        val retired = _artworkCache.value
        _artworkCache.value = ArtworkCache(phoneCopies = copies, disk = disk)
        _artworkRetries.value = ArtworkRetries()
        _artworkSessionID.value = UUID.randomUUID().toString()
        retired.retire()
    }

    suspend fun checkLock() {
        val currentStep = _step.value as? Step.SignedIn ?: return
        val token = store.token(currentStep.address) ?: return
        val current = generation
        val status = try {
            account.recordActivity(at = currentStep.address, token = token)
        } catch (_: AccountSession.Problem.Locked) {
            app.hito.kit.session.LockStatus(pinEnabled = true, idleMinutes = 0, locked = true)
        } catch (_: AccountSession.Problem.SignedOut) {
            val active = _step.value as? Step.SignedIn ?: return
            if (current != generation || active.address != currentStep.address || active.user.id != currentStep.user.id) {
                return
            }
            store.forgetToken(currentStep.address)
            setStep(Step.SignIn(currentStep.address, reason = "Your session ended. Sign in again."))
            return
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            val active = _step.value as? Step.SignedIn ?: return
            if (current != generation || active.address != currentStep.address || active.user.id != currentStep.user.id) {
                return
            }
            _serverUnreachable.value = true
            return
        }
        val active = _step.value as? Step.SignedIn ?: return
        if (current != generation || active.address != currentStep.address || active.user.id != currentStep.user.id) {
            return
        }
        _serverUnreachable.value = false
        _openedOffline.value = false
        _phone.value?.allowOffline(!status.pinEnabled)
        if (!status.locked) _phone.value?.resume()
        if (status.locked && current == generation && _step.value is Step.SignedIn) {
            setStep(Step.Locked(currentStep.address, currentStep.user))
        }
    }

    suspend fun unlock(pin: String): Boolean {
        val currentStep = _step.value as? Step.Locked ?: return false
        val token = store.token(currentStep.address) ?: return false
        val current = generation
        return when (account.unlock(at = currentStep.address, token = token, pin = pin)) {
            UnlockResult.UNLOCKED -> {
                val active = _step.value as? Step.Locked ?: return false
                if (current != generation || active.address != currentStep.address) return false
                val currentUser = try {
                    account.currentUser(at = currentStep.address, token = token)
                } catch (_: AccountSession.Problem.SignedOut) {
                    val lockedStep = _step.value as? Step.Locked ?: return false
                    if (current != generation || lockedStep.address != currentStep.address) return false
                    store.forgetToken(currentStep.address)
                    setStep(Step.SignIn(currentStep.address, reason = "Your session ended. Sign in again."))
                    return true
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    val lockedStep = _step.value as? Step.Locked ?: return false
                    if (current != generation || lockedStep.address != currentStep.address) return false
                    store.forgetToken(currentStep.address)
                    endSession(token, at = currentStep.address)
                    setStep(Step.SignIn(currentStep.address, reason = "Couldn't restore your account. Sign in again."))
                    return true
                }
                val lockedStep = _step.value as? Step.Locked ?: return false
                if (current != generation || lockedStep.address != currentStep.address) return false
                store.use(currentStep.address, user = currentUser)
                _recent.value = store.recent
                setStep(Step.SignedIn(currentStep.address, currentUser))
                true
            }
            UnlockResult.WRONG_PIN -> false
            UnlockResult.SIGNED_OUT -> {
                val lockedStep = _step.value as? Step.Locked ?: return false
                if (current != generation || lockedStep.address != currentStep.address) return false
                store.forgetToken(currentStep.address)
                setStep(Step.SignIn(currentStep.address, reason = "Too many wrong PINs. Sign in again."))
                true
            }
        }
    }

    fun signOutWhileLocked() {
        val currentStep = _step.value as? Step.Locked ?: return
        begin()
        val token = store.token(currentStep.address)
        store.forgetToken(currentStep.address)
        setStep(Step.SignIn(currentStep.address, reason = "You signed out."))
        if (token != null) endSession(token, at = currentStep.address)
    }

    private fun proceed(found: FoundServer) {
        if (store.needsUnencryptedNotice(found.address)) {
            setStep(Step.Unencrypted(found))
            return
        }
        store.use(found.address)
        _recent.value = store.recent
        if (found.next == NextStep.SIGN_IN && store.token(found.address) != null) {
            val current = begin()
            scope.launch { reopen(found.address, generation = current) }
            return
        }
        setStep(
            if (found.next == NextStep.CREATE_ADMINISTRATOR) {
                Step.CreateAdministrator(found.address)
            } else {
                Step.SignIn(found.address, reason = null)
            }
        )
    }

    private fun finish(signedIn: SignedIn, at: ServerAddress) {
        try {
            store.saveToken(signedIn.token, forAddress = at)
        } catch (error: Exception) {
            HitoLogger.error(CATEGORY, "connection.session_not_kept")
            endSession(signedIn.token, at = at)
            throw error
        }
        store.use(at, user = signedIn.user)
        _recent.value = store.recent
        HitoLogger.info(CATEGORY, "connection.signed_in")
        setStep(Step.SignedIn(at, signedIn.user))
    }

    private suspend fun reopen(address: ServerAddress, generation: Int) {
        val token = store.token(address)
        if (token == null) {
            checkThenSignIn(address, generation = generation)
            return
        }
        try {
            val user = account.currentUser(at = address, token = token)
            if (generation != this.generation) return
            store.use(address, user = user)
            _recent.value = store.recent
            setStep(Step.SignedIn(address, user))
            checkLock()
        } catch (_: AccountSession.Problem.Locked) {
            if (generation != this.generation) return
            val server = store.recent.firstOrNull { it.address == address }
            val username = server?.username
            if (username != null) {
                setStep(
                    Step.Locked(
                        address,
                        User(
                            id = "pending",
                            username = username,
                            admin = server.admin ?: false,
                            displayName = server.displayName
                        )
                    )
                )
            } else {
                setStep(Step.SignIn(address, reason = null))
            }
        } catch (_: AccountSession.Problem.SignedOut) {
            if (generation != this.generation) return
            store.forgetToken(address)
            setStep(Step.SignIn(address, reason = "This device was signed out. Sign in again."))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            waitForServer(address, generation = generation)
        }
    }

    private suspend fun checkThenSignIn(address: ServerAddress, generation: Int) {
        try {
            val next = connection.check(address)
            if (generation != this.generation) return
            setStep(
                if (next == NextStep.CREATE_ADMINISTRATOR) {
                    Step.CreateAdministrator(address)
                } else {
                    Step.SignIn(address, reason = null)
                }
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            waitForServer(address, generation = generation)
        }
    }

    private fun waitForServer(address: ServerAddress, generation: Int) {
        if (generation != this.generation) return
        HitoLogger.info(CATEGORY, "connection.unreachable_at_open")
        setStep(Step.Unreachable(address))
        reconnecting?.cancel()
        reconnecting = scope.launch {
            while (true) {
                delay(10_000L)
                if (generation != this@AppModel.generation) return@launch
                val currentStep = _step.value as? Step.Unreachable ?: return@launch
                if (currentStep.address != address) return@launch
                val answered = try {
                    connection.check(address)
                    true
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    false
                }
                if (answered) {
                    reopen(address, generation = generation)
                    return@launch
                }
            }
        }
    }

    companion object {
        private const val CATEGORY: String = "connection"
    }
}
