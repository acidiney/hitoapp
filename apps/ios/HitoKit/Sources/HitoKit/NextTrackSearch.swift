import Foundation

@MainActor
public final class NextTrackSearch {
    public enum Event: Equatable, Sendable {
        case located
        case opened
        case retrying
        case missed
        case refused(HitoAPI.Problem)
    }

    public struct Attempt: Equatable, Sendable {
        let task: Task<AudioRequest?, any Error>

        public func found() async throws -> AudioRequest? {
            do {
                return try await withTaskCancellationHandler {
                    try await task.value
                } onCancel: {
                    task.cancel()
                }
            } catch where Lookahead.Miss(error) == .unanswered {
                return nil
            }
        }
    }

    public enum Taken: Equatable, Sendable {
        case opened(AudioRequest)
        case searching(Attempt)
    }

    private final class Search {
        let track: String
        let opening: Bool
        let attempt: Attempt
        var handedOver = false

        init(track: String, opening: Bool, attempt: Attempt) {
            self.track = track
            self.opening = opening
            self.attempt = attempt
        }
    }

    private struct Pause {
        let track: String
        let opening: Bool
        let task: Task<Void, Never>
    }

    public static let settle: Double = 15
    static let rejections = 3

    private let locate: @Sendable (String) async throws -> Void
    private let open: @Sendable (String, Set<String>) async throws -> AudioRequest
    private let release: @Sendable (AudioRequest) async -> Void
    private let sleep: @Sendable (Double) async -> Void
    private let report: @MainActor (Event) -> Void
    private var early = Lookahead()
    private var last = Lookahead()
    private var located: String?
    private var search: Search?
    private var pause: Pause?
    private var opened: (track: String, audio: AudioRequest)?
    private var rejected: (track: String, sources: [String])?

    public init(
        locate: @escaping @Sendable (String) async throws -> Void,
        open: @escaping @Sendable (String, Set<String>) async throws -> AudioRequest,
        release: @escaping @Sendable (AudioRequest) async -> Void,
        sleep: @escaping @Sendable (Double) async -> Void = { try? await Task.sleep(for: .seconds($0)) },
        report: @escaping @MainActor (Event) -> Void
    ) {
        self.locate = locate
        self.open = open
        self.release = release
        self.sleep = sleep
        self.report = report
    }

    public func prepare(_ upcoming: [String], current: String?, opening: Bool) {
        let target = opening ? last.target(upcoming) : upcoming.first
        keep(target)
        guard let target, target != current, search == nil, opened == nil else { return }
        if opening {
            if pause?.opening == true { return }
            cancelPause()
            begin(target, opening: true)
        } else {
            guard pause == nil, located != target, early.target([target]) != nil else { return }
            begin(target, opening: false, after: Self.settle)
        }
    }

    public func opened(for track: String) -> AudioRequest? {
        guard let opened, opened.track == track else { return nil }
        self.opened = nil
        return opened.audio
    }

    public func take(_ track: String) -> Taken? {
        defer { close() }
        if let audio = opened(for: track) { return .opened(audio) }
        guard let search, search.track == track else { return nil }
        search.handedOver = true
        self.search = nil
        return .searching(search.attempt)
    }

    public func hold(_ track: String, _ audio: AudioRequest) {
        if let opened { giveBack(opened.audio) }
        opened = (track, audio)
    }

    public func reject(_ track: String, _ audio: AudioRequest) {
        giveBack(audio)
        let before = rejected?.track == track ? rejected?.sources ?? [] : []
        rejected = (track, before + [audio.sourceId])
        if before.count + 1 >= Self.rejections { _ = last.missed(track, .inconclusive) }
    }

    public func missed(_ track: String, _ error: any Error) {
        missed(track, error, opening: true)
    }

    public func passing(_ upcoming: [String], on move: Lookahead.Move) -> Int {
        last.passing(upcoming, on: move)
    }

    public func keep(_ track: String?) {
        if let opened, opened.track != track {
            self.opened = nil
            giveBack(opened.audio)
        }
        if let search, search.track != track {
            self.search = nil
            search.attempt.task.cancel()
        }
        if let pause, pause.track != track { cancelPause() }
    }

    public func forget() {
        early = Lookahead()
        last = Lookahead()
        located = nil
        rejected = nil
    }

    public func close() {
        keep(nil)
        forget()
    }

    private func begin(_ track: String, opening: Bool, after seconds: Double) {
        let task = Task { [weak self, sleep] in
            await sleep(seconds)
            guard !Task.isCancelled, let self else { return }
            self.pause = nil
            self.begin(track, opening: opening)
        }
        pause = Pause(track: track, opening: opening, task: task)
    }

    private func begin(_ track: String, opening: Bool) {
        let avoiding = rejected?.track == track ? Set(rejected?.sources ?? []) : []
        let attempt = Attempt(task: Task { [locate, open, release] in
            guard opening else {
                try await locate(track)
                return nil
            }
            let audio = try await open(track, avoiding)
            guard !Task.isCancelled else {
                await release(audio)
                throw CancellationError()
            }
            return audio
        })
        let search = Search(track: track, opening: opening, attempt: attempt)
        self.search = search
        Task { [weak self, release] in
            let result = await attempt.task.result
            if let self, self.search === search {
                self.search = nil
                self.finished(search, result)
            } else if !search.handedOver, case let .success(audio?) = result {
                await release(audio)
            }
        }
    }

    private func finished(_ search: Search, _ result: Result<AudioRequest?, any Error>) {
        switch result {
        case let .success(audio?):
            last.found(search.track)
            opened = (search.track, audio)
            report(.opened)
        case .success(nil):
            located = search.track
            report(.located)
        case let .failure(error):
            missed(search.track, error, opening: search.opening)
        }
    }

    private func missed(_ track: String, _ error: any Error, opening: Bool) {
        let miss = Lookahead.Miss(error)
        let wait = opening ? last.missed(track, miss) : early.missed(track, miss)
        if let problem = error as? HitoAPI.Problem, problem == .signedOut || problem == .locked {
            report(.refused(problem))
        } else if let wait {
            report(.retrying)
            begin(track, opening: opening, after: wait)
        } else {
            report(.missed)
        }
    }

    private func cancelPause() {
        pause?.task.cancel()
        pause = nil
    }

    private func giveBack(_ audio: AudioRequest) {
        Task { [release] in await release(audio) }
    }
}
