package app.hito.android.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.hito.android.HitoPlaybackService
import app.hito.android.PlaybackSessionRegistry
import app.hito.android.core.ArtworkCache
import app.hito.android.core.HitoLogger
import app.hito.kit.api.HitoAPI
import app.hito.kit.catalog.PinnedPlaylists
import app.hito.kit.catalog.Playlist
import app.hito.kit.library.Likes
import app.hito.kit.library.Library
import app.hito.kit.library.RecentSearches
import app.hito.kit.library.Track
import app.hito.kit.lyrics.LyricChoices
import app.hito.kit.media.AudiobookAnchor
import app.hito.kit.media.CoverSize
import app.hito.kit.playback.AccountPlaybackStorage
import app.hito.kit.playback.AudioRequest
import app.hito.kit.playback.CoverTone
import app.hito.kit.playback.ElapsedTime
import app.hito.kit.playback.KeyValueStore
import app.hito.kit.playback.ListeningProgress
import app.hito.kit.playback.Lookahead
import app.hito.kit.playback.Playback
import app.hito.kit.playback.PlaybackClock
import app.hito.kit.playback.PlaybackInterruption
import app.hito.kit.playback.PlaybackResumePosition
import app.hito.kit.playback.PlaybackSource
import app.hito.kit.playback.ProgressCheckpoint
import app.hito.kit.playback.RetryPasses
import app.hito.kit.playback.SleepTimer
import app.hito.kit.playback.SourceFallback
import app.hito.kit.playback.StallWatch
import app.hito.kit.playback.StreamChoice
import app.hito.kit.playback.StreamingQuality
import app.hito.kit.playback.VolumeLevelling
import app.hito.kit.playback.stream
import app.hito.kit.profile.SourceOrder
import app.hito.kit.queue.Announcement
import app.hito.kit.queue.AnnouncementPace
import app.hito.kit.queue.PlayQueue
import app.hito.kit.queue.QueueMemory
import app.hito.kit.queue.SimilarSongs
import app.hito.kit.queue.UpcomingTracks
import app.hito.kit.queue.lookup
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

data class QueueSnapshot(
    val list: List<Track> = emptyList(),
    val position: Int = 0,
    val queued: List<Track> = emptyList(),
    val current: Track? = null,
    val context: String? = null,
    val playlist: Playlist? = null,
    val shuffled: Boolean = false,
    val repeatMode: PlayQueue.RepeatMode = PlayQueue.RepeatMode.OFF,
    val upNext: List<Track> = emptyList(),
    val following: Track? = null,
    val played: List<Track> = emptyList(),
    val upcoming: List<Track> = emptyList(),
    val hasNext: Boolean = false
)

data class RemovedQueueItem(
    val track: Track,
    val undo: PlayQueue.Removed
)

interface PlaybackEngine {
    interface Listener {
        fun onPositionTick(seconds: Double, streamDurationSeconds: Double?)
        fun onEngineStateChanged(isPlaying: Boolean, isBuffering: Boolean, isReady: Boolean)
        fun onItemEnded(itemId: Any)
        fun onItemAdvanced(from: Any, to: Any)
        fun onItemFailed(itemId: Any)
        fun onStreamError(message: String?)
        fun onRouteOldDeviceUnavailable()
        fun onNetworkChanged(satisfied: Boolean)
        fun onAudioFocusChanged(event: PlaybackInterruption.Event, shouldResume: Boolean)
    }

    val currentItemId: Any?
    val currentPositionSeconds: Double
    val currentDurationSeconds: Double?
    val isReady: Boolean
    val isPlaying: Boolean
    val playbackRate: Float

    fun setListener(listener: Listener?)
    fun prepareItem(url: HttpUrl, headers: Map<String, String>): Any
    fun prepareItem(file: File): Any
    fun replaceItems(item: Any?)
    fun insertAfterCurrent(item: Any): Boolean
    fun removeItem(item: Any)
    fun advanceToNextItem(expectedItem: Any): Boolean
    fun containsItem(item: Any): Boolean
    fun isItemFailed(item: Any): Boolean
    fun play()
    fun pause()
    fun seekTo(seconds: Double)
    fun setPlaybackSpeed(speed: Float)
    fun setFade(level: Float)
    fun setLevel(level: Float)
    fun activateAudioSession(): Boolean
    fun deactivateAudioSession()
    fun updateNowPlaying(
        track: Track?,
        durationSec: Double,
        positionSec: Double,
        rate: Double,
        artwork: ByteArray?
    )
    fun release()
}

@OptIn(UnstableApi::class)
class ExoPlaybackEngine(
    context: Context,
    private val api: HitoAPI
) : PlaybackEngine {
    private class ItemHandle(
        val id: String,
        val mediaItem: MediaItem,
        var failed: Boolean = false
    )

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val streamClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
            if (api.address.isSameServer(original.url)) {
                for ((key, value) in api.authorization) {
                    builder.header(key, value)
                }
            }
            chain.proceed(builder.build())
        }
        .build()

    private val mediaSourceFactory = DefaultMediaSourceFactory(
        DefaultDataSource.Factory(appContext, OkHttpDataSource.Factory(streamClient))
    )

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(appContext)
        .setMediaSourceFactory(mediaSourceFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            false
        )
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    private var listener: PlaybackEngine.Listener? = null
    private val items = ArrayList<ItemHandle>()
    private var activeMetadata: MediaMetadata? = null
    private var hasAudioFocus = false
    private var lostTransiently = false
    private var receiversRegistered = false

    private val focusAttributes = AndroidAudioAttributes.Builder()
        .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
        .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var duck = 1f
    private var level = 1f
    private var fade = 1f

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        mainHandler.post {
            when (focusChange) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    lostTransiently = true
                    hasAudioFocus = false
                    listener?.onAudioFocusChanged(PlaybackInterruption.Event.BEGAN, false)
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    lostTransiently = false
                    hasAudioFocus = false
                    listener?.onAudioFocusChanged(PlaybackInterruption.Event.BEGAN, false)
                    listener?.onAudioFocusChanged(PlaybackInterruption.Event.ENDED, false)
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    duck = 0.25f
                    applyVolume()
                }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    duck = 1f
                    applyVolume()
                    hasAudioFocus = true
                    if (lostTransiently) {
                        lostTransiently = false
                        listener?.onAudioFocusChanged(PlaybackInterruption.Event.ENDED, true)
                    }
                }
            }
        }
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(focusAttributes)
        .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
        .build()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                mainHandler.post {
                    listener?.onRouteOldDeviceUnavailable()
                }
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post { listener?.onNetworkChanged(true) }
        }

        override fun onLost(network: Network) {
            val active = connectivityManager.activeNetwork
            val caps = active?.let { connectivityManager.getNetworkCapabilities(it) }
            val satisfied = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            mainHandler.post { listener?.onNetworkChanged(satisfied) }
        }
    }

    private val tickerRunnable = object : Runnable {
        override fun run() {
            val posMs = exoPlayer.currentPosition
            val durMs = exoPlayer.duration
            val posSec = if (posMs >= 0) posMs.toDouble() / 1000.0 else 0.0
            val durSec = if (durMs != C.TIME_UNSET && durMs > 0) durMs.toDouble() / 1000.0 else null
            listener?.onPositionTick(posSec, durSec)
            mainHandler.postDelayed(this, 500L)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                val endedId = currentItemId
                if (endedId != null) {
                    listener?.onItemEnded(endedId)
                }
            }
            notifyEngineState()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            notifyEngineState()
        }

        override fun onPlayerError(error: PlaybackException) {
            val currentHandle = currentHandle()
            currentHandle?.failed = true
            listener?.onStreamError(error.errorCodeName)
            if (currentHandle != null) {
                listener?.onItemFailed(currentHandle)
            }
            notifyEngineState()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                val at = items.indexOfFirst { it.id == mediaItem?.mediaId }
                if (at > 0) listener?.onItemAdvanced(from = items[at - 1], to = items[at])
            }
            notifyEngineState()
        }
    }

    init {
        exoPlayer.addListener(playerListener)
        mainHandler.postDelayed(tickerRunnable, 500L)
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiversRegistered = true
        }
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(networkCallback)
        }
    }

    private fun currentHandle(): ItemHandle? {
        val mediaId = exoPlayer.currentMediaItem?.mediaId ?: return null
        return items.firstOrNull { it.id == mediaId }
    }

    private fun notifyEngineState() {
        val state = exoPlayer.playbackState
        val isReady = state == Player.STATE_READY
        val isBuffering = state == Player.STATE_BUFFERING
        listener?.onEngineStateChanged(
            isPlaying = exoPlayer.isPlaying,
            isBuffering = isBuffering,
            isReady = isReady
        )
    }

    override val currentItemId: Any?
        get() = currentHandle()

    override val currentPositionSeconds: Double
        get() = max(0.0, exoPlayer.currentPosition.toDouble() / 1000.0)

    override val currentDurationSeconds: Double?
        get() {
            val dur = exoPlayer.duration
            return if (dur != C.TIME_UNSET && dur > 0) dur.toDouble() / 1000.0 else null
        }

    override val isReady: Boolean
        get() = exoPlayer.playbackState == Player.STATE_READY

    override val isPlaying: Boolean
        get() = exoPlayer.isPlaying

    override val playbackRate: Float
        get() = if (exoPlayer.isPlaying) exoPlayer.playbackParameters.speed else 0f

    override fun setListener(listener: PlaybackEngine.Listener?) {
        this.listener = listener
    }

    override fun prepareItem(url: HttpUrl, headers: Map<String, String>): Any =
        handle(Uri.parse(url.toString()))

    override fun prepareItem(file: File): Any = handle(Uri.fromFile(file))

    private fun handle(uri: Uri): ItemHandle {
        val id = UUID.randomUUID().toString()
        val builder = MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
        activeMetadata?.let { builder.setMediaMetadata(it) }
        return ItemHandle(id = id, mediaItem = builder.build())
    }

    override fun replaceItems(item: Any?) {
        items.clear()
        val handle = item as? ItemHandle
        if (handle == null) {
            exoPlayer.clearMediaItems()
            return
        }
        items.add(handle)
        exoPlayer.setMediaItem(handle.mediaItem)
        exoPlayer.prepare()
    }

    override fun insertAfterCurrent(item: Any): Boolean {
        val handle = item as? ItemHandle ?: return false
        if (items.isEmpty()) return false
        items.add(handle)
        exoPlayer.addMediaItem(handle.mediaItem)
        return true
    }

    override fun removeItem(item: Any) {
        val handle = item as? ItemHandle ?: return
        val idx = items.indexOfFirst { it === handle }
        if (idx < 0) return
        items.removeAt(idx)
        if (idx < exoPlayer.mediaItemCount) {
            exoPlayer.removeMediaItem(idx)
        }
    }

    override fun advanceToNextItem(expectedItem: Any): Boolean {
        val handle = expectedItem as? ItemHandle ?: return false
        if (exoPlayer.currentMediaItem?.mediaId == handle.id) {
            while (items.size > 1 && items.first().id != handle.id) {
                items.removeAt(0)
                if (exoPlayer.currentMediaItemIndex > 0) {
                    exoPlayer.removeMediaItem(0)
                }
            }
            return true
        }
        val idx = items.indexOfFirst { it === handle }
        if (idx <= 0 || idx >= exoPlayer.mediaItemCount) return false
        exoPlayer.seekTo(idx, 0L)
        while (items.size > 1 && items.first().id != handle.id) {
            items.removeAt(0)
            exoPlayer.removeMediaItem(0)
        }
        return exoPlayer.currentMediaItem?.mediaId == handle.id
    }

    override fun containsItem(item: Any): Boolean {
        val handle = item as? ItemHandle ?: return false
        return items.any { it === handle }
    }

    override fun isItemFailed(item: Any): Boolean {
        val handle = item as? ItemHandle ?: return true
        return handle.failed
    }

    override fun play() {
        exoPlayer.playWhenReady = true
        exoPlayer.play()
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, HitoPlaybackService::class.java)
            )
        }
    }

    override fun pause() {
        exoPlayer.playWhenReady = false
        exoPlayer.pause()
    }

    override fun seekTo(seconds: Double) {
        val ms = max(0L, (seconds * 1000.0).toLong())
        exoPlayer.seekTo(ms)
    }

    override fun setPlaybackSpeed(speed: Float) {
        exoPlayer.playbackParameters = PlaybackParameters(speed)
    }

    override fun setFade(level: Float) {
        fade = level
        applyVolume()
    }

    override fun setLevel(level: Float) {
        this.level = level
        applyVolume()
    }

    private fun applyVolume() {
        exoPlayer.volume = duck * level * fade
    }

    override fun activateAudioSession(): Boolean {
        if (hasAudioFocus) return true
        val result = audioManager.requestAudioFocus(focusRequest)
        hasAudioFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (hasAudioFocus) {
            duck = 1f
            applyVolume()
            lostTransiently = false
        }
        return hasAudioFocus
    }

    override fun deactivateAudioSession() {
        hasAudioFocus = false
        lostTransiently = false
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    override fun updateNowPlaying(
        track: Track?,
        durationSec: Double,
        positionSec: Double,
        rate: Double,
        artwork: ByteArray?
    ) {
        if (track == null) {
            activeMetadata = null
            PlaybackSessionRegistry.updateMetadata(null)
            return
        }
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setIsPlayable(true)
        if (artwork != null) {
            metadataBuilder.setArtworkData(artwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        val metadata = metadataBuilder.build()
        activeMetadata = metadata
        val currentIdx = exoPlayer.currentMediaItemIndex
        val currentItem = exoPlayer.currentMediaItem
        if (
            currentItem != null &&
            currentItem.mediaMetadata != metadata &&
            currentIdx in 0 until exoPlayer.mediaItemCount
        ) {
            val updated = currentItem.buildUpon().setMediaMetadata(metadata).build()
            exoPlayer.replaceMediaItem(currentIdx, updated)
        }
        PlaybackSessionRegistry.updateMetadata(metadata)
    }

    override fun release() {
        mainHandler.removeCallbacks(tickerRunnable)
        exoPlayer.removeListener(playerListener)
        if (receiversRegistered) {
            runCatching { appContext.unregisterReceiver(noisyReceiver) }
            receiversRegistered = false
        }
        runCatching { connectivityManager.unregisterNetworkCallback(networkCallback) }
        deactivateAudioSession()
        PlaybackSessionRegistry.updateMetadata(null)
        exoPlayer.release()
        streamClient.dispatcher.cancelAll()
    }
}

class HitoPlayer(
    private val api: HitoAPI,
    val account: String,
    private val artworkCache: ArtworkCache,
    val store: KeyValueStore,
    private val engine: PlaybackEngine,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : PlaybackEngine.Listener {

    enum class State {
        Idle,
        Loading,
        Playing,
        Paused
    }

    private enum class HandoffReason {
        Chosen,
        Ended
    }

    private data class PrequeueContext(
        val id: UUID,
        val revision: Long,
        val currentID: String,
        val currentItemID: Any,
        val target: Track,
        val audio: AudioRequest,
        val quality: StreamingQuality
    )

    private data class PrequeuedItem(
        val context: PrequeueContext,
        val choice: StreamChoice,
        val item: Any
    )

    private val playQueue = PlayQueue()

    private val _queueState = MutableStateFlow(QueueSnapshot())
    val queueState: StateFlow<QueueSnapshot> = _queueState.asStateFlow()

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _state = MutableStateFlow(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val _positionSec = MutableStateFlow(0.0)
    val positionSec: StateFlow<Double> = _positionSec.asStateFlow()

    private val _durationSec = MutableStateFlow(0.0)
    val durationSec: StateFlow<Double> = _durationSec.asStateFlow()

    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering.asStateFlow()

    private val _sourceLabel = MutableStateFlow<String?>(null)
    val sourceLabel: StateFlow<String?> = _sourceLabel.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private val _sourceId = MutableStateFlow<String?>(null)
    val sourceId: StateFlow<String?> = _sourceId.asStateFlow()

    private val _coverTone = MutableStateFlow(CoverTone.NEUTRAL)
    val coverTone: StateFlow<CoverTone> = _coverTone.asStateFlow()

    private val _playingCopy = MutableStateFlow(false)
    val playingCopy: StateFlow<Boolean> = _playingCopy.asStateFlow()

    private val _pickedSource = MutableStateFlow(false)
    val pickedSource: StateFlow<Boolean> = _pickedSource.asStateFlow()

    private val _removed = MutableStateFlow<RemovedQueueItem?>(null)
    val removed: StateFlow<RemovedQueueItem?> = _removed.asStateFlow()

    private val _likedIds = MutableStateFlow<Set<String>>(emptySet())
    val likedIds: StateFlow<Set<String>> = _likedIds.asStateFlow()

    private val _unlikedIds = MutableStateFlow<Set<String>>(emptySet())
    val unlikedIds: StateFlow<Set<String>> = _unlikedIds.asStateFlow()

    private val _retrying = MutableStateFlow<RetryPasses.Pass?>(null)
    val retrying: StateFlow<RetryPasses.Pass?> = _retrying.asStateFlow()

    private val _speed = MutableStateFlow(1.0)
    val speed: StateFlow<Double> = _speed.asStateFlow()

    private val _sleep = MutableStateFlow<SleepTimer?>(null)
    val sleep: StateFlow<SleepTimer?> = _sleep.asStateFlow()
    private var sleeping: Job? = null

    private var passes = RetryPasses()
    private val memory = QueueMemory(store, account)
    private val accountPlayback = AccountPlaybackStorage(store, account)
    val device: String = accountPlayback.device
    private val listening: ListeningProgress
    private var heardId: String? = null
    private var checkpoint = ProgressCheckpoint()
    private var fallbackEnabled = true
    private var fallbackRefresh: Job? = null
    private val resumePosition = PlaybackResumePosition()
    private var resumeAt: Double?
        get() = playQueue.current?.let { resumePosition.position(it.id) }
        set(value) {
            resumePosition.set(value, playQueue.current?.id)
        }
    private var chapters: Map<String, AudiobookAnchor> = emptyMap()
    private var remembered = 0.0
    private var playingAudio: AudioRequest? = null
    private var preflight: Job? = null
    private var streamOffset = 0.0
    private var streamQuality = StreamingQuality.ORIGINAL
    private var staysPaused = false

    private val playback: Playback
    private val likes: Likes
    var sessionFailure: ((HitoAPI.Problem) -> Unit)? = null
    var copyOnPhone: ((String) -> File?)? = null
    var playedFromSearch: ((Track) -> Unit)? = null
    var copyGain: ((String) -> Double?)? = null
    private var gainDb: Double? = null
        set(value) {
            field = value
            levelVolume()
        }
    private var brokenCopy: String? = null
    private val interruption = PlaybackInterruption()
    private var interruptionNeedsReopen = false
    private var interruptedTrackID: String? = null
    private var loading: Job? = null
    private val tried = HashSet<String>()
    private var leaseId: String? = null
        set(value) {
            field = value
            accountPlayback.lease = value
        }
    private var listed = 0.0
    private var artworkTask: Job? = null
    private var stopped = false
    private var warm: Pair<String, AudioRequest>? = null
    private var warming: Pair<Job, UUID>? = null
    private var queueRevision: Long = 0
    private var prequeueContext: PrequeueContext? = null
    private var prequeueTask: Job? = null
    private var prequeued: PrequeuedItem? = null
    private var handoffStarting: Any? = null
    private var lookahead = Lookahead()
    private val failureWalk = PlayQueue.FailureWalk()
    private var lastProgress: Double? = null
    private var stalls = StallWatch()
    private var deadline: Job? = null
    private val upcoming: UpcomingTracks
    private val pace = AnnouncementPace()
    private var announcing: Job? = null
    private var similar: SimilarSongs? = null
    private var findingSimilar: Job? = null
    private var currentArtwork: ByteArray? = null

    val current: Track?
        get() = _currentTrack.value

    val shuffled: Boolean
        get() = _queueState.value.shuffled

    val repeatMode: PlayQueue.RepeatMode
        get() = _queueState.value.repeatMode

    init {
        val rotation = accountPlayback.rotateLeaseClient()
        playback = Playback(api, client = rotation.client)
        rotation.previousClient?.let { prevClient ->
            HitoLogger.info(CATEGORY, "player.previous_run_cleanup_requested")
            scope.launch { playback.releaseLeft(prevClient) }
        }
        rotation.previousLease?.let { prevLease ->
            HitoLogger.info(CATEGORY, "player.leftover_lease_cleanup_requested")
            scope.launch { playback.release(prevLease) }
        }
        upcoming = UpcomingTracks(api, UpcomingTracks.clientTag(store, account))
        likes = Likes(api, device)
        listening = ListeningProgress(api, device)
        engine.setListener(this)
        if (engine is ExoPlaybackEngine) {
            PlaybackSessionRegistry.attach(this, engine.exoPlayer)
        }
        refreshFallback()
    }

    private fun syncQueueSnapshot(shouldAnnounce: Boolean = true) {
        val snapshot = QueueSnapshot(
            list = playQueue.list,
            position = playQueue.position,
            queued = playQueue.queued,
            current = playQueue.current,
            context = playQueue.context,
            playlist = playQueue.playlist,
            shuffled = playQueue.shuffled,
            repeatMode = playQueue.repeatMode,
            upNext = playQueue.upNext,
            following = playQueue.following,
            played = playQueue.played,
            upcoming = playQueue.upcoming,
            hasNext = playQueue.hasNext
        )
        _queueState.value = snapshot
        _currentTrack.value = snapshot.current
        if (shouldAnnounce) {
            announce()
        }
        continueWithSimilar()
    }

    private fun setState(next: State) {
        if (_state.value != next) {
            _state.value = next
            announce()
        }
    }

    private fun announce() {
        if (stopped) return
        pace.want(Announcement(playQueue, playing = _state.value != State.Idle), at = ElapsedTime.now())
        scheduleAnnouncement()
    }

    private fun scheduleAnnouncement() {
        if (stopped) return
        announcing?.cancel()
        announcing = null
        val due = pace.due ?: return
        announcing = scope.launch {
            val waitMs = (due - ElapsedTime.now()).inWholeMilliseconds.coerceAtLeast(0L)
            if (waitMs > 0L) delay(waitMs)
            sendAnnouncement()
        }
    }

    private fun sendAnnouncement() {
        val announcement = pace.take(at = ElapsedTime.now()) ?: run {
            scheduleAnnouncement()
            return
        }
        deliver(announcement)
    }

    private fun flushAnnouncement() {
        announcing?.cancel()
        announcing = null
        val announcement = pace.flush(Announcement.STOPPED, at = ElapsedTime.now()) ?: return
        deliver(announcement)
    }

    private fun deliver(announcement: Announcement) {
        val started = ElapsedTime.now()
        scope.launch {
            val outcome = upcoming.announce(announcement)
            val elapsedMs = (ElapsedTime.now() - started).inWholeMilliseconds
            HitoLogger.info(
                CATEGORY,
                "player.upcoming_announced",
                "outcome" to outcome::class.simpleName,
                "playing" to (announcement.current != null),
                "upcoming" to announcement.upcoming.size,
                "ms" to elapsedMs
            )
            val stop = pace.finished(outcome, at = ElapsedTime.now())
            if (stop == null) {
                scheduleAnnouncement()
            } else {
                deliver(stop)
            }
        }
    }

    fun refreshFallbackPreference() {
        refreshFallback()
    }

    private fun refreshFallback() {
        fallbackRefresh?.cancel()
        fallbackRefresh = scope.launch {
            val order = try {
                SourceOrder(api).load()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            } ?: return@launch
            fallbackEnabled = order.fallback
        }
    }

    suspend fun restore() {
        if (stopped || playQueue.current != null) return
        val stored = memory.load() ?: return
        val found = try {
            Library(api).lookup(stored.ids.distinct())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
        val restored = stored.restore(found) ?: return
        if (stopped || playQueue.current != null) return
        invalidatePrequeue()
        playQueue.start(
            restored.tracks,
            at = restored.index,
            from = restored.context,
            heard = restored.heard
        )
        syncQueueSnapshot()
        _positionSec.value = restored.position
        _durationSec.value = restored.tracks[restored.index].durationMs.toDouble() / 1000.0
        resumeAt = if (restored.position > 0.0) restored.position else null
        showCoverTone(restored.tracks[restored.index])
        HitoLogger.info(CATEGORY, "player.queue_restored")
    }

    private fun settle() {
        val id = heardId ?: return
        val at = checkpoint.settle(_positionSec.value) ?: return
        report(id, at)
    }

    private fun report(id: String, position: Double) {
        val chapter = chapters[id]
        val currentSpeed = _speed.value
        scope.launch {
            try {
                listening.save(id, position, currentSpeed, chapter)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                HitoLogger.info(CATEGORY, "player.progress_failed")
            }
        }
    }

    fun remember() {
        val current = playQueue.current ?: run {
            memory.forget()
            return
        }
        val prefix = playQueue.list.take(playQueue.position + 1).map { it.id }.toMutableList()
        if (prefix.lastOrNull() != current.id) {
            prefix.add(current.id)
        }
        val index = prefix.size - 1
        prefix.addAll(playQueue.queued.map { it.id })
        prefix.addAll(playQueue.upNext.map { it.id })
        memory.save(
            ids = prefix,
            index = index,
            position = _positionSec.value,
            context = playQueue.context ?: "",
            heard = playQueue.heard
        )
        remembered = _positionSec.value
    }

    fun playAudiobook(
        tracks: List<Track>,
        anchors: List<AudiobookAnchor>,
        at: Int = 0,
        from: String,
        startingAt: Double = 0.0
    ) {
        play(tracks, at = at, from = from, playlist = null, startingAt = startingAt)
        val map = LinkedHashMap<String, AudiobookAnchor>()
        for (anchor in anchors) {
            map.putIfAbsent(anchor.recordingId, anchor)
        }
        chapters = map
    }

    fun playFromSearch(track: Track, among: List<Track>) {
        if (stopped) return
        playedFromSearch?.invoke(track)
        if (!SimilarSongs.enabled(store, account)) {
            play(among, at = among.indexOfFirst { it.id == track.id }.coerceAtLeast(0), from = "Search")
            return
        }
        play(listOf(track), at = 0, from = "Search")
        similar = SimilarSongs(api, seed = track.id)
        continueWithSimilar()
    }

    private fun stopSimilar() {
        findingSimilar?.cancel()
        findingSimilar = null
        similar = null
    }

    private fun continueWithSimilar() {
        val songs = similar ?: return
        if (stopped || findingSimilar != null) return
        if (playQueue.repeatMode != PlayQueue.RepeatMode.OFF && playQueue.list.size > 1) return
        if (playQueue.queued.size + playQueue.upNext.size >= SimilarSongs.LOOKAHEAD) return
        if (!SimilarSongs.enabled(store, account)) return
        val finding = scope.launch(start = CoroutineStart.LAZY) { findSimilar(songs) }
        findingSimilar = finding
        finding.start()
    }

    private suspend fun findSimilar(songs: SimilarSongs) {
        for (wait in listOf(2_000L, 6_000L, null)) {
            try {
                val tracks = songs.next()
                if (similar !== songs) return
                findingSimilar = null
                if (tracks.isEmpty()) similar = null else extend(tracks)
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (similar !== songs) return
                if (error is HitoAPI.Problem && handleSessionFailure(error)) {
                    findingSimilar = null
                    similar = null
                    return
                }
            }
            if (wait != null) delay(wait)
        }
        HitoLogger.info(CATEGORY, "player.similar_failed")
        findingSimilar = null
        similar = null
        _notice.value = "Similar songs couldn't be loaded. This queue ends after the songs in it."
    }

    private fun extend(tracks: List<Track>) {
        if (playQueue.upNext.isEmpty()) invalidatePrequeue()
        playQueue.append(tracks)
        syncQueueSnapshot()
        remember()
        publish()
        HitoLogger.info(CATEGORY, "player.similar_added", "count" to tracks.size)
    }

    fun play(
        tracks: List<Track>,
        at: Int = 0,
        from: String,
        playlist: Playlist? = null,
        startingAt: Double = 0.0
    ) {
        if (stopped) return
        stopSimilar()
        if (interruption.isInterrupted) {
            interruption.requestPause()
        } else {
            requestPlayback()
        }
        invalidatePrequeue()
        chapters = emptyMap()
        playQueue.start(tracks, at = at, from = from, playlist = playlist)
        syncQueueSnapshot()
        resumeAt = if (startingAt > 0.0) startingAt else null
        load(playQueue.current)
    }

    fun toggle() {
        if (stopped) return
        when (_state.value) {
            State.Playing -> pause()
            State.Paused -> {
                if (engine.currentItemId == null) {
                    requestPlayback()
                    load(playQueue.current)
                } else {
                    requestPlayback()
                    checkpoint.resume()
                    resumeCurrentItem()
                }
            }
            State.Idle -> {
                if (playQueue.current != null) {
                    requestPlayback()
                    load(playQueue.current)
                }
            }
            State.Loading -> pause()
        }
        publish()
    }

    fun pause() {
        if (stopped) return
        cancelPlaybackIntent()
        handoffStarting = null
        loading?.cancel()
        loading = null
        preflight?.cancel()
        preflight = null
        deadline?.cancel()
        deadline = null
        engine.pause()
        stalls.observe(StallWatch.Engine.STOPPED, at = ElapsedTime.now())
        _buffering.value = stalls.buffering
        if (engine.currentItemId == null || _state.value == State.Loading) {
            engine.replaceItems(null)
            releaseLease()
        }
        setState(State.Paused)
        settle()
        publish()
    }

    private fun requestPlayback() {
        interruption.requestPlay()
        interruptionNeedsReopen = false
        interruptedTrackID = null
    }

    private fun cancelPlaybackIntent() {
        interruption.requestPause()
        interruptionNeedsReopen = false
        interruptedTrackID = null
    }

    private fun resumeCurrentItem() {
        if (!interruption.mayPlay || interruption.isInterrupted) return
        if (!engine.activateAudioSession()) {
            waitForRetry("Audio couldn't resume. Press play to try again.")
            return
        }
        val identity = engine.currentItemId
        if (identity == null) {
            load(playQueue.current)
            return
        }
        handoffStarting = identity
        resumeAt = null
        val seconds = engine.currentPositionSeconds + streamOffset
        if (seconds.isFinite() && seconds >= 0.0) {
            _positionSec.value = seconds
        }
        engine.setPlaybackSpeed(_speed.value.toFloat())
        engine.play()
        setState(State.Playing)
        publish()
    }

    fun next() {
        if (stopped) return
        failureWalk.reset()
        resumeAt = null
        val following = playQueue.following
        if (following != null && handoff(following, completedItem = engine.currentItemId, reason = HandoffReason.Chosen)) {
            return
        }
        val warmTarget = if (prequeued?.let { engine.isItemFailed(it.item) } == true) {
            null
        } else {
            playQueue.following?.id
        }
        invalidatePrequeue(preservingWarmFor = warmTarget)
        val moved = moveOn(Lookahead.Move.CHOSEN).first ?: return
        syncQueueSnapshot()
        load(moved)
    }

    fun previous() {
        if (stopped) return
        failureWalk.reset()
        invalidatePrequeue()
        resumeAt = null
        if (playQueue.preceding(_positionSec.value) == null || playQueue.back() == null) {
            seek(0.0)
            return
        }
        syncQueueSnapshot()
        load(playQueue.current)
    }

    fun seek(to: Double, reopeningFinishedTrack: Boolean = true) {
        if (stopped) return
        if (reopeningFinishedTrack) checkpoint.resume()
        invalidatePrequeue()
        _positionSec.value = to
        if (interruption.isInterrupted) {
            resumeAt = to
            interruptionNeedsReopen = true
            engine.pause()
            engine.replaceItems(null)
            releaseLease()
            setState(State.Paused)
            remember()
            publish()
            return
        }
        remember()
        if (playQueue.current != null && engine.currentItemId == null && (_state.value == State.Idle || _state.value == State.Paused)) {
            resumeAt = to
            publish()
            return
        }
        val audio = playingAudio
        if (streamQuality != StreamingQuality.ORIGINAL && audio != null && audio.leaseId == leaseId) {
            resumeAt = to
            staysPaused = _state.value == State.Paused
            engine.pause()
            stream(audio, fromSeconds = to)
            return
        }
        engine.seekTo(max(0.0, to - streamOffset))
        publish()
    }

    fun jump(to: Track) {
        if (stopped) return
        failureWalk.reset()
        invalidatePrequeue()
        resumeAt = null
        val chosen = playQueue.jump(to.id) ?: return
        syncQueueSnapshot()
        if (interruption.isInterrupted) {
            interruption.requestPause()
        } else {
            requestPlayback()
        }
        load(chosen)
    }

    fun playNext(track: Track) {
        invalidatePrequeue()
        playQueue.playNext(track)
        failureWalk.reset()
        syncQueueSnapshot()
    }

    fun clearUpcoming() {
        stopSimilar()
        invalidatePrequeue()
        playQueue.clearUpcoming()
        failureWalk.reset()
        _removed.value = null
        syncQueueSnapshot()
    }

    fun remove(upcoming: Track) {
        invalidatePrequeue()
        val undo = playQueue.remove(upcoming.id) ?: return
        failureWalk.reset()
        _removed.value = RemovedQueueItem(track = upcoming, undo = undo)
        syncQueueSnapshot()
    }

    fun undoRemove() {
        val currentRemoved = _removed.value ?: return
        invalidatePrequeue()
        playQueue.restore(currentRemoved.undo)
        failureWalk.reset()
        _removed.value = null
        syncQueueSnapshot()
    }

    fun move(upcomingId: String, byOffset: Int) {
        invalidatePrequeue()
        playQueue.move(upcomingId, byOffset)
        failureWalk.reset()
        syncQueueSnapshot()
    }

    fun toggleShuffle() {
        invalidatePrequeue()
        playQueue.setShuffle(!playQueue.shuffled)
        failureWalk.reset()
        syncQueueSnapshot()
    }

    fun setSpeed(chosen: Double) {
        _speed.value = chosen
        if (_state.value == State.Playing) {
            engine.setPlaybackSpeed(chosen.toFloat())
        }
        HitoLogger.info(CATEGORY, "player.speed_changed")
        publish()
    }

    fun setSleep(choice: SleepTimer.Choice?) {
        sleeping?.cancel()
        sleeping = null
        engine.setFade(1f)
        val timer = choice?.let { SleepTimer(it, ElapsedTime.now()) }
        _sleep.value = timer
        if (choice == SleepTimer.Choice.EndOfTrack) invalidatePrequeue()
        HitoLogger.info(CATEGORY, "player.sleep_changed", "on" to (timer != null))
        if (choice is SleepTimer.Choice.Minutes) {
            sleeping = scope.launch {
                while (true) delay(stepToSleep() ?: break)
            }
        }
    }

    private fun stepToSleep(): Duration? = when (val step = _sleep.value?.step(ElapsedTime.now())) {
        is SleepTimer.Step.Wait -> step.duration
        is SleepTimer.Step.Fade -> {
            engine.setFade(step.level.toFloat())
            500.milliseconds
        }
        SleepTimer.Step.Stop -> {
            if (_state.value == State.Playing || _state.value == State.Loading) pause()
            setSleep(null)
            null
        }
        null -> null
    }

    private fun restAfterTrack() {
        setSleep(null)
        cancelPlaybackIntent()
        val next = playQueue.advance()
        syncQueueSnapshot()
        invalidatePrequeue()
        if (next != null) {
            load(next)
        } else {
            engine.pause()
            setState(State.Paused)
            seek(0.0, reopeningFinishedTrack = false)
        }
    }

    fun cycleRepeat() {
        invalidatePrequeue()
        playQueue.repeatMode = when (playQueue.repeatMode) {
            PlayQueue.RepeatMode.OFF -> PlayQueue.RepeatMode.LIST
            PlayQueue.RepeatMode.LIST -> PlayQueue.RepeatMode.TRACK
            PlayQueue.RepeatMode.TRACK -> PlayQueue.RepeatMode.OFF
        }
        failureWalk.reset()
        syncQueueSnapshot()
    }

    fun isLiked(track: Track): Boolean =
        _likedIds.value.contains(track.id) || (track.liked && !_unlikedIds.value.contains(track.id))

    fun toggleLike(track: Track) {
        val next = !isLiked(track)
        setLiked(track.id, next)
        scope.launch {
            try {
                likes.setLiked(track.id, next)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                HitoLogger.info(CATEGORY, "player.like_failed")
                setLiked(track.id, !next)
                _notice.value = if (next) {
                    "Couldn't like ${track.title}. Try again."
                } else {
                    "Couldn't remove ${track.title} from Liked tracks. Try again."
                }
            }
        }
    }

    private fun setLiked(id: String, liked: Boolean) {
        if (liked) {
            _likedIds.update { it + id }
            _unlikedIds.update { it - id }
        } else {
            _likedIds.update { it - id }
            _unlikedIds.update { it + id }
        }
    }

    suspend fun sources(): List<PlaybackSource> {
        val track = playQueue.current ?: return emptyList()
        return playback.sources(track.id)
    }

    fun playSource(id: String) {
        if (stopped || interruption.isInterrupted) return
        val track = playQueue.current ?: return
        requestPlayback()
        failureWalk.reset()
        invalidatePrequeue()
        preflight?.cancel()
        preflight = null
        loading?.cancel()
        _notice.value = null
        val wasPlaying = _state.value == State.Playing
        setState(State.Loading)
        val resume = _positionSec.value
        loading = scope.launch {
            try {
                val audio = playback.prepare(track.id, source = id)
                tried.clear()
                attach(audio, picked = true)
                seek(resume)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error is HitoAPI.Problem && handleSessionFailure(error)) return@launch
                if (wasPlaying && engine.currentItemId != null) {
                    _notice.value = "That source couldn't be selected. Still playing from ${_sourceLabel.value ?: "the last source"}."
                    setState(State.Playing)
                    publish()
                } else {
                    waitForRetry(noticeFor(error))
                }
            }
        }
    }

    fun useAutomaticSource() {
        if (stopped || interruption.isInterrupted) return
        val track = playQueue.current ?: return
        if (!_pickedSource.value) return
        requestPlayback()
        failureWalk.reset()
        invalidatePrequeue()
        preflight?.cancel()
        preflight = null
        loading?.cancel()
        _notice.value = null
        val wasPlaying = _state.value == State.Playing
        setState(State.Loading)
        val resume = _positionSec.value
        loading = scope.launch {
            try {
                fallbackRefresh?.join()
                val audio = playback.acquire(track.id, skipping = emptySet(), allowingSourceFallback = fallbackEnabled)
                tried.clear()
                attach(audio)
                seek(resume)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (error is HitoAPI.Problem && handleSessionFailure(error)) return@launch
                if (wasPlaying && engine.currentItemId != null) {
                    _notice.value = "The automatic source couldn't be selected. Still playing from ${_sourceLabel.value ?: "the last source"}."
                    setState(State.Playing)
                    publish()
                } else {
                    waitForRetry(noticeFor(error))
                }
            }
        }
    }

    fun stop() {
        if (stopped) return
        stopped = true
        setSleep(null)
        stopPlayback()
        engine.setListener(null)
        engine.release()
        if (engine is ExoPlaybackEngine) {
            PlaybackSessionRegistry.detach(this)
        }
        scope.cancel()
    }

    private fun stopPlayback() {
        stopSimilar()
        if (_sleep.value?.choice == SleepTimer.Choice.EndOfTrack) setSleep(null)
        interruption.invalidate()
        interruptionNeedsReopen = false
        interruptedTrackID = null
        handoffStarting = null
        settle()
        loading?.cancel()
        loading = null
        preflight?.cancel()
        preflight = null
        artworkTask?.cancel()
        artworkTask = null
        deadline?.cancel()
        deadline = null
        announcing?.cancel()
        announcing = null
        pace.want(Announcement(playQueue, playing = false), at = ElapsedTime.now())
        invalidatePrequeue()
        dropWarm()
        engine.pause()
        engine.replaceItems(null)
        releaseLease()
        setState(State.Idle)
        flushAnnouncement()
        engine.updateNowPlaying(null, 0.0, 0.0, 0.0, null)
        engine.deactivateAudioSession()
    }

    fun clearAccountData() {
        stop()
        accountPlayback.clearAfterStopping()
        memory.forget()
        StreamingQuality.clearPreferred(store, account)
        LyricChoices.clearAccountPreferences(store, account)
        SimilarSongs.clearPreference(store, account)
        VolumeLevelling.clearPreference(store, account)
        PinnedPlaylists.clear(store, account)
        RecentSearches.clear(store, account)
        UpcomingTracks.clearClientTag(store, account)
    }

    private fun load(track: Track?) {
        if (stopped) return
        failureWalk.reset()
        lastProgress = null
        invalidatePrequeue(preservingWarmFor = track?.id)
        settle()
        checkpoint.waitingForNewItem()
        try {
            loading?.cancel()
            tried.clear()
            brokenCopy = null
            passes = RetryPasses()
            _retrying.value = null
            _notice.value = null
            if (track == null) {
                stopPlayback()
                return
            }
            if (interruption.isInterrupted || !interruption.mayPlay) {
                _positionSec.value = resumeAt ?: 0.0
                val trackDur = track.durationMs.toDouble() / 1000.0
                _durationSec.value = trackDur
                listed = trackDur
                _sourceLabel.value = null
                _sourceId.value = null
                _pickedSource.value = false
                loadArtwork(track)
                engine.pause()
                engine.replaceItems(null)
                releaseLease()
                interruptionNeedsReopen = interruption.isInterrupted
                setState(State.Paused)
                publish()
                return
            }
            refreshFallback()
            start(track)
        } finally {
            remember()
        }
    }

    private fun releaseLease() {
        preflight?.cancel()
        preflight = null
        playingAudio = null
        _playingCopy.value = false
        streamOffset = 0.0
        streamQuality = StreamingQuality.ORIGINAL
        staysPaused = false
        val currentLease = leaseId ?: return
        leaseId = null
        scope.launch { playback.release(currentLease) }
    }

    private fun start(track: Track) {
        if (stopped) return
        if (interruption.isInterrupted || !interruption.mayPlay) {
            if (interruption.isInterrupted) {
                interruptionNeedsReopen = true
                val pos = resumeAt ?: _positionSec.value
                _positionSec.value = pos
                resumeAt = pos
                engine.pause()
                engine.replaceItems(null)
                releaseLease()
                setState(State.Paused)
                publish()
            }
            return
        }
        handoffStarting = null
        lookahead = Lookahead()
        if (tried.isEmpty() && brokenCopy != track.id) {
            val copy = copyOnPhone?.invoke(track.id)
            if (copy != null) {
                startCopy(track, copy)
                return
            }
        }
        val warmCopy = warm
        if (warmCopy != null && warmCopy.first == track.id && tried.isEmpty()) {
            warm = null
            HitoLogger.info(CATEGORY, "player.prewarm_used")
            startWarm(track, warmCopy.second)
            return
        }
        dropWarm()
        engine.replaceItems(null)
        releaseLease()
        setState(State.Loading)
        _positionSec.value = resumeAt ?: 0.0
        val trackDur = track.durationMs.toDouble() / 1000.0
        _durationSec.value = trackDur
        listed = trackDur
        _sourceLabel.value = null
        _sourceId.value = null
        engine.pause()
        publish()
        loadArtwork(track)
        val skippingSnapshot = tried.toSet()
        loading = scope.launch {
            try {
                fallbackRefresh?.join()
                val audio = playback.acquire(
                    track.id,
                    skipping = skippingSnapshot,
                    allowingSourceFallback = fallbackEnabled
                )
                attach(audio)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Playback.Problem.NotFound) {
                HitoLogger.info(CATEGORY, "player.not_found")
                if (!error.retryable || !retry(track)) {
                    skip(track, because = "${error.reason}.")
                }
            } catch (_: Playback.Problem.NoReadySource) {
                HitoLogger.info(CATEGORY, "player.no_source")
                val failed = tried.isNotEmpty()
                if (!failed || !fallbackEnabled || !retry(track)) {
                    val reason = if (failed) {
                        "${track.title} didn't play from any source."
                    } else {
                        "${track.title} has no source that plays right now."
                    }
                    skip(track, because = reason)
                }
            } catch (error: Exception) {
                if (error is HitoAPI.Problem && handleSessionFailure(error)) return@launch
                HitoLogger.info(CATEGORY, "player.control_failure")
                waitForRetry(noticeFor(error))
            }
        }
    }

    private fun startCopy(track: Track, file: File) {
        dropWarm()
        engine.pause()
        engine.replaceItems(null)
        releaseLease()
        setState(State.Loading)
        _positionSec.value = resumeAt ?: 0.0
        val trackDur = track.durationMs.toDouble() / 1000.0
        _durationSec.value = trackDur
        listed = trackDur
        _sourceId.value = null
        _sourceLabel.value = "this phone"
        gainDb = copyGain?.invoke(track.id)
        _pickedSource.value = false
        _retrying.value = null
        stalls = StallWatch()
        _buffering.value = stalls.buffering
        _playingCopy.value = true
        loadArtwork(track)
        HitoLogger.info(CATEGORY, "player.phone_copy_used")
        show(engine.prepareItem(file), recording = track.id, seeks = true)
    }

    fun levelVolume() {
        engine.setLevel(
            if (VolumeLevelling.enabled(store, account)) VolumeLevelling.volume(gainDb) else 1f
        )
    }

    private fun withoutCopy(upcoming: List<Track>): List<String> =
        upcoming.map { it.id }.takeWhile { copyOnPhone?.invoke(it) == null }

    private fun startWarm(track: Track, audio: AudioRequest) {
        _positionSec.value = resumeAt ?: 0.0
        val trackDur = track.durationMs.toDouble() / 1000.0
        _durationSec.value = trackDur
        listed = trackDur
        loadArtwork(track)
        engine.pause()
        engine.replaceItems(null)
        setState(State.Loading)
        attach(audio)
    }

    private fun dropWarm() {
        warming?.first?.cancel()
        warming = null
        val warmCopy = warm ?: return
        warm = null
        scope.launch { playback.release(warmCopy.second.leaseId) }
    }

    private val lookaheadTarget: String?
        get() = lookahead.target(withoutCopy(playQueue.upcoming))

    private fun prewarm(remaining: Double) {
        val quality = StreamingQuality.preferred(store, account)
        val qualityChanged = prequeueContext?.let { it.quality != quality } == true ||
            prequeued?.let { it.context.quality != quality } == true
        if (qualityChanged) {
            invalidatePrequeue()
        }
        val target = lookaheadTarget
        if (warm != null && warm?.first != target) {
            dropWarm()
        }
        if (_state.value != State.Playing ||
            remaining > WARM_LEAD_SEC ||
            warming != null ||
            warm != null ||
            _sleep.value?.choice == SleepTimer.Choice.EndOfTrack ||
            prequeueContext != null ||
            prequeued != null ||
            target == null ||
            target == playQueue.current?.id
        ) {
            return
        }
        val id = UUID.randomUUID()
        val task = scope.launch(start = CoroutineStart.LAZY) {
            while (true) {
                val audio = try {
                    fallbackRefresh?.join()
                    if (warming?.second != id) return@launch
                    playback.acquire(target, allowingSourceFallback = fallbackEnabled)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (warming?.second != id) return@launch
                    if (error is HitoAPI.Problem && handleSessionFailure(error)) {
                        warming = null
                        return@launch
                    }
                    val wait = lookahead.missed(target, Lookahead.Miss.from(error))
                    if (wait == null) {
                        warming = null
                        HitoLogger.info(CATEGORY, "player.prewarm_missed")
                        return@launch
                    }
                    HitoLogger.info(CATEGORY, "player.prewarm_retry")
                    delay((wait * 1000.0).toLong().milliseconds)
                    continue
                }
                if (warming?.second != id) {
                    scope.launch { playback.release(audio.leaseId) }
                    return@launch
                }
                warming = null
                if (lookaheadTarget != target) {
                    scope.launch { playback.release(audio.leaseId) }
                    return@launch
                }
                lookahead.found(target)
                val following = playQueue.following
                if (following != null && following.id == target) {
                    stage(following, audio)
                } else {
                    warm = target to audio
                }
                HitoLogger.info(CATEGORY, "player.prewarmed")
                return@launch
            }
        }
        warming = task to id
        task.start()
    }

    private fun stage(track: Track, audio: AudioRequest) {
        if (audio.recordingId != track.id) {
            scope.launch { playback.release(audio.leaseId) }
            return
        }
        val currentID = playQueue.current?.id
        val currentItemID = engine.currentItemId
        if (prequeued != null ||
            prequeueContext != null ||
            currentID == null ||
            playQueue.following?.id != track.id ||
            currentItemID == null
        ) {
            warm = track.id to audio
            return
        }
        val context = PrequeueContext(
            id = UUID.randomUUID(),
            revision = queueRevision,
            currentID = currentID,
            currentItemID = currentItemID,
            target = track,
            audio = audio,
            quality = StreamingQuality.preferred(store, account)
        )
        prequeueContext = context
        prequeueTask = scope.launch {
            val choice = try {
                playback.stream(audio, quality = context.quality, fromSeconds = 0.0)
            } catch (error: CancellationException) {
                throw error
            } catch (problem: HitoAPI.Problem) {
                if (stopped || prequeueContext?.id != context.id) return@launch
                if (handleSessionFailure(problem)) return@launch
                HitoLogger.info(CATEGORY, "player.next_item_quality_inconclusive")
                lookahead.missed(context.target.id, Lookahead.Miss.Inconclusive)
                invalidatePrequeue(resetLookahead = false)
                return@launch
            } catch (_: Exception) {
                if (stopped || prequeueContext?.id != context.id) return@launch
                lookahead.missed(context.target.id, Lookahead.Miss.Inconclusive)
                invalidatePrequeue(resetLookahead = false)
                return@launch
            }
            if (prequeueContext?.id != context.id) return@launch
            if (!isCurrent(context)) {
                invalidatePrequeue()
                return@launch
            }
            if (audio.sessionCookie(choice.url, api) == null) {
                HitoLogger.error(CATEGORY, "player.next_item_auth_scope_rejected")
                lookahead.missed(context.target.id, Lookahead.Miss.Inconclusive)
                invalidatePrequeue(resetLookahead = false)
                return@launch
            }
            val item = engine.prepareItem(choice.url, audio.headers)
            prequeued = PrequeuedItem(context = context, choice = choice, item = item)
            prequeueContext = null
            prequeueTask = null
            if (!engine.insertAfterCurrent(item)) {
                invalidatePrequeue()
                return@launch
            }
            HitoLogger.info(CATEGORY, "player.next_item_staged", "quality" to choice.quality.rawValue)
        }
    }

    private fun isCurrent(context: PrequeueContext): Boolean =
        !stopped &&
            queueRevision == context.revision &&
            prequeueContext?.id == context.id &&
            playQueue.current?.id == context.currentID &&
            engine.currentItemId == context.currentItemID &&
            playQueue.following?.id == context.target.id &&
            StreamingQuality.preferred(store, account) == context.quality

    private fun invalidatePrequeue(resetLookahead: Boolean = true, preservingWarmFor: String? = null) {
        queueRevision += 1L
        prequeueTask?.cancel()
        prequeueTask = null
        val context = prequeueContext
        if (context != null) {
            prequeueContext = null
            if (preservingWarmFor != null && context.target.id == preservingWarmFor) {
                warm = preservingWarmFor to context.audio
            } else {
                scope.launch { playback.release(context.audio.leaseId) }
            }
        }
        val staged = prequeued
        if (staged != null) {
            prequeued = null
            engine.removeItem(staged.item)
            if (preservingWarmFor != null && staged.context.target.id == preservingWarmFor) {
                warm = preservingWarmFor to staged.context.audio
            } else {
                scope.launch { playback.release(staged.context.audio.leaseId) }
            }
        }
        warming?.first?.cancel()
        warming = null
        if (warm?.first != preservingWarmFor) {
            dropWarm()
        }
        if (resetLookahead) {
            lookahead = Lookahead()
        }
    }

    private fun handoff(track: Track, completedItem: Any?, reason: HandoffReason): Boolean {
        if (interruption.isInterrupted) return false
        val staged = prequeued ?: return false
        if (staged.context.target.id != track.id ||
            staged.context.currentID != playQueue.current?.id ||
            staged.context.currentItemID != completedItem ||
            staged.context.revision != queueRevision ||
            playQueue.following?.id != track.id ||
            StreamingQuality.preferred(store, account) != staged.context.quality ||
            engine.isItemFailed(staged.item) ||
            !engine.containsItem(staged.item)
        ) {
            return false
        }
        val next = playQueue.advance()
        if (next == null || next.id != track.id) {
            invalidatePrequeue()
            syncQueueSnapshot()
            return false
        }
        syncQueueSnapshot()
        settle()
        queueRevision += 1L
        prequeued = null
        if (!engine.advanceToNextItem(staged.item) || engine.currentItemId !== staged.item) {
            engine.removeItem(staged.item)
            scope.launch { playback.release(staged.context.audio.leaseId) }
            load(next)
            return true
        }
        adopt(staged, next, reason)
        return true
    }

    private fun adopt(staged: PrequeuedItem, track: Track, reason: HandoffReason) {
        val shouldPlay = interruption.shouldPlayHandoff(
            ended = reason == HandoffReason.Ended,
            wasPlaying = _state.value == State.Playing
        )
        artworkTask?.cancel()
        artworkTask = null
        releaseLease()
        val audio = staged.context.audio
        leaseId = audio.leaseId
        playingAudio = audio
        streamOffset = staged.choice.startOffset
        streamQuality = staged.choice.quality
        _sourceId.value = audio.sourceId
        _sourceLabel.value = audio.sourceLabel
        gainDb = audio.gainDb
        _pickedSource.value = false
        heardId = audio.recordingId
        checkpoint = ProgressCheckpoint()
        tried.clear()
        tried.add(audio.sourceId)
        passes = RetryPasses()
        _retrying.value = null
        resumeAt = null
        _positionSec.value = staged.choice.startOffset
        val trackDur = track.durationMs.toDouble() / 1000.0
        _durationSec.value = trackDur
        listed = trackDur
        _notice.value = staged.choice.fallback
        refreshFallback()
        lookahead = Lookahead()
        stalls = StallWatch()
        _buffering.value = stalls.buffering
        deadline?.cancel()
        deadline = null
        loadArtwork(track)
        remember()
        if (shouldPlay) {
            if (!engine.activateAudioSession()) {
                waitForRetry("Audio couldn't start. Press play to try again.")
                return
            }
            handoffStarting = staged.item
            engine.setPlaybackSpeed(_speed.value.toFloat())
            engine.play()
            setState(State.Playing)
        } else {
            handoffStarting = null
            engine.pause()
            setState(State.Paused)
        }
        publish()
        HitoLogger.info(CATEGORY, "player.next_item_started")
    }

    private fun moveOn(move: Lookahead.Move): Pair<Track?, List<Track>> {
        val upcomingTracks = playQueue.upcoming
        val passing = lookahead.passing(withoutCopy(upcomingTracks), on = move)
        if (passing >= upcomingTracks.size && passing != 0) {
            return null to upcomingTracks
        }
        repeat(passing) {
            playQueue.advance()
        }
        return playQueue.advance() to upcomingTracks.take(passing)
    }

    private fun attach(audio: AudioRequest, picked: Boolean = false) {
        if (audio.leaseId != leaseId) releaseLease()
        if (audio.sourceId != _sourceId.value || audio.recordingId != heardId) {
            stalls = StallWatch()
            _buffering.value = stalls.buffering
        }
        _retrying.value = null
        leaseId = audio.leaseId
        tried.add(audio.sourceId)
        _sourceLabel.value = audio.sourceLabel
        gainDb = audio.gainDb
        _sourceId.value = audio.sourceId
        _pickedSource.value = picked
        playingAudio = audio
        stream(audio, fromSeconds = resumeAt ?: 0.0)
    }

    private fun stream(audio: AudioRequest, fromSeconds: Double) {
        if (stopped) return
        val quality = StreamingQuality.preferred(store, account)
        val original = StreamChoice(
            url = audio.url,
            quality = StreamingQuality.ORIGINAL,
            startOffset = 0.0,
            fallback = null
        )
        preflight?.cancel()
        if (quality == StreamingQuality.ORIGINAL) {
            present(audio, original)
            return
        }
        setState(State.Loading)
        publish()
        preflight = scope.launch {
            val choice = try {
                playback.stream(audio, quality = quality, fromSeconds = fromSeconds)
            } catch (error: CancellationException) {
                throw error
            } catch (problem: HitoAPI.Problem) {
                if (stopped || leaseId != audio.leaseId) return@launch
                if (handleSessionFailure(problem)) return@launch
                waitForRetry(noticeFor(problem))
                return@launch
            } catch (error: Exception) {
                if (stopped || leaseId != audio.leaseId) return@launch
                waitForRetry(noticeFor(error))
                return@launch
            }
            if (leaseId != audio.leaseId) return@launch
            present(audio, choice)
        }
    }

    private fun present(audio: AudioRequest, choice: StreamChoice) {
        if (stopped) return
        if (interruption.isInterrupted) {
            releaseLease()
            setState(State.Paused)
            return
        }
        if (audio.sessionCookie(choice.url, api) == null) {
            HitoLogger.error(CATEGORY, "player.audio_auth_scope_rejected")
            val track = playQueue.current
            if (track != null) {
                _notice.value = "Hito couldn't safely authorize audio for ${track.title}."
                engine.pause()
                engine.replaceItems(null)
                releaseLease()
                if (SourceFallback.allows(tried = tried.size, enabled = fallbackEnabled)) {
                    start(track)
                    _notice.value = "Hito couldn't safely authorize audio for ${track.title}. Trying the next source."
                } else {
                    skip(track, because = "Hito couldn't safely authorize audio for ${track.title}.")
                }
            }
            return
        }
        streamOffset = choice.startOffset
        streamQuality = choice.quality
        if (choice.fallback != null) {
            _notice.value = choice.fallback
            HitoLogger.info(CATEGORY, "player.quality_fallback")
        }
        show(
            engine.prepareItem(choice.url, audio.headers),
            recording = audio.recordingId,
            seeks = choice.quality == StreamingQuality.ORIGINAL
        )
    }

    private fun show(item: Any, recording: String, seeks: Boolean) {
        if (!engine.activateAudioSession()) {
            waitForRetry("Audio couldn't start. Press play to try again.")
            return
        }
        engine.replaceItems(item)
        heardId = recording
        checkpoint.presentedNewItem()
        val pendingResume = resumeAt
        if (pendingResume != null) {
            resumeAt = null
            _positionSec.value = pendingResume
            if (seeks) {
                engine.seekTo(pendingResume)
            }
        }
        if (staysPaused || !interruption.mayPlay) {
            staysPaused = false
            engine.pause()
            setState(State.Paused)
        } else {
            handoffStarting = item
            engine.setPlaybackSpeed(_speed.value.toFloat())
            engine.play()
            setState(State.Playing)
            HitoLogger.info(CATEGORY, "player.started")
        }
        publish()
    }

    private fun failed(item: Any?) {
        if (item == null || item != engine.currentItemId) return
        val track = playQueue.current ?: return
        invalidatePrequeue()
        engine.replaceItems(null)
        val audio = playingAudio
        if (streamQuality != StreamingQuality.ORIGINAL && audio != null && audio.leaseId == leaseId) {
            HitoLogger.info(CATEGORY, "player.converted_failed")
            resumeAt = _positionSec.value
            present(
                audio,
                StreamChoice(
                    url = audio.url,
                    quality = StreamingQuality.ORIGINAL,
                    startOffset = 0.0,
                    fallback = StreamChoice.ORIGINAL_ONLY
                )
            )
            return
        }
        if (_playingCopy.value) {
            HitoLogger.info(CATEGORY, "player.phone_copy_failed")
            brokenCopy = track.id
            resumeAt = _positionSec.value
            releaseLease()
            _notice.value = "The copy of ${track.title} on this phone didn't play. Trying your server."
            start(track)
            return
        }
        HitoLogger.info(CATEGORY, "player.source_failed")
        val failedLabel = _sourceLabel.value ?: "That source"
        if (!SourceFallback.allows(tried = tried.size, enabled = fallbackEnabled)) {
            HitoLogger.info(CATEGORY, "player.fallback_declined")
            val reason = if (fallbackEnabled) {
                "${track.title} didn't play from any of its sources."
            } else {
                "$failedLabel didn't play ${track.title}. Trying the next source is off in Settings."
            }
            skip(track, because = reason)
            return
        }
        _notice.value = "$failedLabel didn't play ${track.title}. Trying the next source."
        start(track)
    }

    private fun retry(track: Track): Boolean {
        val pass = passes.next() ?: return false
        _retrying.value = pass
        tried.clear()
        setState(State.Loading)
        HitoLogger.info(CATEGORY, "player.retry")
        loading = scope.launch {
            delay((pass.wait * 1000.0).toLong().milliseconds)
            start(track)
        }
        return true
    }

    private fun checkPlayback(trigger: String) {
        if (stopped) return
        if (trigger == "route") handoffStarting = null
        val now = ElapsedTime.now()
        val before = stalls.engine
        stalls.observe(truth(), at = now)
        _buffering.value = stalls.buffering
        if (stalls.engine != before) {
            if (engine.isReady) {
                onPositionTick(engine.currentPositionSeconds, engine.currentDurationSeconds)
            }
            HitoLogger.info(
                CATEGORY,
                "player.engine_changed",
                "to" to stalls.engine.name.lowercase(),
                "trigger" to trigger,
                "at_s" to _positionSec.value.toInt()
            )
            publish()
        }
        val step = stalls.step(at = now)
        if (step != null) {
            recover(step)
            return
        }
        scheduleDeadline()
    }

    private fun truth(): StallWatch.Engine {
        val enginePlaying = engine.isPlaying
        if (_state.value == State.Paused &&
            playQueue.current != null &&
            !checkpoint.isFinished &&
            interruption.canReconcilePlayingState(enginePlaying)
        ) {
            HitoLogger.info(CATEGORY, "player.engine_resumed")
            setState(State.Playing)
        }
        if (_state.value != State.Playing) return StallWatch.Engine.STOPPED
        if (enginePlaying) {
            handoffStarting = null
            return StallWatch.Engine.PLAYING
        }
        if (!engine.isReady) {
            return StallWatch.Engine.WAITING
        }
        val pending = handoffStarting != null && handoffStarting === engine.currentItemId
        val observation = StallWatch.pausedItem(readyToPlay = true, handoffPending = pending)
        if (observation != StallWatch.Engine.STOPPED) return observation
        HitoLogger.info(CATEGORY, "player.paused_by_system")
        setState(State.Paused)
        handoffStarting = null
        settle()
        return StallWatch.Engine.STOPPED
    }

    private fun scheduleDeadline() {
        deadline?.cancel()
        val due = stalls.due ?: return
        deadline = scope.launch {
            val waitMs = (due - ElapsedTime.now()).inWholeMilliseconds.coerceAtLeast(0L)
            if (waitMs > 0L) delay(waitMs)
            checkPlayback("deadline")
        }
    }

    private fun recover(step: StallWatch.Step) {
        when (step) {
            StallWatch.Step.REBUILD -> rebuild()
            StallWatch.Step.NEXT_SOURCE -> {
                HitoLogger.info(CATEGORY, "player.stall_next_source")
                resumeAt = _positionSec.value
                val item = engine.currentItemId
                val track = playQueue.current
                if (item != null) {
                    failed(item)
                } else if (track != null) {
                    start(track)
                }
            }
            StallWatch.Step.GIVE_UP -> {
                HitoLogger.info(CATEGORY, "player.stall_gave_up")
                waitForRetry("Hito can't reach your server. Press play to try again.")
            }
        }
    }

    private fun rebuild() {
        if (_playingCopy.value) {
            failed(engine.currentItemId)
            return
        }
        val audio = playingAudio ?: return
        if (audio.leaseId != leaseId) return
        HitoLogger.info(CATEGORY, "player.stall_rebuild", "at_s" to _positionSec.value.toInt())
        val at = _positionSec.value
        loading?.cancel()
        loading = scope.launch {
            val renewed = try {
                playback.renew(audio)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Playback.Problem.NoReadySource) {
                if (leaseId != audio.leaseId) return@launch
                HitoLogger.info(CATEGORY, "player.stall_source_missing")
                recover(StallWatch.Step.NEXT_SOURCE)
                return@launch
            } catch (_: HitoAPI.Problem.NoAnswer) {
                if (leaseId != audio.leaseId) return@launch
                HitoLogger.info(CATEGORY, "player.stall_server_unreachable")
                stalls.rebuilt(StallWatch.Reach.UNREACHABLE, at = ElapsedTime.now())
                checkPlayback("rebuild")
                return@launch
            } catch (error: Exception) {
                if (leaseId != audio.leaseId) return@launch
                HitoLogger.info(CATEGORY, "player.stall_rebuild_failed")
                if (error is HitoAPI.Problem && handleSessionFailure(error)) return@launch
                if (error is HitoAPI.Problem.Refused && (error.status == 404 || error.status == 409)) {
                    recover(StallWatch.Step.NEXT_SOURCE)
                    return@launch
                }
                waitForRetry(noticeFor(error))
                return@launch
            }
            if (leaseId != audio.leaseId || _state.value != State.Playing) return@launch
            if (renewed.leaseId == audio.leaseId) {
                HitoLogger.info(CATEGORY, "player.stall_rebuilt", "lease" to "kept")
            } else {
                HitoLogger.info(CATEGORY, "player.stall_rebuilt", "lease" to "renewed")
            }
            stalls.rebuilt(StallWatch.Reach.ANSWERED, at = ElapsedTime.now())
            resumeAt = at
            attach(renewed)
            checkPlayback("rebuilt")
        }
    }

    private fun handleSessionFailure(problem: HitoAPI.Problem): Boolean {
        if (problem != HitoAPI.Problem.SignedOut && problem != HitoAPI.Problem.Locked) return false
        sessionFailure?.invoke(problem)
        return true
    }

    private fun noticeFor(error: Throwable): String = when (error) {
        is HitoAPI.Problem.NoAnswer -> "Hito can't reach your server. Press play to try again."
        is HitoAPI.Problem.Certificate -> "The server connection isn't trusted. Check the server and try again."
        is HitoAPI.Problem.Refused -> when (error.status) {
            403 -> "The server denied playback. Check your access and try again."
            429 -> "The server is busy. Press play to try again."
            404, 409 -> "The server couldn't confirm playback. Press play to try again."
            else -> "The server refused playback (${error.status}). Press play to try again."
        }
        is HitoAPI.Problem.CredentialsRequired ->
            "This source needs updated credentials. Review its connection, then press play to retry."
        is HitoAPI.Problem.ProviderBusy -> HitoAPI.Problem.PROVIDER_BUSY_MESSAGE
        is HitoAPI.Problem.Unexpected -> if (error.status == 200) {
            "The server response couldn't be read. Press play to try again."
        } else {
            "The server returned an error (${error.status}). Press play to try again."
        }
        else -> "The server couldn't confirm playback. Press play to try again."
    }

    private fun waitForRetry(message: String) {
        if (stopped) return
        interruption.requestPause()
        interruptionNeedsReopen = false
        interruptedTrackID = null
        handoffStarting = null
        invalidatePrequeue()
        val at = resumeAt ?: _positionSec.value
        _positionSec.value = at
        resumeAt = at
        _retrying.value = null
        deadline?.cancel()
        deadline = null
        engine.pause()
        engine.replaceItems(null)
        releaseLease()
        setState(State.Paused)
        _notice.value = message
        remember()
        checkPlayback("retry")
        publish()
    }

    private fun skip(track: Track, because: String) {
        invalidatePrequeue(preservingWarmFor = playQueue.following?.id)
        _notice.value = because
        resumeAt = null
        passes = RetryPasses()
        _retrying.value = null
        engine.replaceItems(null)
        val following = failureWalk.advanceAfterFailure(playQueue)
        syncQueueSnapshot()
        if (following != null) {
            checkpoint.waitingForNewItem()
            tried.clear()
            start(following)
        } else {
            interruption.invalidate()
            interruptionNeedsReopen = false
            interruptedTrackID = null
            releaseLease()
            setState(State.Idle)
            publish()
        }
    }

    override fun onPositionTick(seconds: Double, streamDurationSeconds: Double?) {
        if (stopped || !seconds.isFinite() || _state.value == State.Loading) return
        val adjusted = seconds + streamOffset
        if (_state.value == State.Playing && engine.playbackRate > 0f) {
            val prev = lastProgress
            if (prev != null && adjusted > prev) {
                failureWalk.reset()
            }
        }
        lastProgress = adjusted
        _positionSec.value = adjusted
        val stream = when {
            streamDurationSeconds != null && streamDurationSeconds.isFinite() && streamDurationSeconds > 0.0 ->
                streamDurationSeconds + streamOffset
            streamQuality != StreamingQuality.ORIGINAL && listed > 0.0 -> listed
            else -> return
        }
        val length = PlaybackClock.length(stream = stream, listed = listed)
        _durationSec.value = length
        prewarm(remaining = length - adjusted)
        if (abs(adjusted - remembered) >= 5.0) remember()
        val id = heardId
        if (_state.value == State.Playing && id != null) {
            checkpoint.observe(adjusted)?.let { report(id, it) }
        }
        if (_state.value == State.Playing && PlaybackClock.pastTheEnd(adjusted, length, stream)) {
            HitoLogger.info(CATEGORY, "player.ended_at_real_length")
            engine.currentItemId?.let { onItemEnded(it) }
        }
    }

    override fun onEngineStateChanged(isPlaying: Boolean, isBuffering: Boolean, isReady: Boolean) {
        checkPlayback("engine")
    }

    override fun onItemEnded(itemId: Any) {
        if (stopped || itemId !== engine.currentItemId) return
        finish(itemId)
    }

    override fun onItemAdvanced(from: Any, to: Any) {
        if (stopped || to !== engine.currentItemId || prequeued?.item !== to) return
        finish(from)
    }

    private fun finish(itemId: Any) {
        if (checkpoint.isFinished) return
        failureWalk.reset()
        val currentDuration = _durationSec.value
        val end = if (currentDuration.isFinite() && currentDuration > 0.0) currentDuration else listed
        heardId?.let { id ->
            checkpoint.finish(at = end)?.let { report(id, it) }
        }
        if (_sleep.value?.choice == SleepTimer.Choice.EndOfTrack) {
            restAfterTrack()
            return
        }
        val following = playQueue.following
        if (following != null && handoff(following, completedItem = itemId, reason = HandoffReason.Ended)) {
            return
        }
        val move = moveOn(Lookahead.Move.ENDED)
        syncQueueSnapshot()
        val warmTarget = if (prequeued?.let { engine.isItemFailed(it.item) } == true) {
            null
        } else {
            move.first?.id
        }
        invalidatePrequeue(resetLookahead = false, preservingWarmFor = warmTarget)
        val next = move.first
        if (next != null) {
            load(next)
        } else {
            engine.pause()
            setState(State.Paused)
            seek(0.0, reopeningFinishedTrack = false)
        }
        if (move.second.isNotEmpty()) {
            HitoLogger.info(CATEGORY, "player.boundary_passed", "count" to move.second.size)
            _notice.value = Lookahead.notice(move.second.map { it.title })
        }
    }

    override fun onItemFailed(itemId: Any) {
        if (stopped || itemId !== engine.currentItemId) return
        if (_state.value != State.Playing || _playingCopy.value) {
            failed(itemId)
            return
        }
        HitoLogger.info(CATEGORY, "player.item_failed")
        val step = stalls.failed(at = ElapsedTime.now())
        _buffering.value = stalls.buffering
        publish()
        scheduleDeadline()
        recover(step)
    }

    override fun onStreamError(message: String?) {
        HitoLogger.info(CATEGORY, "player.stream_error", "code" to (message ?: "unknown"))
        checkPlayback("stream_error")
    }

    override fun onRouteOldDeviceUnavailable() {
        if (interruption.hasPlaybackIntent) {
            pause()
        }
    }

    override fun onNetworkChanged(satisfied: Boolean) {
        HitoLogger.info(CATEGORY, "player.network_changed", "satisfied" to satisfied)
        checkPlayback("network")
    }

    override fun onAudioFocusChanged(event: PlaybackInterruption.Event, shouldResume: Boolean) {
        if (stopped) return
        when (event) {
            PlaybackInterruption.Event.BEGAN -> {
                val hadIntent = interruption.mayPlay
                if (interruption.handle(PlaybackInterruption.Event.BEGAN) != PlaybackInterruption.Decision.HOLD) return
                engine.pause()
                stalls.observe(StallWatch.Engine.STOPPED, at = ElapsedTime.now())
                _buffering.value = stalls.buffering
                deadline?.cancel()
                deadline = null
                val track = playQueue.current
                if (track == null || checkpoint.isFinished) {
                    cancelPlaybackIntent()
                    setState(State.Paused)
                    publish()
                    return
                }
                val item = engine.currentItemId
                val needsReopen = _state.value == State.Loading || item == null || !engine.isReady
                if (item != null && !(_state.value == State.Loading && resumeAt != null)) {
                    val seconds = engine.currentPositionSeconds + streamOffset
                    if (seconds.isFinite() && seconds >= 0.0) {
                        _positionSec.value = seconds
                    }
                }
                handoffStarting = null
                loading?.cancel()
                loading = null
                preflight?.cancel()
                preflight = null
                invalidatePrequeue()
                if (needsReopen) {
                    resumeAt = resumeAt ?: _positionSec.value
                    interruptionNeedsReopen = true
                    interruptedTrackID = if (hadIntent) track.id else null
                    engine.replaceItems(null)
                    releaseLease()
                } else {
                    resumeAt = null
                    interruptionNeedsReopen = false
                    interruptedTrackID = if (hadIntent) track.id else null
                }
                if (hadIntent) settle()
                setState(State.Paused)
                remember()
                if (!hadIntent) interruption.requestPause()
                publish()
            }
            PlaybackInterruption.Event.ENDED -> {
                val decision = interruption.handle(PlaybackInterruption.Event.ENDED, shouldResume = shouldResume)
                if (decision != PlaybackInterruption.Decision.RESUME) {
                    interruptionNeedsReopen = false
                    interruptedTrackID = null
                    publish()
                    return
                }
                val track = playQueue.current
                if (track == null || track.id != interruptedTrackID || checkpoint.isFinished) {
                    interruption.invalidate()
                    interruptionNeedsReopen = false
                    interruptedTrackID = null
                    publish()
                    return
                }
                val needsReopen = interruptionNeedsReopen || engine.currentItemId == null || !engine.isReady
                interruptionNeedsReopen = false
                interruptedTrackID = null
                if (needsReopen) {
                    if (!engine.activateAudioSession()) {
                        waitForRetry("Audio couldn't resume. Press play to try again.")
                        return
                    }
                    load(track)
                    return
                }
                resumeCurrentItem()
            }
        }
    }

    private fun loadArtwork(track: Track) {
        if (stopped) return
        currentArtwork = null
        artworkTask?.cancel()
        artworkTask = scope.launch {
            val request = api.request(track.artworkPath, CoverSize.Large.query(track.artworkPath))
            val loaded = artworkCache.image(request, pixels = CoverSize.Large.pixels, offline = _playingCopy.value)
            val encoded = loaded?.let { NowPlayingArtwork.encode(it) }
            if (stopped || playQueue.current?.id != track.id) return@launch
            if (loaded == null) {
                _coverTone.value = CoverTone.NEUTRAL
                return@launch
            }
            currentArtwork = encoded
            publish()
            takeCoverTone(loaded, track)
        }
    }

    private fun showCoverTone(track: Track) {
        artworkTask?.cancel()
        artworkTask = scope.launch {
            val request = api.request(track.artworkPath, CoverSize.Large.query(track.artworkPath))
            val loaded = artworkCache.image(request, pixels = CoverSize.Large.pixels) ?: return@launch
            takeCoverTone(loaded, track)
        }
    }

    private suspend fun takeCoverTone(cover: Bitmap, track: Track) {
        val tone = withContext(Dispatchers.Default) { coverTone(cover) }
        if (!stopped && playQueue.current?.id == track.id) _coverTone.value = tone
    }

    private fun publish() {
        if (stopped) {
            engine.updateNowPlaying(null, 0.0, 0.0, 0.0, null)
            return
        }
        val track = playQueue.current
        if (track == null) {
            engine.updateNowPlaying(null, 0.0, 0.0, 0.0, null)
            return
        }
        engine.updateNowPlaying(
            track = track,
            durationSec = _durationSec.value,
            positionSec = _positionSec.value,
            rate = stalls.rate(_speed.value),
            artwork = currentArtwork
        )
    }

    companion object {
        private const val CATEGORY: String = "player"
        private const val WARM_LEAD_SEC: Double = 30.0

        fun progressFraction(position: Double, duration: Double): Float =
            if (duration > 0.0) min(max(position / duration, 0.0), 1.0).toFloat() else 0f

        fun searchingText(retrying: RetryPasses.Pass?): String =
            retrying?.let { "Trying again (${it.attempt} of ${it.of})…" } ?: "Finding a source…"

        fun subtitleText(
            state: State,
            buffering: Boolean,
            retrying: RetryPasses.Pass?,
            notice: String?,
            current: Track?,
            sourceLabel: String?
        ): String {
            if (retrying != null) return searchingText(retrying)
            if (buffering) return "Buffering…"
            if (notice != null) return notice
            val track = current ?: return ""
            if (state == State.Loading) return searchingText(null)
            return sourceLabel?.let { "${track.artist} · from $it" } ?: track.artist
        }
    }
}
