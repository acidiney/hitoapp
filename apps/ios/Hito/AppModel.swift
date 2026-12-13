import Foundation
import HitoKit
import Observation
import OSLog

@MainActor
@Observable
final class AppModel {
    struct AccountDeletionContext {
        fileprivate let generation: Int
        let address: ServerAddress
        let userID: String
        fileprivate let username: String
        fileprivate let token: String
        fileprivate let player: Player
    }

    enum Step: Equatable {
        case opening
        case connecting(ServerAddress)
        case choose
        case address
        case unencrypted(FoundServer)
        case createAdministrator(ServerAddress)
        case signIn(ServerAddress, reason: String?)
        case unreachable(ServerAddress)
        case locked(ServerAddress, User)
        case signedIn(ServerAddress, User)
    }

    private(set) var step: Step = .opening {
        didSet { follow(step) }
    }
    private(set) var api: HitoAPI?
    private(set) var player: Player?
    var accountSync: (api: HitoAPI, device: String)? {
        guard let api, let player else { return nil }
        return (api, player.device)
    }
    private(set) var recent: [RecentServer] = []
    private(set) var artworkCache = ArtworkCache()
    private(set) var artworkRetries = ArtworkRetries()
    private(set) var artworkSessionID = UUID()
    private let connection = ServerConnection()
    private let account = AccountSession()
    private let store = ServerStore()
    private let log = Logger(subsystem: "app.hito", category: "connection")
    private var reconnecting: Task<Void, Never>?
    private var generation = 0

    func open() async {
        recent = store.recent
        guard let server = store.current else {
            step = .choose
            return
        }
        step = .connecting(server.address)
        await reopen(server.address, generation: begin())
    }

    func find(_ input: ServerAddressInput) async throws {
        let current = begin()
        let found = try await connection.find(input)
        guard current == generation else { throw CancellationError() }
        log.info("connection.found")
        proceed(found)
    }

    func choose(_ server: RecentServer) async throws {
        let current = begin()
        let next = try await connection.check(server.address)
        guard current == generation else { throw CancellationError() }
        if store.token(for: server.address) != nil, !store.needsUnencryptedNotice(server.address) {
            store.use(server.address)
            recent = store.recent
            await reopen(server.address, generation: current)
            return
        }
        proceed(FoundServer(address: server.address, next: next))
    }

    func alreadySetUp(_ address: ServerAddress) {
        step = .signIn(address, reason: "This server is already set up. Sign in instead.")
    }

    func connectAnyway(_ found: FoundServer) {
        store.acceptUnencrypted(found.address)
        proceed(found)
    }

    func changeAddress() {
        begin()
        step = .address
    }

    func cancelConnectionSearch() {
        _ = begin()
    }

    func chooseServer() {
        begin()
        step = .address
    }

    func backToChoice() {
        begin()
        step = .choose
    }

    func forget(_ server: RecentServer) {
        begin()
        store.forget(server.address)
        recent = store.recent
    }

    func createAdministrator(at address: ServerAddress, username: String, password: String) async throws {
        let current = begin()
        let created = try await account.createAdministrator(at: address, username: username, password: password)
        guard current == generation else {
            endSession(created.token, at: address)
            throw CancellationError()
        }
        do {
            try finish(created, at: address)
        } catch {
            step = .signIn(address, reason: "Your account is ready, but this phone couldn't keep you signed in. Sign in to continue.")
        }
    }

    func signIn(at address: ServerAddress, username: String, password: String) async throws {
        let current = begin()
        let signedIn = try await account.signIn(at: address, username: username, password: password)
        guard current == generation else {
            endSession(signedIn.token, at: address)
            throw CancellationError()
        }
        try finish(signedIn, at: address)
    }

    func signOut() {
        guard case let .signedIn(address, _) = step else { return }
        _ = begin()
        let token = store.token(for: address)
        store.forgetToken(for: address)
        step = .signIn(address, reason: "You signed out.")
        if let token { endSession(token, at: address) }
    }

    private func endSession(_ token: String, at address: ServerAddress) {
        Task { [account, log] in
            do {
                try await account.signOut(at: address, token: token)
            } catch {
                log.info("connection.sign_out_unconfirmed")
            }
        }
    }

    var serverUnreachable = false

    func handle(_ error: Error) {
        switch error as? HitoAPI.Problem {
        case .signedOut:
            guard case let .signedIn(address, _) = step else { return }
            _ = begin()
            store.forgetToken(for: address)
            step = .signIn(address, reason: "Your session ended. Sign in again.")
        case .locked:
            Task { await checkLock() }
        case .noAnswer:
            serverUnreachable = true
        default:
            break
        }
    }

    var pendingSignIn: PluginSignIn.Attempt? {
        api.flatMap { store.pendingSignIn(on: $0.address) }
    }

    func keep(_ attempt: PluginSignIn.Attempt) {
        guard let api else { return }
        store.keep(attempt, on: api.address)
    }

    func forgetSignIn() {
        guard let api else { return }
        store.forgetSignIn(on: api.address)
    }

    func renamed(_ user: User) {
        guard case let .signedIn(address, _) = step else { return }
        step = .signedIn(address, user)
    }

    private func follow(_ step: Step) {
        switch step {
        case let .signedIn(address, user):
            let account = "\(address.origin.absoluteString)|\(user.id)"
            guard api?.address != address || player?.account != account, let token = store.token(for: address) else { return }
            player?.stop()
            resetArtworkSession()
            let api = HitoAPI(address: address, token: token)
            self.api = api
            let player = Player(api: api, account: account, artworkCache: artworkCache)
            self.player = player
            player.sessionFailure = { [weak self, weak player] problem in
                guard let self, let player else { return }
                self.playbackSessionFailed(problem, from: player)
            }
            Task { await player.restore() }
        case .locked:
            player?.stop()
            player = nil
            api = nil
            resetArtworkSession()
        default:
            player?.stop()
            player = nil
            api = nil
            resetArtworkSession()
        }
    }

    private func playbackSessionFailed(_ problem: HitoAPI.Problem, from player: Player) {
        guard self.player === player,
              case let .signedIn(address, user) = step,
              player.account == "\(address.origin.absoluteString)|\(user.id)" else { return }
        switch problem {
        case .signedOut:
            _ = begin()
            store.forgetToken(for: address)
            step = .signIn(address, reason: "Your session ended. Sign in again.")
        case .locked:
            _ = begin()
            step = .locked(address, user)
        default:
            break
        }
    }

    func changeServer() {
        begin()
        recent = store.recent
        step = .choose
    }

    @discardableResult
    private func begin() -> Int {
        reconnecting?.cancel()
        reconnecting = nil
        generation += 1
        return generation
    }

    func remembered(on address: ServerAddress) -> RecentServer? {
        store.recent.first { $0.address == address && $0.username != nil }
    }

    func forgetMe(on address: ServerAddress) {
        store.forgetAccount(on: address)
        recent = store.recent
    }

    func accountDeletionContext() -> AccountDeletionContext? {
        guard case let .signedIn(address, user) = step,
              let token = store.token(for: address),
              let player else { return nil }
        return AccountDeletionContext(generation: generation, address: address, userID: user.id, username: user.username, token: token, player: player)
    }

    func isCurrent(_ context: AccountDeletionContext) -> Bool {
        guard context.generation == generation,
              case let .signedIn(address, user) = step else { return false }
        return address == context.address && user.id == context.userID
    }

    func deleteCompleted(_ context: AccountDeletionContext) {
        context.player.clearAccountData()
        store.forgetDeletedAccount(on: context.address, userID: context.userID, username: context.username, token: context.token)
        recent = store.recent
        guard isCurrent(context) else { return }
        let address = context.address
        _ = begin()
        step = .signIn(address, reason: "Your account was deleted.")
    }

    private func resetArtworkSession() {
        let retired = artworkCache
        artworkCache = ArtworkCache()
        artworkRetries = ArtworkRetries()
        artworkSessionID = UUID()
        Task { await retired.retire() }
    }

    func checkLock() async {
        guard case let .signedIn(address, user) = step, let token = store.token(for: address) else { return }
        let current = generation
        let status: LockStatus?
        do {
            status = try await account.recordActivity(at: address, token: token)
        } catch AccountSession.Problem.locked {
            status = LockStatus(pinEnabled: true, idleMinutes: 0, locked: true)
        } catch AccountSession.Problem.signedOut {
            guard current == generation,
                  case let .signedIn(activeAddress, activeUser) = step,
                  activeAddress == address, activeUser.id == user.id else { return }
            store.forgetToken(for: address)
            step = .signIn(address, reason: "Your session ended. Sign in again.")
            return
        } catch {
            guard current == generation,
                  case let .signedIn(activeAddress, activeUser) = step,
                  activeAddress == address, activeUser.id == user.id else { return }
            serverUnreachable = true
            return
        }
        guard current == generation,
              case let .signedIn(activeAddress, activeUser) = step,
              activeAddress == address, activeUser.id == user.id else { return }
        serverUnreachable = false
        if let status, status.locked, current == generation, case .signedIn(address, _) = step {
            step = .locked(address, user)
        }
    }

    func unlock(pin: String) async throws -> Bool {
        guard case let .locked(address, _) = step, let token = store.token(for: address) else { return false }
        let current = generation
        switch try await account.unlock(at: address, token: token, pin: pin) {
        case .unlocked:
            guard current == generation, case .locked(address, _) = step else { return false }
            let currentUser: User
            do {
                currentUser = try await account.currentUser(at: address, token: token)
            } catch AccountSession.Problem.signedOut {
                guard current == generation, case .locked(address, _) = step else { return false }
                store.forgetToken(for: address)
                step = .signIn(address, reason: "Your session ended. Sign in again.")
                return true
            } catch {
                guard current == generation, case .locked(address, _) = step else { return false }
                store.forgetToken(for: address)
                endSession(token, at: address)
                step = .signIn(address, reason: "Couldn't restore your account. Sign in again.")
                return true
            }
            guard current == generation, case .locked(address, _) = step else { return false }
            store.use(address, user: currentUser)
            recent = store.recent
            step = .signedIn(address, currentUser)
            return true
        case .wrongPin:
            return false
        case .signedOut:
            guard current == generation, case .locked(address, _) = step else { return false }
            store.forgetToken(for: address)
            step = .signIn(address, reason: "Too many wrong PINs. Sign in again.")
            return true
        }
    }

    func signOutWhileLocked() {
        guard case let .locked(address, _) = step else { return }
        _ = begin()
        let token = store.token(for: address)
        store.forgetToken(for: address)
        step = .signIn(address, reason: "You signed out.")
        if let token { endSession(token, at: address) }
    }

    private func proceed(_ found: FoundServer) {
        if store.needsUnencryptedNotice(found.address) {
            step = .unencrypted(found)
            return
        }
        store.use(found.address)
        recent = store.recent
        if found.next == .signIn, store.token(for: found.address) != nil {
            let current = begin()
            Task { await reopen(found.address, generation: current) }
            return
        }
        step = found.next == .createAdministrator ? .createAdministrator(found.address) : .signIn(found.address, reason: nil)
    }

    private func finish(_ signedIn: SignedIn, at address: ServerAddress) throws {
        do {
            try store.save(token: signedIn.token, for: address)
        } catch {
            log.error("connection.session_not_kept")
            endSession(signedIn.token, at: address)
            throw error
        }
        store.use(address, user: signedIn.user)
        recent = store.recent
        log.info("connection.signed_in")
        step = .signedIn(address, signedIn.user)
    }

    private func reopen(_ address: ServerAddress, generation current: Int) async {
        guard let token = store.token(for: address) else {
            await checkThenSignIn(address, generation: current)
            return
        }
        do {
            let user = try await account.currentUser(at: address, token: token)
            guard current == generation else { return }
            step = .signedIn(address, user)
            await checkLock()
        } catch AccountSession.Problem.locked {
            guard current == generation else { return }
            if let server = store.recent.first(where: { $0.address == address }), let username = server.username {
                step = .locked(address, User(id: "pending", username: username, admin: server.admin ?? false, displayName: server.displayName))
            } else {
                step = .signIn(address, reason: nil)
            }
        } catch AccountSession.Problem.signedOut {
            guard current == generation else { return }
            store.forgetToken(for: address)
            step = .signIn(address, reason: "This device was signed out. Sign in again.")
        } catch {
            waitForServer(address, generation: current)
        }
    }

    private func checkThenSignIn(_ address: ServerAddress, generation current: Int) async {
        do {
            let next = try await connection.check(address)
            guard current == generation else { return }
            step = next == .createAdministrator ? .createAdministrator(address) : .signIn(address, reason: nil)
        } catch {
            waitForServer(address, generation: current)
        }
    }

    private func waitForServer(_ address: ServerAddress, generation current: Int) {
        guard current == generation else { return }
        log.info("connection.unreachable_at_open")
        step = .unreachable(address)
        reconnecting?.cancel()
        reconnecting = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(10))
                guard let self, !Task.isCancelled, current == self.generation, case .unreachable(address) = self.step else { return }
                if (try? await self.connection.check(address)) != nil {
                    await self.reopen(address, generation: current)
                    return
                }
            }
        }
    }
}
