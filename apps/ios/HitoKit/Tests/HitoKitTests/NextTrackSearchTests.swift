import Foundation
import Testing
@testable import HitoKit

@MainActor
@Suite struct NextTrackSearchTests {
    let upcoming = ["b", "c"]

    @Test func aSourceIsFoundLongBeforeTheTrackEndsWithoutOpeningIt() async throws {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: false)
        #expect(await script.slept() == NextTrackSearch.settle)
        script.wake()
        #expect(await script.asked() == .locate("b"))
        script.answer(.success(nil))
        #expect(await script.reported() == .located)
        script.search.prepare(upcoming, current: "a", opening: false)
        #expect(script.idle)
    }

    @Test func aListenerWhoSkipsBeforeTheWaitIsOverCausesNoSearch() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: false)
        _ = await script.slept()
        #expect(script.search.take("b") == nil)
        #expect(script.idle)
    }

    @Test func theLastSecondsOpenTheTrackWithoutWaiting() async throws {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: false)
        _ = await script.slept()
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(await script.asked() == .open("b", avoiding: []))
        script.answer(.success(script.audio("b", "s1")))
        #expect(await script.reported() == .opened)
        #expect(script.search.opened(for: "b")?.sourceId == "s1")
        #expect(script.search.opened(for: "b") == nil)
    }

    @Test func aSearchStillRunningWhenTheTrackEndsIsHandedOverInsteadOfRestarted() async throws {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(await script.asked() == .open("b", avoiding: []))
        guard case let .searching(attempt) = script.search.take("b") else {
            Issue.record("The running search was not handed over")
            return
        }
        script.answer(.success(script.audio("b", "s1")))
        #expect(try await attempt.found()?.sourceId == "s1")
        #expect(script.idle)
        #expect(script.released.isEmpty)
    }

    @Test func anEarlySearchStillRunningIsHandedOverToo() async throws {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: false)
        _ = await script.slept()
        script.wake()
        #expect(await script.asked() == .locate("b"))
        guard case let .searching(attempt) = script.search.take("b") else {
            Issue.record("The running search was not handed over")
            return
        }
        script.answer(.success(nil))
        #expect(try await attempt.found() == nil)
    }

    @Test func aHandedOverSearchTheServerNeverAnsweredLeavesTheTrackForAFreshSearch() async throws {
        for problem in [HitoAPI.Problem.noAnswer, .unexpected(503), .providerBusy] {
            let script = Script()
            script.search.prepare(upcoming, current: "a", opening: true)
            _ = await script.asked()
            guard case let .searching(attempt) = script.search.take("b") else {
                Issue.record("The running search was not handed over")
                return
            }
            script.answer(.failure(problem))
            #expect(try await attempt.found() == nil)
        }
    }

    @Test func aHandedOverSearchThatFindsNoSourceSaysSo() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        _ = await script.asked()
        guard case let .searching(attempt) = script.search.take("b") else {
            Issue.record("The running search was not handed over")
            return
        }
        script.answer(.failure(Playback.Problem.noReadySource))
        await #expect(throws: Playback.Problem.noReadySource) { try await attempt.found() }
    }

    @Test func aHandedOverSearchThatIsNoLongerWantedReturnsItsSource() async throws {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        _ = await script.asked()
        guard case let .searching(attempt) = script.search.take("b") else {
            Issue.record("The running search was not handed over")
            return
        }
        let waiting = Task { try await attempt.found() }
        waiting.cancel()
        script.answer(.success(script.audio("b", "s1")))
        await #expect(throws: CancellationError.self) { try await waiting.value }
        #expect(script.released == ["s1"])
    }

    @Test func aSearchForATrackThatIsNoLongerNextReturnsItsSource() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        _ = await script.asked()
        script.search.prepare(["x", "b"], current: "a", opening: true)
        script.answer(.success(script.audio("b", "s1")))
        #expect(await script.asked() == .open("x", avoiding: []))
        script.answer(.success(script.audio("x", "s2")))
        #expect(await script.reported() == .opened)
        #expect(script.released == ["s1"])
        #expect(script.search.opened(for: "x")?.sourceId == "s2")
    }

    @Test func aServerThatDoesNotAnswerIsAskedAgainWhileTheTrackPlays() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        for wait in [2.0, 5, 10] {
            #expect(await script.asked() == .open("b", avoiding: []))
            script.answer(.failure(HitoAPI.Problem.noAnswer))
            #expect(await script.reported() == .retrying)
            #expect(await script.slept() == wait)
            script.search.prepare(upcoming, current: "a", opening: true)
            script.wake()
        }
        #expect(await script.asked() == .open("b", avoiding: []))
        script.answer(.success(script.audio("b", "s1")))
        #expect(await script.reported() == .opened)
        #expect(script.search.passing(upcoming, on: .ended) == 0)
    }

    @Test func aServerThatNeverAnswersIsLeftForTheEndOfTheTrack() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        for _ in 0..<3 {
            _ = await script.asked()
            script.answer(.failure(HitoAPI.Problem.unexpected(503)))
            _ = await script.reported()
            _ = await script.slept()
            script.wake()
        }
        _ = await script.asked()
        script.answer(.failure(HitoAPI.Problem.unexpected(503)))
        #expect(await script.reported() == .missed)
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(script.idle)
        #expect(script.search.passing(upcoming, on: .ended) == 0)
    }

    @Test func waitingToAskAgainIsNotHandedOverAsARunningSearch() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        _ = await script.asked()
        script.answer(.failure(HitoAPI.Problem.noAnswer))
        _ = await script.reported()
        _ = await script.slept()
        #expect(script.search.take("b") == nil)
    }

    @Test func aSignedOutListenerIsToldOnceAndNotAskedAgain() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        _ = await script.asked()
        script.answer(.failure(HitoAPI.Problem.signedOut))
        #expect(await script.reported() == .refused(.signedOut))
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(script.idle)
    }

    @Test func aPreparedSourceThatFailsIsReplacedByAnotherOne() async {
        let script = Script()
        let first = await script.open("b", "s1")
        script.search.reject("b", first)
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(await script.asked() == .open("b", avoiding: ["s1"]))
        script.answer(.success(script.audio("b", "s2")))
        #expect(await script.reported() == .opened)
        #expect(script.released == ["s1"])
        #expect(script.search.opened(for: "b")?.sourceId == "s2")
    }

    @Test func preparedSourcesThatKeepFailingAreLeftForTheEndOfTheTrack() async {
        let script = Script()
        for source in ["s1", "s2", "s1"] {
            let audio = await script.open("b", source)
            script.search.reject("b", audio)
        }
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(script.idle)
        #expect(script.search.passing(upcoming, on: .ended) == 0)
    }

    @Test func aTrackFoundToHaveNoSourceInTheLastSecondsIsPassedAndTheOneAfterIsOpened() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: true)
        _ = await script.asked()
        script.answer(.failure(Playback.Problem.noReadySource))
        #expect(await script.reported() == .missed)
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(await script.asked() == .open("c", avoiding: []))
        #expect(script.search.passing(upcoming, on: .ended) == 1)
        #expect(script.search.passing(upcoming, on: .chosen) == 0)
    }

    @Test func aTrackWithNoSourceEarlyOnIsLookedForAgainInTheLastSeconds() async {
        let script = Script()
        script.search.prepare(upcoming, current: "a", opening: false)
        _ = await script.slept()
        script.wake()
        _ = await script.asked()
        script.answer(.failure(Playback.Problem.notFound("No service knows this track", retryable: false)))
        #expect(await script.reported() == .missed)
        script.search.prepare(upcoming, current: "a", opening: false)
        #expect(script.idle)
        #expect(script.search.passing(upcoming, on: .ended) == 0)
        script.search.prepare(upcoming, current: "a", opening: true)
        #expect(await script.asked() == .open("b", avoiding: []))
    }

    @Test func seekingKeepsWhatWasFoundForTheSameTrack() async {
        let script = Script()
        let audio = await script.open("b", "s1")
        script.search.hold("b", audio)
        script.search.keep("b")
        #expect(script.released.isEmpty)
        script.search.prepare(upcoming, current: "a", opening: false)
        #expect(script.idle)
        guard case let .opened(held) = script.search.take("b") else {
            Issue.record("The opened source was not kept")
            return
        }
        #expect(held.sourceId == "s1")
    }

    @Test func stoppingReturnsTheOpenedSource() async {
        let script = Script()
        let audio = await script.open("b", "s1")
        script.search.hold("b", audio)
        script.search.close()
        await script.settle()
        #expect(script.released == ["s1"])
        #expect(script.search.take("b") == nil)
    }

    @Test func theSameTrackAgainIsNotPreparedTwice() {
        let script = Script()
        script.search.prepare(["a", "b"], current: "a", opening: true)
        #expect(script.idle)
    }
}

@MainActor
private final class Mailbox<Value: Sendable> {
    private var values: [Value] = []
    private var reader: CheckedContinuation<Value, Never>?

    var isEmpty: Bool { values.isEmpty }

    func post(_ value: Value) {
        guard let reader else { return values.append(value) }
        self.reader = nil
        reader.resume(returning: value)
    }

    func next() async -> Value {
        if !values.isEmpty { return values.removeFirst() }
        return await withCheckedContinuation { reader = $0 }
    }
}

@MainActor
private final class Script {
    enum Call: Equatable {
        case locate(String)
        case open(String, avoiding: Set<String>)
    }

    private(set) var search: NextTrackSearch!
    private(set) var released: [String] = []
    private var answers: [CheckedContinuation<AudioRequest?, any Error>] = []
    private var sleeps: [CheckedContinuation<Void, Never>] = []
    private let calls = Mailbox<Call>()
    private let naps = Mailbox<Double>()
    private let events = Mailbox<NextTrackSearch.Event>()

    init() {
        search = NextTrackSearch(
            locate: { [weak self] track in _ = try await self?.answer(to: .locate(track)) },
            open: { [weak self] track, avoiding in
                guard let audio = try await self?.answer(to: .open(track, avoiding: avoiding)) else { throw CancellationError() }
                return audio
            },
            release: { [weak self] audio in await self?.release(audio) },
            sleep: { [weak self] seconds in await self?.nap(seconds) },
            report: { [events] in events.post($0) }
        )
    }

    var idle: Bool { calls.isEmpty && answers.isEmpty }

    func audio(_ track: String, _ source: String) -> AudioRequest {
        AudioRequest(leaseId: "lease-\(source)", recordingId: track, sourceId: source, sourceLabel: source, url: URL(string: "http://192.168.1.20:8080/\(source)")!, headers: [:])
    }

    func open(_ track: String, _ source: String) async -> AudioRequest {
        search.prepare([track], current: "a", opening: true)
        _ = await asked()
        answer(.success(audio(track, source)))
        _ = await reported()
        return search.opened(for: track)!
    }

    func asked() async -> Call { await calls.next() }

    func slept() async -> Double { await naps.next() }

    func reported() async -> NextTrackSearch.Event { await events.next() }

    func answer(_ result: Result<AudioRequest?, any Error>) { answers.removeFirst().resume(with: result) }

    func wake() { sleeps.removeLast().resume() }

    func settle() async {
        for _ in 0..<20 { await Task.yield() }
    }

    private func release(_ audio: AudioRequest) { released.append(audio.sourceId) }

    private func answer(to call: Call) async throws -> AudioRequest? {
        try await withCheckedThrowingContinuation { continuation in
            answers.append(continuation)
            calls.post(call)
        }
    }

    private func nap(_ seconds: Double) async {
        await withCheckedContinuation { continuation in
            sleeps.append(continuation)
            naps.post(seconds)
        }
    }
}
