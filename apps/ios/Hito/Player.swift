import AVFoundation
import HitoKit
import MediaPlayer
import Network
import OSLog
import UIKit

@MainActor
@Observable
final class Player {
    private enum HandoffReason: Equatable {
        case chosen
        case ended
    }

    private struct PrequeueContext {
        let id: UUID
        let revision: UInt64
        let currentID: String
        let currentItemID: ObjectIdentifier
        let target: Track
        let audio: AudioRequest
        let quality: StreamingQuality
    }

    private struct PrequeuedItem {
        let context: PrequeueContext
        let choice: StreamChoice
        let item: AVPlayerItem
    }

    enum State: Equatable {
        case idle
        case loading
        case playing
        case paused
    }

    private(set) var queue = PlayQueue() {
        didSet {
            announce()
            continueWithSimilar()
        }
    }
    private(set) var state = State.idle {
        didSet { announce() }
    }
    private(set) var position: Double = 0
    private(set) var duration: Double = 0
    private(set) var sourceLabel: String?
    private(set) var notice: String?
    private(set) var sourceId: String?
    private(set) var pickedSource = false
    private(set) var removed: (track: Track, undo: PlayQueue.Removed)?
    private(set) var liked: Set<String> = []
    private(set) var unliked: Set<String> = []
    private(set) var retrying: RetryPasses.Pass?
    private(set) var speed: Double = 1
    private var passes = RetryPasses()
    private let memory: QueueMemory
    private let accountPlayback: AccountPlaybackStorage
    private let listening: ListeningProgress
    private var heardId: String?
    private var checkpoint = ProgressCheckpoint()
    private var fallbackEnabled = true
    private var fallbackRefresh: Task<Void, Never>?
    private var resumePosition = PlaybackResumePosition()
    private var resumeAt: Double? {
        get { queue.current.flatMap { resumePosition.position(for: $0.id) } }
        set { resumePosition.set(newValue, for: queue.current?.id) }
    }
    private var chapters: [String: AudiobookAnchor] = [:]
    private var remembered: Double = 0
    private var playingAudio: AudioRequest?
    private var preflight: Task<Void, Never>?
    private var streamOffset: Double = 0
    private var streamQuality = StreamingQuality.original
    private var staysPaused = false

    private let playback: Playback
    private let likes: Likes
    private let api: HitoAPI
    private let artworkCache: ArtworkCache
    private let engine = AVQueuePlayer()
    private let log = Logger(subsystem: "app.hito", category: "player")
    var sessionFailure: ((HitoAPI.Problem) -> Void)?
    @ObservationIgnored var copyOnPhone: ((String) -> URL?)?
    @ObservationIgnored var playedFromSearch: ((Track) -> Void)?
    @ObservationIgnored var copyGain: ((String) -> Double?)?
    private var gainDb: Double? { didSet { levelVolume() } }
    private var fade: Float = 1 { didSet { levelVolume() } }
    private(set) var playingCopy = false
    private var brokenCopy: String?
    private var interruption = PlaybackInterruption()
    private var interruptionNeedsReopen = false
    private var interruptedTrackID: String?
    private var loading: Task<Void, Never>?
    private var tried: Set<String> = []
    private var leaseId: String? {
        didSet { accountPlayback.lease = leaseId }
    }
    private var listed: Double = 0
    private var ticker: Any?
    private var observers: [NSObjectProtocol] = []
    private var itemStatus: NSKeyValueObservation?
    private var artworkTask: Task<Void, Never>?
    private var stopped = false
    private var remoteTargets: [(MPRemoteCommand, Any)] = []
    @ObservationIgnored private lazy var nextTrack = NextTrackSearch(
        locate: { [playback] track in try await playback.locate(track) },
        open: { [weak self, playback] track, failed in
            let fallback = await self?.settledFallback() ?? true
            return try await playback.acquire(track, avoiding: failed, allowingSourceFallback: fallback)
        },
        release: { [playback] audio in await playback.release(audio.leaseId) },
        report: { [weak self] event in self?.nextTrackReported(event) }
    )
    private var queueRevision: UInt64 = 0
    private var prequeueContext: PrequeueContext?
    private var prequeueTask: Task<Void, Never>?
    private var prequeued: PrequeuedItem? {
        didSet { engine.actionAtItemEnd = prequeued == nil ? .pause : .advance }
    }
    private var advancing: NSKeyValueObservation?
    private var prequeuedStatus: NSKeyValueObservation?
    private var handoffStarting: ObjectIdentifier?
    private var failureWalk = PlayQueue.FailureWalk()
    private var lastProgress: Double?
    private static let openLead: Double = 30
    private static let engineAdvance: Duration = .milliseconds(250)
    private(set) var stalls = StallWatch()
    private var deadline: Task<Void, Never>?
    private var engineStatus: NSKeyValueObservation?
    private let network = NWPathMonitor()
    private let upcoming: UpcomingTracks
    @ObservationIgnored private var pace = AnnouncementPace()
    @ObservationIgnored private var similar: SimilarSongs?
    @ObservationIgnored private var findingSimilar: Task<Void, Never>?
    @ObservationIgnored private var announcing: Task<Void, Never>?

    private(set) var sleep: SleepTimer?
    @ObservationIgnored private var sleeping: Task<Void, Never>?

    var buffering: Bool { stalls.buffering }

    let account: String
    let device: String

    init(api: HitoAPI, account: String, artworkCache: ArtworkCache) {
        self.api = api
        self.account = account
        self.artworkCache = artworkCache
        memory = QueueMemory(account: account)
        let accountPlayback = AccountPlaybackStorage(account: account)
        self.accountPlayback = accountPlayback
        device = accountPlayback.device
        let rotation = accountPlayback.rotateLeaseClient()
        let client = rotation.client
        playback = Playback(api: api, client: client)
        if let previousClient = rotation.previousClient {
            log.info("player.previous_run_cleanup_requested")
            Task { [playback] in await playback.releaseLeft(by: previousClient) }
        }
        if let previousLease = rotation.previousLease {
            log.info("player.leftover_lease_cleanup_requested")
            Task { [playback] in await playback.release(previousLease) }
        }
        upcoming = UpcomingTracks(api: api, client: UpcomingTracks.clientTag(account: account))
        likes = Likes(api: api, device: device)
        listening = ListeningProgress(api: api, device: device)
        engine.automaticallyWaitsToMinimizeStalling = true
        engine.actionAtItemEnd = .pause
        ticker = engine.addPeriodicTimeObserver(forInterval: CMTime(seconds: 0.5, preferredTimescale: 600), queue: .main) { [weak self] time in
            MainActor.assumeIsolated { self?.tick(time.seconds) }
        }
        observers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
            let item = (note.object as AnyObject?).map(ObjectIdentifier.init)
            MainActor.assumeIsolated { self?.playedToEnd(item) }
        })
        observers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
            let item = (note.object as AnyObject?).map(ObjectIdentifier.init)
            MainActor.assumeIsolated { self?.stopped(item) }
        })
        observers.append(NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            let shouldResume = (note.userInfo?[AVAudioSessionInterruptionOptionKey] as? UInt).map { AVAudioSession.InterruptionOptions(rawValue: $0).contains(.shouldResume) } ?? false
            let event: PlaybackInterruption.Event?
            if let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
               let type = AVAudioSession.InterruptionType(rawValue: raw) {
                switch type {
                case .began: event = .began
                case .ended: event = .ended
                @unknown default: event = nil
                }
            } else {
                event = nil
            }
            MainActor.assumeIsolated { self?.interrupted(event: event, resume: shouldResume) }
        })
        observers.append(NotificationCenter.default.addObserver(forName: UIApplication.willResignActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.remember() }
        })
        watchPlayback()
        connectRemote()
        refreshFallback()
    }

    private func announce() {
        guard !stopped else { return }
        pace.want(Announcement(queue: queue, playing: state != .idle), at: .now)
        scheduleAnnouncement()
    }

    private func scheduleAnnouncement() {
        guard !stopped else { return }
        announcing?.cancel()
        announcing = nil
        guard let due = pace.due else { return }
        announcing = Task { [weak self] in
            try? await Task.sleep(until: due, clock: .continuous)
            guard !Task.isCancelled else { return }
            self?.sendAnnouncement()
        }
    }

    private func sendAnnouncement() {
        guard let announcement = pace.take(at: .now) else { return scheduleAnnouncement() }
        deliver(announcement)
    }

    private func flushAnnouncement() {
        announcing?.cancel()
        announcing = nil
        guard let announcement = pace.flush(.stopped, at: .now) else { return }
        deliver(announcement)
    }

    private func deliver(_ announcement: Announcement) {
        let started = ContinuousClock.now
        Task { [self, upcoming, log] in
            let outcome = await upcoming.announce(announcement)
            let elapsed = Int((ContinuousClock.now - started) / .milliseconds(1))
            log.info("player.upcoming_announced outcome=\(String(describing: outcome), privacy: .public) playing=\(announcement.current != nil, privacy: .public) upcoming=\(announcement.upcoming.count, privacy: .public) ms=\(elapsed, privacy: .public)")
            guard let stop = pace.finished(outcome, at: .now) else {
                scheduleAnnouncement()
                return
            }
            deliver(stop)
        }
    }

    private func refreshFallback() {
        fallbackRefresh?.cancel()
        fallbackRefresh = Task { [weak self, api] in
            guard let order = try? await SourceOrder(api: api).load(), !Task.isCancelled else { return }
            self?.fallbackEnabled = order.fallback
        }
    }

    private func settledFallback() async -> Bool {
        await fallbackRefresh?.value
        return fallbackEnabled
    }

    func restore() async {
        guard !stopped, queue.current == nil, let stored = memory.load() else { return }
        guard let found = try? await Library(api: api).lookup(Array(Set(stored.ids))),
              let restored = stored.restore(found), !stopped, queue.current == nil else { return }
        invalidatePrequeue()
        queue.start(restored.tracks, at: restored.index, from: restored.context, heard: restored.heard)
        position = restored.position
        duration = Double(restored.tracks[restored.index].durationMs) / 1000
        resumeAt = restored.position > 0 ? restored.position : nil
        showCoverTone(of: restored.tracks[restored.index])
        log.info("player.queue_restored")
    }

    private func settle() {
        guard let id = heardId, let at = checkpoint.settle(position) else { return }
        report(id, at)
    }

    private func report(_ id: String, _ position: Double) {
        let chapter = chapters[id]
        Task { [listening, log, speed] in
            do {
                try await listening.save(id, position: position, speed: speed, chapter: chapter)
            } catch {
                log.info("player.progress_failed")
            }
        }
    }

    private func remember() {
        guard let current = queue.current else { return memory.forget() }
        var ids = queue.list.prefix(queue.position + 1).map(\.id)
        if ids.last != current.id { ids.append(current.id) }
        let index = ids.count - 1
        ids += queue.queued.map(\.id) + queue.upNext.map(\.id)
        memory.save(ids: ids, index: index, position: position, context: queue.context ?? "", heard: queue.heard)
        remembered = position
    }

    var current: Track? { queue.current }

    func playAudiobook(_ tracks: [Track], anchors: [AudiobookAnchor], at index: Int, from context: String, startingAt seconds: Double = 0) {
        play(tracks, at: index, from: context, startingAt: seconds)
        chapters = Dictionary(anchors.map { ($0.recordingId, $0) }, uniquingKeysWith: { first, _ in first })
    }

    func playFromSearch(_ track: Track, among tracks: [Track]) {
        playedFromSearch?(track)
        guard SimilarSongs.enabled(account: account) else {
            return play(tracks, at: tracks.firstIndex { $0.id == track.id } ?? 0, from: "Search")
        }
        play([track], at: 0, from: "Search")
        similar = SimilarSongs(api: api, seed: track.id)
        continueWithSimilar()
    }

    private func stopSimilar() {
        findingSimilar?.cancel()
        findingSimilar = nil
        similar = nil
    }

    private func continueWithSimilar() {
        guard !stopped, findingSimilar == nil, let similar,
              queue.repeatMode == .off || queue.list.count <= 1,
              queue.queued.count + queue.upNext.count < SimilarSongs.lookahead,
              SimilarSongs.enabled(account: account) else { return }
        findingSimilar = Task { [weak self] in
            for wait in [2.0, 6.0, nil] {
                do {
                    let tracks = try await similar.next()
                    guard let self, !Task.isCancelled else { return }
                    self.findingSimilar = nil
                    if tracks.isEmpty {
                        self.similar = nil
                    } else {
                        self.extend(with: tracks)
                    }
                    return
                } catch {
                    guard let self, !Task.isCancelled else { return }
                    if let problem = error as? HitoAPI.Problem, self.handleSessionFailure(problem) {
                        self.stopSimilar()
                        return
                    }
                }
                guard let wait else { break }
                try? await Task.sleep(for: .seconds(wait))
                guard !Task.isCancelled else { return }
            }
            guard let self else { return }
            self.log.info("player.similar_failed")
            self.stopSimilar()
            self.notice = "Similar songs couldn't be loaded. This queue ends after the songs in it."
        }
    }

    private func extend(with tracks: [Track]) {
        if queue.upNext.isEmpty { invalidatePrequeue() }
        queue.append(tracks)
        remember()
        publish()
        log.info("player.similar_added count=\(tracks.count, privacy: .public)")
    }

    func play(_ tracks: [Track], at index: Int, from context: String, playlist: Playlist? = nil, startingAt seconds: Double = 0) {
        stopSimilar()
        if interruption.isInterrupted {
            interruption.requestPause()
        } else {
            requestPlayback()
        }
        invalidatePrequeue()
        chapters = [:]
        queue.start(tracks, at: index, from: context, playlist: playlist)
        resumeAt = seconds > 0 ? seconds : nil
        load(queue.current)
    }

    func toggle() {
        guard !stopped else { return }
        switch state {
        case .playing:
            pause()
        case .paused where engine.currentItem == nil:
            requestPlayback()
            load(queue.current)
        case .paused:
            requestPlayback()
            checkpoint.resume()
            resumeCurrentItem()
        case .idle where queue.current != nil:
            requestPlayback()
            load(queue.current)
        case .loading:
            pause()
        default:
            break
        }
        publish()
    }

    func pause() {
        guard !stopped else { return }
        cancelPlaybackIntent()
        handoffStarting = nil
        loading?.cancel()
        loading = nil
        preflight?.cancel()
        preflight = nil
        deadline?.cancel()
        deadline = nil
        engine.pause()
        stalls.observe(.stopped, at: .now)
        if engine.currentItem == nil || state == .loading {
            replaceItems(with: nil)
            releaseLease()
        }
        state = .paused
        settle()
        publish()
    }

    private func requestPlayback() {
        interruption.requestPlay()
        interruptionNeedsReopen = false
        interruptedTrackID = nil
    }

    private func cancelPlaybackIntent() {
        interruption.requestPause()
        interruptionNeedsReopen = false
        interruptedTrackID = nil
    }

    private func resumeCurrentItem() {
        guard interruption.mayPlay, !interruption.isInterrupted else { return }
        guard activate() else {
            waitForRetry("Audio couldn't resume. Press play to try again.")
            return
        }
        guard let identity = currentIdentity else {
            load(queue.current)
            return
        }
        handoffStarting = identity
        resumeAt = nil
        let seconds = engine.currentTime().seconds + streamOffset
        if seconds.isFinite, seconds >= 0 { position = seconds }
        engine.play()
        state = .playing
        publish()
    }

    func next() {
        guard !stopped else { return }
        failureWalk.reset()
        resumeAt = nil
        if let following = queue.following,
           handoff(to: following, completedItem: currentIdentity, reason: .chosen) { return }
        let kept = prequeued?.item.status == .failed ? nil : queue.following?.id
        invalidatePrequeue(keeping: kept)
        guard let track = moveOn(.chosen).next else { return }
        load(track)
    }

    func previous() {
        guard !stopped else { return }
        failureWalk.reset()
        invalidatePrequeue()
        resumeAt = nil
        if queue.preceding(at: position) == nil || queue.back() == nil {
            seek(to: 0)
            return
        }
        load(queue.current)
    }

    func seek(to seconds: Double, reopeningFinishedTrack: Bool = true) {
        guard !stopped else { return }
        if reopeningFinishedTrack { checkpoint.resume() }
        invalidatePrequeue(keeping: queue.following?.id)
        position = seconds
        if interruption.isInterrupted {
            resumeAt = seconds
            interruptionNeedsReopen = true
            engine.pause()
            replaceItems(with: nil)
            releaseLease()
            state = .paused
            remember()
            publish()
            return
        }
        remember()
        if queue.current != nil, engine.currentItem == nil, state == .idle || state == .paused {
            resumeAt = seconds
            publish()
            return
        }
        if streamQuality != .original, let playingAudio, playingAudio.leaseId == leaseId {
            resumeAt = seconds
            staysPaused = state == .paused
            engine.pause()
            stream(playingAudio, from: seconds)
            return
        }
        engine.seek(to: CMTime(seconds: seconds, preferredTimescale: 600))
        publish()
    }

    func jump(to track: Track) {
        failureWalk.reset()
        invalidatePrequeue()
        resumeAt = nil
        guard let chosen = queue.jump(to: track.id) else { return }
        if interruption.isInterrupted {
            interruption.requestPause()
        } else {
            requestPlayback()
        }
        load(chosen)
    }

    func playNext(_ track: Track) {
        invalidatePrequeue()
        queue.playNext(track)
        failureWalk.reset()
    }

    func clearUpcoming() {
        stopSimilar()
        invalidatePrequeue()
        queue.clearUpcoming()
        failureWalk.reset()
        removed = nil
    }

    func remove(upcoming track: Track) {
        invalidatePrequeue()
        guard let undo = queue.remove(upcoming: track.id) else { return }
        failureWalk.reset()
        removed = (track, undo)
    }

    func undoRemove() {
        guard let removed else { return }
        invalidatePrequeue()
        queue.restore(removed.undo)
        failureWalk.reset()
        self.removed = nil
    }

    func move(upcoming id: String, by offset: Int) {
        invalidatePrequeue()
        queue.move(upcoming: id, by: offset)
        failureWalk.reset()
    }

    var shuffled: Bool { queue.shuffled }
    var repeatMode: PlayQueue.RepeatMode { queue.repeatMode }

    func toggleShuffle() {
        invalidatePrequeue()
        var generator = SystemRandomNumberGenerator()
        queue.setShuffle(!queue.shuffled, using: &generator)
        failureWalk.reset()
    }

    func setSpeed(_ chosen: Double) {
        speed = chosen
        engine.defaultRate = Float(chosen)
        if state == .playing { engine.rate = Float(chosen) }
        log.info("player.speed_changed")
        publish()
    }

    func cycleRepeat() {
        invalidatePrequeue()
        queue.repeatMode = switch queue.repeatMode {
        case .off: .list
        case .list: .track
        case .track: .off
        }
        failureWalk.reset()
    }

    func isLiked(_ track: Track) -> Bool {
        liked.contains(track.id) || (track.liked && !unliked.contains(track.id))
    }

    func setSleep(_ choice: SleepTimer.Choice?) {
        sleeping?.cancel()
        sleeping = nil
        fade = 1
        sleep = choice.map { SleepTimer($0, at: .now) }
        if choice == .endOfTrack { invalidatePrequeue() }
        log.info("player.sleep_changed on=\(choice != nil, privacy: .public)")
        guard sleep?.step(at: .now) != nil else { return }
        sleeping = Task { [weak self] in
            while !Task.isCancelled, let wait = self?.stepToSleep() {
                try? await Task.sleep(for: wait, clock: .continuous)
            }
        }
    }

    private func stepToSleep() -> Duration? {
        switch sleep?.step(at: .now) {
        case .wait(let left):
            return left
        case .fade(let level):
            fade = Float(level)
            return .milliseconds(500)
        case .stop:
            if state == .playing || state == .loading { pause() }
            setSleep(nil)
            return nil
        case nil:
            return nil
        }
    }

    private func restAfterTrack() {
        setSleep(nil)
        invalidatePrequeue()
        cancelPlaybackIntent()
        if let next = queue.advance() {
            load(next)
        } else {
            engine.pause()
            state = .paused
            seek(to: 0, reopeningFinishedTrack: false)
        }
    }

    func toggleLike(_ track: Track) {
        let next = !isLiked(track)
        set(track.id, liked: next)
        Task { [likes, log] in
            do {
                try await likes.setLiked(track.id, next)
            } catch {
                log.info("player.like_failed")
                set(track.id, liked: !next)
                notice = next ? "Couldn't like \(track.title). Try again." : "Couldn't remove \(track.title) from Liked tracks. Try again."
            }
        }
    }

    private func set(_ id: String, liked value: Bool) {
        if value {
            liked.insert(id)
            unliked.remove(id)
        } else {
            liked.remove(id)
            unliked.insert(id)
        }
    }

    func sources() async throws -> [PlaybackSource] {
        guard let track = queue.current else { return [] }
        return try await playback.sources(track.id)
    }

    func play(source id: String) {
        guard !stopped else { return }
        guard !interruption.isInterrupted else { return }
        guard let track = queue.current else { return }
        requestPlayback()
        failureWalk.reset()
        invalidatePrequeue()
        preflight?.cancel()
        preflight = nil
        loading?.cancel()
        notice = nil
        let wasPlaying = state == .playing
        state = .loading
        let resume = position
        loading = Task { [weak self, playback, wasPlaying] in
            do {
                let audio = try await playback.prepare(track.id, source: id)
                guard let self, !Task.isCancelled else {
                    await playback.release(audio.leaseId)
                    return
                }
                self.tried = []
                self.attach(audio, picked: true)
                self.seek(to: resume)
            } catch is CancellationError {
            } catch {
                guard let self, !Task.isCancelled else { return }
                if let problem = error as? HitoAPI.Problem, self.handleSessionFailure(problem) { return }
                if wasPlaying, self.engine.currentItem != nil {
                    self.notice = "That source couldn't be selected. Still playing from \(self.sourceLabel ?? "the last source")."
                    self.state = .playing
                    self.publish()
                } else {
                    self.waitForRetry(self.notice(for: error))
                }
            }
        }
    }

    func useAutomaticSource() {
        guard !stopped else { return }
        guard !interruption.isInterrupted else { return }
        guard let track = queue.current, pickedSource else { return }
        requestPlayback()
        failureWalk.reset()
        invalidatePrequeue()
        preflight?.cancel()
        preflight = nil
        loading?.cancel()
        notice = nil
        let wasPlaying = state == .playing
        state = .loading
        let resume = position
        loading = Task { [weak self, playback, wasPlaying] in
            do {
                await self?.fallbackRefresh?.value
                guard let self, !Task.isCancelled else { return }
                let audio = try await playback.acquire(track.id, skipping: [], allowingSourceFallback: self.fallbackEnabled)
                guard !Task.isCancelled else {
                    await playback.release(audio.leaseId)
                    return
                }
                self.tried = []
                self.attach(audio)
                self.seek(to: resume)
            } catch is CancellationError {
            } catch {
                guard let self, !Task.isCancelled else { return }
                if let problem = error as? HitoAPI.Problem, self.handleSessionFailure(problem) { return }
                if wasPlaying, self.engine.currentItem != nil {
                    self.notice = "The automatic source couldn't be selected. Still playing from \(self.sourceLabel ?? "the last source")."
                    self.state = .playing
                    self.publish()
                } else {
                    self.waitForRetry(self.notice(for: error))
                }
            }
        }
    }

    func stop() {
        guard !stopped else { return }
        stopped = true
        setSleep(nil)
        stopPlayback()
        for (command, target) in remoteTargets { command.removeTarget(target) }
        remoteTargets = []
        engineStatus = nil
        advancing = nil
        itemStatus = nil
        for observer in observers { NotificationCenter.default.removeObserver(observer) }
        observers = []
        if let ticker { engine.removeTimeObserver(ticker); self.ticker = nil }
        network.cancel()
    }

    private func stopPlayback() {
        stopSimilar()
        if sleep?.choice == .endOfTrack { setSleep(nil) }
        interruption.invalidate()
        interruptionNeedsReopen = false
        interruptedTrackID = nil
        handoffStarting = nil
        settle()
        loading?.cancel()
        loading = nil
        preflight?.cancel()
        preflight = nil
        artworkTask?.cancel()
        artworkTask = nil
        deadline?.cancel()
        deadline = nil
        announcing?.cancel()
        announcing = nil
        pace.want(Announcement(queue: queue, playing: false), at: .now)
        invalidatePrequeue()
        engine.pause()
        replaceItems(with: nil)
        releaseLease()
        state = .idle
        flushAnnouncement()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    func clearAccountData() {
        stop()
        accountPlayback.clearAfterStopping()
        memory.forget()
        StreamingQuality.clearPreferred(account: account)
        LyricChoices.clearAccountPreferences(account: account)
        SimilarSongs.clearPreference(account: account)
        VolumeLevelling.clearPreference(account: account)
        PinnedPlaylists.clear(account: account)
        RecentSearches.clear(account: account)
        UpcomingTracks.clearClientTag(account: account)
    }

    private func load(_ track: Track?) {
        guard !stopped else { return }
        failureWalk.reset()
        lastProgress = nil
        invalidatePrequeue(keeping: track?.id)
        settle()
        checkpoint.waitingForNewItem()
        defer { remember() }
        loading?.cancel()
        tried = []
        brokenCopy = nil
        passes = RetryPasses()
        retrying = nil
        notice = nil
        guard let track else { return stopPlayback() }
        guard !interruption.isInterrupted, interruption.mayPlay else {
            position = resumeAt ?? 0
            duration = Double(track.durationMs) / 1000
            listed = duration
            sourceLabel = nil
            sourceId = nil
            pickedSource = false
            loadArtwork(for: track)
            engine.pause()
            replaceItems(with: nil)
            releaseLease()
            interruptionNeedsReopen = interruption.isInterrupted
            state = .paused
            publish()
            return
        }
        refreshFallback()
        start(track)
    }

    private func releaseLease() {
        preflight?.cancel()
        preflight = nil
        playingAudio = nil
        playingCopy = false
        streamOffset = 0
        streamQuality = .original
        staysPaused = false
        guard let leaseId else { return }
        self.leaseId = nil
        Task { [playback] in await playback.release(leaseId) }
    }

    private func start(_ track: Track) {
        guard !stopped else { return }
        guard !interruption.isInterrupted, interruption.mayPlay else {
            if interruption.isInterrupted {
                interruptionNeedsReopen = true
                position = resumeAt ?? position
                resumeAt = position
                engine.pause()
                replaceItems(with: nil)
                releaseLease()
                state = .paused
                publish()
            }
            return
        }
        handoffStarting = nil
        if tried.isEmpty, brokenCopy != track.id, let file = copyOnPhone?(track.id) { return startCopy(track, file) }
        let taken = tried.isEmpty ? nextTrack.take(track.id) : nil
        nextTrack.close()
        var running: NextTrackSearch.Attempt?
        switch taken {
        case let .opened(audio):
            log.info("player.prewarm_used")
            return startWarm(track, audio: audio)
        case let .searching(attempt):
            log.info("player.prewarm_joined")
            running = attempt
        case nil: break
        }
        replaceItems(with: nil)
        releaseLease()
        state = .loading
        position = resumeAt ?? 0
        duration = Double(track.durationMs) / 1000
        listed = duration
        sourceLabel = nil
        sourceId = nil
        engine.pause()
        publish()
        loadArtwork(for: track)
        loading = Task { [weak self, playback, tried, running] in
            do {
                let found = try await running?.found()
                await self?.fallbackRefresh?.value
                guard let self, !Task.isCancelled else {
                    if let found { await playback.release(found.leaseId) }
                    return
                }
                let audio: AudioRequest
                if let found {
                    audio = found
                } else {
                    audio = try await playback.acquire(track.id, skipping: tried, allowingSourceFallback: self.fallbackEnabled)
                }
                guard !Task.isCancelled else {
                    await playback.release(audio.leaseId)
                    return
                }
                self.attach(audio)
            } catch is CancellationError {
            } catch let Playback.Problem.notFound(reason, retryable) {
                guard let self, !Task.isCancelled else { return }
                self.log.info("player.not_found")
                if !retryable || !self.retry(track) { self.skip(track, because: "\(reason).") }
            } catch Playback.Problem.noReadySource {
                guard let self, !Task.isCancelled else { return }
                self.log.info("player.no_source")
                let failed = !self.tried.isEmpty
                if !failed || !self.fallbackEnabled || !self.retry(track) {
                    self.skip(track, because: failed ? "\(track.title) didn't play from any source." : "\(track.title) has no source that plays right now.")
                }
            } catch {
                guard let self, !Task.isCancelled else { return }
                if let problem = error as? HitoAPI.Problem, self.handleSessionFailure(problem) { return }
                self.log.info("player.control_failure")
                self.waitForRetry(self.notice(for: error))
            }
        }
    }

    private func startCopy(_ track: Track, _ file: URL) {
        nextTrack.close()
        releaseLease()
        position = resumeAt ?? 0
        duration = Double(track.durationMs) / 1000
        listed = duration
        sourceId = nil
        sourceLabel = "this iPhone"
        gainDb = copyGain?(track.id)
        pickedSource = false
        retrying = nil
        stalls = StallWatch()
        engine.pause()
        state = .loading
        playingCopy = true
        loadArtwork(for: track)
        log.info("player.phone_copy_used")
        show(AVPlayerItem(url: file), recording: track.id, seeks: true)
    }

    private func withoutCopy(_ upcoming: [Track]) -> [String] {
        upcoming.map(\.id).prefix { copyOnPhone?($0) == nil }.map { $0 }
    }

    private func startWarm(_ track: Track, audio: AudioRequest) {
        position = resumeAt ?? 0
        duration = Double(track.durationMs) / 1000
        listed = duration
        loadArtwork(for: track)
        engine.pause()
        replaceItems(with: nil)
        state = .loading
        attach(audio)
    }

    private func prepareNext(remaining: Double?) {
        let quality = StreamingQuality.preferred(account: account)
        let qualityChanged = prequeueContext.map { $0.quality != quality } == true ||
            prequeued.map { $0.context.quality != quality } == true
        if qualityChanged {
            invalidatePrequeue()
        }
        guard state == .playing, sleep?.choice != .endOfTrack, prequeueContext == nil, prequeued == nil else { return }
        let opening = remaining.map { $0 <= Self.openLead } ?? false
        let upcoming = withoutCopy(queue.upcoming)
        guard !upcoming.isEmpty || queue.upcoming.isEmpty else { return nextTrack.keep(nil) }
        nextTrack.prepare(upcoming, current: queue.current?.id, opening: opening)
        guard opening, let following = queue.following, let audio = nextTrack.opened(for: following.id) else { return }
        stage(following, audio: audio)
    }

    private func nextTrackReported(_ event: NextTrackSearch.Event) {
        switch event {
        case .located: log.info("player.next_located")
        case .opened: log.info("player.prewarmed")
        case .retrying: log.info("player.prewarm_retry")
        case .missed: log.info("player.prewarm_missed")
        case let .refused(problem): _ = handleSessionFailure(problem)
        }
    }

    private func stage(_ track: Track, audio: AudioRequest) {
        guard audio.recordingId == track.id else {
            Task { [playback] in await playback.release(audio.leaseId) }
            return
        }
        guard prequeued == nil, prequeueContext == nil,
              queue.current != nil, let currentID = queue.current?.id,
              queue.following?.id == track.id, let currentItem = engine.currentItem else {
            nextTrack.hold(track.id, audio)
            return
        }
        let context = PrequeueContext(
            id: UUID(),
            revision: queueRevision,
            currentID: currentID,
            currentItemID: ObjectIdentifier(currentItem),
            target: track,
            audio: audio,
            quality: StreamingQuality.preferred(account: account)
        )
        prequeueContext = context
        prequeueTask = Task { [weak self, playback] in
            let choice: StreamChoice
            do {
                choice = try await playback.stream(audio, quality: context.quality, from: 0)
            } catch let problem as HitoAPI.Problem {
                guard let self, !Task.isCancelled, !self.stopped, self.prequeueContext?.id == context.id else { return }
                if self.handleSessionFailure(problem) { return }
                self.log.info("player.next_item_quality_inconclusive")
                self.invalidatePrequeue(forgetting: false)
                self.nextTrack.missed(context.target.id, problem)
                return
            } catch is CancellationError {
                return
            } catch {
                guard let self, !Task.isCancelled, !self.stopped, self.prequeueContext?.id == context.id else { return }
                self.invalidatePrequeue(forgetting: false)
                self.nextTrack.missed(context.target.id, error)
                return
            }
            guard let self, !Task.isCancelled else { return }
            guard self.prequeueContext?.id == context.id else { return }
            guard self.isCurrent(context) else {
                self.invalidatePrequeue()
                return
            }
            guard let cookie = audio.sessionCookie(for: choice.url, api: self.api) else {
                self.log.error("player.next_item_auth_scope_rejected")
                self.invalidatePrequeue(forgetting: false)
                self.nextTrack.missed(context.target.id, HitoAPI.Problem.refused(403))
                return
            }
            let asset = AVURLAsset(url: choice.url, options: [AVURLAssetHTTPCookiesKey: [cookie]])
            let item = AVPlayerItem(asset: asset)
            guard let current = self.engine.currentItem, self.engine.canInsert(item, after: current) else {
                self.invalidatePrequeue()
                return
            }
            self.engine.insert(item, after: current)
            self.prequeued = PrequeuedItem(context: context, choice: choice, item: item)
            self.prequeuedStatus = item.observe(\.status, options: [.initial, .new]) { [weak self] item, _ in
                guard item.status == .failed else { return }
                let identity = ObjectIdentifier(item)
                Task { @MainActor in self?.prequeuedFailed(identity) }
            }
            self.prequeueContext = nil
            self.prequeueTask = nil
            self.log.info("player.next_item_staged quality=\(choice.quality.rawValue, privacy: .public)")
        }
    }

    private func prequeuedFailed(_ item: ObjectIdentifier) {
        guard let prequeued, ObjectIdentifier(prequeued.item) == item else { return }
        log.info("player.next_item_failed")
        queueRevision &+= 1
        self.prequeued = nil
        prequeuedStatus = nil
        engine.remove(prequeued.item)
        nextTrack.reject(prequeued.context.target.id, prequeued.context.audio)
    }

    private func isCurrent(_ context: PrequeueContext) -> Bool {
        !stopped && queueRevision == context.revision &&
            prequeueContext?.id == context.id &&
            queue.current?.id == context.currentID &&
            currentIdentity == context.currentItemID &&
            queue.following?.id == context.target.id &&
            StreamingQuality.preferred(account: account) == context.quality
    }

    private func invalidatePrequeue(forgetting: Bool = true, keeping trackID: String? = nil) {
        queueRevision &+= 1
        prequeueTask?.cancel()
        prequeueTask = nil
        let context = prequeueContext ?? prequeued?.context
        prequeueContext = nil
        prequeuedStatus = nil
        if let prequeued {
            self.prequeued = nil
            engine.remove(prequeued.item)
        }
        if let context { nextTrack.hold(context.target.id, context.audio) }
        nextTrack.keep(trackID)
        if forgetting { nextTrack.forget() }
    }

    private func handoff(to track: Track, completedItem: ObjectIdentifier?, reason: HandoffReason) -> Bool {
        guard !interruption.isInterrupted else { return false }
        guard let prequeued,
              prequeued.context.target.id == track.id,
              prequeued.context.currentID == queue.current?.id,
              prequeued.context.currentItemID == completedItem,
              prequeued.context.revision == queueRevision,
              queue.following?.id == track.id,
              StreamingQuality.preferred(account: account) == prequeued.context.quality,
              prequeued.item.status != .failed,
              engine.items().contains(where: { $0 === prequeued.item }) else { return false }
        guard let next = queue.advance(), next.id == track.id else {
            invalidatePrequeue()
            return false
        }
        settle()
        queueRevision &+= 1
        self.prequeued = nil
        prequeuedStatus = nil
        if currentIdentity != ObjectIdentifier(prequeued.item) { engine.advanceToNextItem() }
        guard currentIdentity == ObjectIdentifier(prequeued.item) else {
            engine.remove(prequeued.item)
            Task { [playback] in await playback.release(prequeued.context.audio.leaseId) }
            load(next)
            return true
        }
        adopt(prequeued, track: next, reason: reason)
        return true
    }

    private func adopt(_ staged: PrequeuedItem, track: Track, reason: HandoffReason) {
        let shouldPlay = interruption.shouldPlayHandoff(ended: reason == .ended, wasPlaying: state == .playing)
        artworkTask?.cancel()
        artworkTask = nil
        itemStatus = staged.item.observe(\.status) { [weak self] item, _ in
            guard item.status == .failed else { return }
            let identity = ObjectIdentifier(item)
            Task { @MainActor in self?.stopped(identity) }
        }
        releaseLease()
        let audio = staged.context.audio
        leaseId = audio.leaseId
        playingAudio = audio
        streamOffset = staged.choice.startOffset
        streamQuality = staged.choice.quality
        sourceId = audio.sourceId
        sourceLabel = audio.sourceLabel
        gainDb = audio.gainDb
        pickedSource = false
        heardId = audio.recordingId
        checkpoint = ProgressCheckpoint()
        tried = [audio.sourceId]
        passes = RetryPasses()
        retrying = nil
        resumeAt = nil
        position = staged.choice.startOffset
        duration = Double(track.durationMs) / 1000
        listed = duration
        notice = staged.choice.fallback
        refreshFallback()
        nextTrack.close()
        stalls = StallWatch()
        deadline?.cancel()
        deadline = nil
        loadArtwork(for: track)
        remember()
        if shouldPlay {
            guard activate() else {
                waitForRetry("Audio couldn't start. Press play to try again.")
                return
            }
            handoffStarting = ObjectIdentifier(staged.item)
            engine.play()
            state = .playing
        } else {
            handoffStarting = nil
            engine.pause()
            state = .paused
        }
        publish()
        log.info("player.next_item_started")
    }

    func levelVolume() {
        let level = VolumeLevelling.enabled(account: account) ? VolumeLevelling.volume(gainDb: gainDb) : 1
        engine.volume = level * fade
    }

    private func replaceItems(with item: AVPlayerItem?) {
        engine.removeAllItems()
        if let item { engine.insert(item, after: nil) }
    }

    private func moveOn(_ move: Lookahead.Move) -> (next: Track?, passed: [Track]) {
        let upcoming = queue.upcoming
        let passing = nextTrack.passing(withoutCopy(upcoming), on: move)
        guard passing < upcoming.count || passing == 0 else { return (nil, upcoming) }
        for _ in 0..<passing { queue.advance() }
        return (queue.advance(), Array(upcoming.prefix(passing)))
    }

    private func attach(_ audio: AudioRequest, picked: Bool = false) {
        if audio.leaseId != leaseId { releaseLease() }
        if audio.sourceId != sourceId || audio.recordingId != heardId { stalls = StallWatch() }
        retrying = nil
        leaseId = audio.leaseId
        tried.insert(audio.sourceId)
        sourceLabel = audio.sourceLabel
        gainDb = audio.gainDb
        sourceId = audio.sourceId
        pickedSource = picked
        playingAudio = audio
        stream(audio, from: resumeAt ?? 0)
    }

    private func stream(_ audio: AudioRequest, from seconds: Double) {
        guard !stopped else { return }
        let quality = StreamingQuality.preferred(account: account)
        let original = StreamChoice(url: audio.url, quality: .original, startOffset: 0, fallback: nil)
        preflight?.cancel()
        guard quality != .original else { return present(audio, choice: original) }
        state = .loading
        publish()
        preflight = Task { [weak self, playback] in
            let choice: StreamChoice
            do {
                choice = try await playback.stream(audio, quality: quality, from: seconds)
            } catch is CancellationError {
                return
            } catch let problem as HitoAPI.Problem {
                guard let self, !Task.isCancelled, !self.stopped, self.leaseId == audio.leaseId else { return }
                if self.handleSessionFailure(problem) { return }
                self.waitForRetry(self.notice(for: problem))
                return
            } catch {
                guard let self, !Task.isCancelled, !self.stopped, self.leaseId == audio.leaseId else { return }
                self.waitForRetry(self.notice(for: error))
                return
            }
            guard let self, !Task.isCancelled, self.leaseId == audio.leaseId else { return }
            self.present(audio, choice: choice)
        }
    }

    private func present(_ audio: AudioRequest, choice: StreamChoice) {
        guard !stopped else { return }
        guard !interruption.isInterrupted else {
            releaseLease()
            state = .paused
            return
        }
        guard let cookie = audio.sessionCookie(for: choice.url, api: api) else {
            log.error("player.audio_auth_scope_rejected")
            if let track = queue.current {
                notice = "Hito couldn't safely authorize audio for \(track.title)."
                engine.pause()
                replaceItems(with: nil)
                releaseLease()
                if SourceFallback.allows(tried: tried.count, enabled: fallbackEnabled) {
                    start(track)
                    notice = "Hito couldn't safely authorize audio for \(track.title). Trying the next source."
                } else {
                    skip(track, because: "Hito couldn't safely authorize audio for \(track.title).")
                }
            }
            return
        }
        streamOffset = choice.startOffset
        streamQuality = choice.quality
        if let fallback = choice.fallback {
            notice = fallback
            log.info("player.quality_fallback")
        }
        let asset = AVURLAsset(url: choice.url, options: [AVURLAssetHTTPCookiesKey: [cookie]])
        show(AVPlayerItem(asset: asset), recording: audio.recordingId, seeks: choice.quality == .original)
    }

    private func show(_ item: AVPlayerItem, recording: String, seeks: Bool) {
        let identity = ObjectIdentifier(item)
        itemStatus = item.observe(\.status) { [weak self] item, _ in
            guard item.status == .failed else { return }
            Task { @MainActor in self?.stopped(identity) }
        }
        guard activate() else {
            waitForRetry("Audio couldn't start. Press play to try again.")
            return
        }
        replaceItems(with: item)
        heardId = recording
        checkpoint.presentedNewItem()
        if let resumeAt {
            self.resumeAt = nil
            position = resumeAt
            if seeks {
                engine.seek(to: CMTime(seconds: resumeAt, preferredTimescale: 600))
            }
        }
        if staysPaused || !interruption.mayPlay {
            staysPaused = false
            engine.pause()
            state = .paused
        } else {
            handoffStarting = identity
            engine.play()
            state = .playing
            log.info("player.started")
        }
        publish()
    }

    private var currentIdentity: ObjectIdentifier? { engine.currentItem.map(ObjectIdentifier.init) }

    private func failed(_ item: ObjectIdentifier?) {
        guard let item, item == currentIdentity, let track = queue.current else { return }
        invalidatePrequeue()
        replaceItems(with: nil)
        if streamQuality != .original, let playingAudio, playingAudio.leaseId == leaseId {
            log.info("player.converted_failed")
            resumeAt = position
            present(playingAudio, choice: StreamChoice(url: playingAudio.url, quality: .original, startOffset: 0, fallback: StreamChoice.originalOnly))
            return
        }
        if playingCopy {
            log.info("player.phone_copy_failed")
            brokenCopy = track.id
            resumeAt = position
            releaseLease()
            notice = "The copy of \(track.title) on this iPhone didn't play. Trying your server."
            start(track)
            return
        }
        log.info("player.source_failed")
        let failedLabel = sourceLabel ?? "That source"
        guard SourceFallback.allows(tried: tried.count, enabled: fallbackEnabled) else {
            log.info("player.fallback_declined")
            return skip(track, because: fallbackEnabled ? "\(track.title) didn't play from any of its sources." : "\(failedLabel) didn't play \(track.title). Trying the next source is off in Settings.")
        }
        notice = "\(failedLabel) didn't play \(track.title). Trying the next source."
        start(track)
    }

    private func retry(_ track: Track) -> Bool {
        guard let pass = passes.next() else { return false }
        retrying = pass
        tried = []
        state = .loading
        log.info("player.retry")
        loading = Task { [weak self] in
            try? await Task.sleep(for: .seconds(pass.wait))
            guard let self, !Task.isCancelled else { return }
            self.start(track)
        }
        return true
    }

    private func watchPlayback() {
        engineStatus = engine.observe(\.timeControlStatus) { [weak self] _, _ in
            Task { @MainActor in self?.checkPlayback("engine") }
        }
        advancing = engine.observe(\.currentItem) { [weak self] _, _ in
            Task { @MainActor in _ = self?.followEngine() }
        }
        observers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.playbackStalledNotification, object: nil, queue: .main) { [weak self] note in
            let item = (note.object as AnyObject?).map(ObjectIdentifier.init)
            MainActor.assumeIsolated {
                guard let self, item == self.currentIdentity else { return }
                self.log.info("player.stalled")
                self.checkPlayback("stalled")
            }
        })
        observers.append(NotificationCenter.default.addObserver(forName: AVPlayerItem.newErrorLogEntryNotification, object: nil, queue: .main) { [weak self] note in
            let item = (note.object as AnyObject?).map(ObjectIdentifier.init)
            let entry = (note.object as? AVPlayerItem)?.errorLog()?.events.last
            let status = entry?.errorStatusCode ?? 0
            let domain = entry?.errorDomain ?? "unknown"
            MainActor.assumeIsolated {
                guard let self, item == self.currentIdentity else { return }
                self.log.info("player.stream_error domain=\(domain, privacy: .public) status=\(status, privacy: .public)")
                self.checkPlayback("stream_error")
            }
        })
        observers.append(NotificationCenter.default.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            let reason = note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt ?? 0
            MainActor.assumeIsolated {
                if reason == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue,
                   self?.interruption.hasPlaybackIntent == true {
                    self?.pause()
                    return
                }
                self?.log.info("player.route_changed reason=\(reason, privacy: .public)")
                self?.checkPlayback("route")
            }
        })
        observers.append(NotificationCenter.default.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.checkPlayback("foreground") }
        })
        network.pathUpdateHandler = { [weak self] path in
            let satisfied = path.status == .satisfied
            Task { @MainActor in
                self?.log.info("player.network_changed satisfied=\(satisfied, privacy: .public)")
                self?.checkPlayback("network")
            }
        }
        network.start(queue: .main)
    }

    private func checkPlayback(_ trigger: String) {
        guard !stopped else { return }
        if trigger == "route" { handoffStarting = nil }
        let now = ContinuousClock.now
        let before = stalls.engine
        stalls.observe(truth(), at: now)
        if stalls.engine != before {
            if engine.currentItem?.status == .readyToPlay { tick(engine.currentTime().seconds) }
            log.info("player.engine_changed to=\(String(describing: self.stalls.engine), privacy: .public) trigger=\(trigger, privacy: .public) at_s=\(Int(self.position), privacy: .public)")
            publish()
        }
        if let step = stalls.step(at: now) { return recover(step) }
        scheduleDeadline()
    }

    private func truth() -> StallWatch.Engine {
        let engineStatus = engine.timeControlStatus
        if state == .paused, queue.current != nil, !checkpoint.isFinished,
           interruption.canReconcilePlayingState(engineIsPlaying: engineStatus == .playing) {
            log.info("player.engine_resumed")
            state = .playing
        }
        guard state == .playing else { return .stopped }
        switch engineStatus {
        case .playing:
            handoffStarting = nil
            return .playing
        case .paused:
            let pending = handoffStarting != nil && handoffStarting == currentIdentity
            let observation = StallWatch.pausedItem(readyToPlay: engine.currentItem?.status == .readyToPlay, handoffPending: pending)
            guard observation == .stopped else { return observation }
            log.info("player.paused_by_system")
            state = .paused
            handoffStarting = nil
            settle()
            return .stopped
        default:
            return .waiting
        }
    }

    private func scheduleDeadline() {
        deadline?.cancel()
        guard let due = stalls.due else { return }
        deadline = Task { [weak self] in
            try? await Task.sleep(until: due, clock: .continuous)
            guard !Task.isCancelled else { return }
            self?.checkPlayback("deadline")
        }
    }

    private func stopped(_ item: ObjectIdentifier?) {
        guard !stopped else { return }
        guard let item, item == currentIdentity else { return }
        guard state == .playing, !playingCopy else { return failed(item) }
        log.info("player.item_failed")
        let step = stalls.failed(at: .now)
        publish()
        scheduleDeadline()
        recover(step)
    }

    private func recover(_ step: StallWatch.Step) {
        switch step {
        case .rebuild:
            rebuild()
        case .nextSource:
            log.info("player.stall_next_source")
            resumeAt = position
            if let item = currentIdentity {
                failed(item)
            } else if let track = queue.current {
                start(track)
            }
        case .giveUp:
            log.info("player.stall_gave_up")
            waitForRetry("Hito can't reach your server. Press play to try again.")
        }
    }

    private func rebuild() {
        if playingCopy { return failed(currentIdentity) }
        guard let audio = playingAudio, audio.leaseId == leaseId else { return }
        log.info("player.stall_rebuild at_s=\(Int(self.position), privacy: .public)")
        let at = position
        loading?.cancel()
        loading = Task { [weak self, playback] in
            let renewed: AudioRequest
            do {
                renewed = try await playback.renew(audio)
            } catch is CancellationError {
                return
            } catch Playback.Problem.noReadySource {
                guard let self, !Task.isCancelled, self.leaseId == audio.leaseId else { return }
                self.log.info("player.stall_source_missing")
                return self.recover(.nextSource)
            } catch HitoAPI.Problem.noAnswer {
                guard let self, !Task.isCancelled, self.leaseId == audio.leaseId else { return }
                self.log.info("player.stall_server_unreachable")
                self.stalls.rebuilt(.unreachable, at: .now)
                return self.checkPlayback("rebuild")
            } catch {
                guard let self, !Task.isCancelled, self.leaseId == audio.leaseId else { return }
                self.log.info("player.stall_rebuild_failed")
                if let problem = error as? HitoAPI.Problem, self.handleSessionFailure(problem) { return }
                if let problem = error as? HitoAPI.Problem, problem == .refused(404) || problem == .refused(409) {
                    return self.recover(.nextSource)
                }
                self.waitForRetry(self.notice(for: error))
                return
            }
            guard let self, !Task.isCancelled, self.leaseId == audio.leaseId, self.state == .playing else { return }
            if renewed.leaseId == audio.leaseId {
                self.log.info("player.stall_rebuilt lease=kept")
            } else {
                self.log.info("player.stall_rebuilt lease=renewed")
            }
            self.stalls.rebuilt(.answered, at: .now)
            self.resumeAt = at
            self.attach(renewed)
            self.checkPlayback("rebuilt")
        }
    }

    private func handleSessionFailure(_ problem: HitoAPI.Problem) -> Bool {
        guard problem == .signedOut || problem == .locked else { return false }
        sessionFailure?(problem)
        return true
    }

    private func notice(for error: Error) -> String {
        switch error as? HitoAPI.Problem {
        case .noAnswer: "Hito can't reach your server. Press play to try again."
        case .certificate: "The server connection isn't trusted. Check the server and try again."
        case .refused(403): "The server denied playback. Check your access and try again."
        case .refused(429): "The server is busy. Press play to try again."
        case .refused(404), .refused(409): "The server couldn't confirm playback. Press play to try again."
        case .credentialsRequired: "This source needs updated credentials. Review its connection, then press play to retry."
        case .providerBusy: HitoAPI.Problem.providerBusyMessage
        case .unexpected(200): "The server response couldn't be read. Press play to try again."
        case let .unexpected(status): "The server returned an error (\(status)). Press play to try again."
        case let .refused(status): "The server refused playback (\(status)). Press play to try again."
        default: "The server couldn't confirm playback. Press play to try again."
        }
    }

    private func waitForRetry(_ message: String) {
        guard !stopped else { return }
        interruption.requestPause()
        interruptionNeedsReopen = false
        interruptedTrackID = nil
        handoffStarting = nil
        invalidatePrequeue()
        let at = resumeAt ?? position
        position = at
        resumeAt = at
        retrying = nil
        deadline?.cancel()
        deadline = nil
        engine.pause()
        replaceItems(with: nil)
        releaseLease()
        state = .paused
        notice = message
        remember()
        checkPlayback("retry")
        publish()
    }

    private func skip(_ track: Track, because reason: String) {
        invalidatePrequeue(keeping: queue.following?.id)
        notice = reason
        resumeAt = nil
        passes = RetryPasses()
        retrying = nil
        replaceItems(with: nil)
        if let following = failureWalk.advanceAfterFailure(in: &queue) {
            checkpoint.waitingForNewItem()
            tried = []
            start(following)
        } else {
            interruption.invalidate()
            interruptionNeedsReopen = false
            interruptedTrackID = nil
            releaseLease()
            state = .idle
            publish()
        }
    }

    private func followEngine() -> Bool {
        guard !stopped, let prequeued, currentIdentity == ObjectIdentifier(prequeued.item) else { return false }
        finish(prequeued.context.currentItemID)
        return true
    }

    private func playedToEnd(_ item: ObjectIdentifier?) {
        guard !stopped, let item, !followEngine(), item == currentIdentity else { return }
        guard prequeued?.context.currentItemID == item else { return ended(item) }
        Task { [weak self] in
            try? await Task.sleep(for: Self.engineAdvance)
            self?.ended(item)
        }
    }

    private func ended(_ item: ObjectIdentifier?) {
        guard !stopped, let item, item == currentIdentity else { return }
        finish(item)
    }

    private func finish(_ item: ObjectIdentifier) {
        guard !checkpoint.isFinished else { return }
        failureWalk.reset()
        let end = duration.isFinite && duration > 0 ? duration : listed
        if let id = heardId, let at = checkpoint.finish(at: end) { report(id, at) }
        if sleep?.choice == .endOfTrack { return restAfterTrack() }
        if let following = queue.following,
           handoff(to: following, completedItem: item, reason: .ended) { return }
        let move = moveOn(.ended)
        let kept = prequeued?.item.status == .failed ? nil : move.next?.id
        invalidatePrequeue(forgetting: false, keeping: kept)
        if let following = move.next {
            load(following)
        } else {
            engine.pause()
            state = .paused
            seek(to: 0, reopeningFinishedTrack: false)
        }
        guard !move.passed.isEmpty else { return }
        log.info("player.boundary_passed count=\(move.passed.count, privacy: .public)")
        notice = Lookahead.notice(move.passed.map(\.title))
    }

    private func interrupted(event: PlaybackInterruption.Event?, resume: Bool) {
        guard !stopped, let event else { return }
        switch event {
        case .began:
            let hadIntent = interruption.mayPlay
            guard interruption.handle(.began) == .hold else { return }
            engine.pause()
            stalls.observe(.stopped, at: .now)
            deadline?.cancel()
            deadline = nil
            guard let track = queue.current, !checkpoint.isFinished else {
                cancelPlaybackIntent()
                state = .paused
                publish()
                return
            }
            let item = engine.currentItem
            let needsReopen = state == .loading || item == nil || item?.status != .readyToPlay
            if let item, !(state == .loading && resumeAt != nil) {
                let seconds = item.currentTime().seconds + streamOffset
                if seconds.isFinite, seconds >= 0 { position = seconds }
            }
            handoffStarting = nil
            loading?.cancel()
            loading = nil
            preflight?.cancel()
            preflight = nil
            invalidatePrequeue()
            if needsReopen {
                resumeAt = resumeAt ?? position
                interruptionNeedsReopen = true
                interruptedTrackID = hadIntent ? track.id : nil
                replaceItems(with: nil)
                releaseLease()
            } else {
                resumeAt = nil
                interruptionNeedsReopen = false
                interruptedTrackID = hadIntent ? track.id : nil
            }
            if hadIntent { settle() }
            state = .paused
            remember()
            if !hadIntent { interruption.requestPause() }
            publish()
        case .ended:
            let decision = interruption.handle(.ended, shouldResume: resume)
            guard decision == .resume else {
                interruptionNeedsReopen = false
                interruptedTrackID = nil
                publish()
                return
            }
            guard let track = queue.current,
                  track.id == interruptedTrackID,
                  !checkpoint.isFinished else {
                interruption.invalidate()
                interruptionNeedsReopen = false
                interruptedTrackID = nil
                publish()
                return
            }
            let needsReopen = interruptionNeedsReopen || engine.currentItem == nil || engine.currentItem?.status != .readyToPlay
            interruptionNeedsReopen = false
            interruptedTrackID = nil
            if needsReopen {
                guard activate() else {
                    waitForRetry("Audio couldn't resume. Press play to try again.")
                    return
                }
                load(track)
                return
            }
            resumeCurrentItem()
        }
    }

    private func tick(_ seconds: Double) {
        guard !stopped, seconds.isFinite, state != .loading, !followEngine() else { return }
        let seconds = seconds + streamOffset
        if state == .playing, engine.rate > 0, let lastProgress, seconds > lastProgress {
            failureWalk.reset()
        }
        lastProgress = seconds
        position = seconds
        let reported = engine.currentItem?.duration.seconds
        let stream: Double
        if let reported, reported.isFinite, reported > 0 {
            stream = reported + streamOffset
        } else if streamQuality != .original, listed > 0 {
            stream = listed
        } else {
            prepareNext(remaining: nil)
            return
        }
        duration = PlaybackClock.length(stream: stream, listed: listed)
        prepareNext(remaining: duration - seconds)
        if abs(seconds - remembered) >= 5 { remember() }
        if state == .playing, let id = heardId, let at = checkpoint.observe(seconds) { report(id, at) }
        if state == .playing, PlaybackClock.pastTheEnd(at: seconds, length: duration, stream: stream) {
            log.info("player.ended_at_real_length")
            ended(currentIdentity)
        }
    }

    private func activate() -> Bool {
        let session = AVAudioSession.sharedInstance()
        do {
            try session.setCategory(.playback, mode: .default, policy: .longFormAudio)
            try session.setActive(true)
            return true
        } catch {
            return false
        }
    }

    private var artwork: MPMediaItemArtwork?
    private(set) var coverTone = CoverTone.neutral

    private func loadArtwork(for track: Track) {
        guard !stopped else { return }
        artwork = nil
        artworkTask?.cancel()
        artworkTask = Task { [weak self, api] in
            guard let self else { return }
            let image = await self.artworkCache.image(api.request(track.artworkPath, query: CoverSize.large.query(for: track.artworkPath)), pixels: CoverSize.large.pixels)
            guard !self.stopped, !Task.isCancelled, self.queue.current?.id == track.id else { return }
            guard let image else {
                self.coverTone = .neutral
                return
            }
            self.artwork = Self.lockScreenArtwork(image)
            self.publish()
            await self.takeCoverTone(from: image, of: track)
        }
    }

    private func showCoverTone(of track: Track) {
        artworkTask?.cancel()
        artworkTask = Task { [weak self, api] in
            guard let self, let image = await self.artworkCache.image(api.request(track.artworkPath, query: CoverSize.large.query(for: track.artworkPath)), pixels: CoverSize.large.pixels) else { return }
            await self.takeCoverTone(from: image, of: track)
        }
    }

    private func takeCoverTone(from image: UIImage, of track: Track) async {
        let tone = await CoverTone.read(image)
        guard !stopped, !Task.isCancelled, queue.current?.id == track.id else { return }
        coverTone = tone
    }

    private nonisolated static func lockScreenArtwork(_ image: UIImage) -> MPMediaItemArtwork {
        MPMediaItemArtwork(boundsSize: image.size) { @Sendable _ in image }
    }

    private func publish() {
        guard !stopped else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }
        guard let track = queue.current else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: position,
            MPNowPlayingInfoPropertyPlaybackRate: stalls.rate(at: speed),
            MPNowPlayingInfoPropertyDefaultPlaybackRate: speed,
        ]
        if let album = track.album { info[MPMediaItemPropertyAlbumTitle] = album }
        if let artwork { info[MPMediaItemPropertyArtwork] = artwork }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    private func connectRemote() {
        let center = MPRemoteCommandCenter.shared()
        remoteTargets.append((center.playCommand, center.playCommand.addTarget { [weak self] _ in
            MainActor.assumeIsolated { if let self, !self.stopped, self.state == .paused { self.toggle() } }
            return .success
        }))
        remoteTargets.append((center.pauseCommand, center.pauseCommand.addTarget { [weak self] _ in
            MainActor.assumeIsolated { if let self, !self.stopped { self.pause() } }
            return .success
        }))
        remoteTargets.append((center.togglePlayPauseCommand, center.togglePlayPauseCommand.addTarget { [weak self] _ in
            MainActor.assumeIsolated { if let self, !self.stopped { self.toggle() } }
            return .success
        }))
        remoteTargets.append((center.nextTrackCommand, center.nextTrackCommand.addTarget { [weak self] _ in
            MainActor.assumeIsolated { if let self, !self.stopped { self.next() } }
            return .success
        }))
        remoteTargets.append((center.previousTrackCommand, center.previousTrackCommand.addTarget { [weak self] _ in
            MainActor.assumeIsolated { if let self, !self.stopped { self.previous() } }
            return .success
        }))
        remoteTargets.append((center.changePlaybackPositionCommand, center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let event = event as? MPChangePlaybackPositionCommandEvent else { return .commandFailed }
            MainActor.assumeIsolated { if let self, !self.stopped { self.seek(to: event.positionTime) } }
            return .success
        }))
    }
}
