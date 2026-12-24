import Testing
@testable import HitoKit

@Suite struct PlayQueueTests {
    func track(_ id: String) -> Track {
        Track(id: id, title: id, artist: "Fixture Band", album: nil, releaseId: nil, durationMs: 1000, available: true, playsFromServices: false, liked: false)
    }

    var tracks: [Track] { ["a", "b", "c", "d"].map(track) }

    @Test func startingFromATrackPlaysItThenTheRestOfTheList() {
        var queue = PlayQueue()
        queue.start(tracks, at: 1, from: "Liked tracks")
        #expect(queue.current?.id == "b")
        #expect(queue.upNext.map(\.id) == ["c", "d"])
        #expect(queue.context == "Liked tracks")
    }

    @Test func aQueueRemembersThePlaylistItStartedFromUntilAnotherListStarts() {
        var queue = PlayQueue()
        let playlist = Playlist(id: "p1", name: "Late night", kind: .local)
        queue.start(tracks, at: 0, from: playlist.name, playlist: playlist)
        #expect(queue.playlist == playlist)
        queue.start(tracks, at: 0, from: "Fixture Album")
        #expect(queue.playlist == nil)
    }

    @Test func tracksYouQueuePlayBeforeTheRestOfTheList() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        queue.playNext(track("x"))
        #expect(queue.queued.map(\.id) == ["x"])
        #expect(queue.advance()?.id == "x")
        #expect(queue.advance()?.id == "b")
        #expect(queue.queued.isEmpty)
    }

    @Test func goingBackReturnsToThePreviousTrackInTheList() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        #expect(queue.back()?.id == "b")
        #expect(queue.upNext.map(\.id) == ["c", "d"])
    }

    @Test func previousGoesBackOnlyNearTheStartOfATrack() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        #expect(queue.preceding(at: 0)?.id == "b")
        #expect(queue.preceding(at: PlayQueue.restartsAfter)?.id == "b")
        #expect(queue.preceding(at: PlayQueue.restartsAfter + 0.5) == nil)
        #expect(queue.current?.id == "c")
    }

    @Test func theFirstTrackHasNothingBeforeIt() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        #expect(queue.preceding(at: 0) == nil)
    }

    @Test func theEndOfTheListStopsWithoutWrapping() {
        var queue = PlayQueue()
        queue.start(tracks, at: 3, from: "Fixture Album")
        #expect(queue.advance() == nil)
        #expect(queue.current?.id == "d")
    }

    @Test func clearingUpcomingKeepsWhatIsPlaying() {
        var queue = PlayQueue()
        queue.start(tracks, at: 1, from: "Fixture Album")
        queue.playNext(track("x"))
        queue.clearUpcoming()
        #expect(queue.current?.id == "b")
        #expect(queue.upNext.isEmpty)
        #expect(queue.queued.isEmpty)
    }

    @Test func removingOneUpcomingTrackLeavesTheOthers() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        queue.playNext(track("x"))
        queue.remove(upcoming: "c")
        queue.remove(upcoming: "x")
        #expect(queue.queued.isEmpty)
        #expect(queue.upNext.map(\.id) == ["b", "d"])
    }

    @Test func tracksWithoutASourceStayInTheListSoThePlayerCanFindOne() {
        var queue = PlayQueue()
        var silent = track("b")
        silent = Track(id: silent.id, title: silent.title, artist: silent.artist, album: nil, releaseId: nil, durationMs: 1000, available: false, playsFromServices: false, liked: false)
        queue.start([track("a"), silent, track("c")], at: 0, from: "Fixture Album")
        #expect(queue.upNext.map(\.id) == ["b", "c"])
    }

    @Test func theFollowingTrackIsWhatPlaysNextWithoutMovingTheQueue() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        #expect(queue.following?.id == "d")
        queue.playNext(track("x"))
        #expect(queue.following?.id == "x")
        #expect(queue.current?.id == "c")
        queue.clearUpcoming()
        #expect(queue.following == nil)
        queue.repeatMode = .list
        #expect(queue.following?.id == "a")
        queue.repeatMode = .track
        #expect(queue.following?.id == "c")
    }

    @Test func theProductionFollowingTrackChangesWhenAQueueEditInvalidatesTheStagedTarget() throws {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        let current = try #require(queue.current?.id)
        let staged = try #require(queue.following)
        #expect(staged.id == "b")
        queue.playNext(track("x"))
        #expect(queue.current?.id == current)
        #expect(queue.following?.id == "x")
        #expect(queue.following != staged)

        queue.clearUpcoming()
        #expect(queue.current?.id == current)
        #expect(queue.following == nil)
    }

    @Test func advancingAtEndPromotesTheProductionFollowingTrackExactlyOnce() throws {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        let staged = try #require(queue.following)
        #expect(queue.advance() == staged)
        #expect(queue.current == staged)
        #expect(queue.advance()?.id == "c")
    }

    @Test func upcomingTracksAreInTheOrderTheQueueAdvancesThrough() {
        var queue = PlayQueue()
        queue.start(tracks, at: 1, from: "Fixture Album")
        queue.playNext(track("x"))
        #expect(queue.upcoming.map(\.id) == ["x", "c", "d"])
        queue.repeatMode = .list
        #expect(queue.upcoming.map(\.id) == ["x", "c", "d", "a"])
        var walked: [String] = []
        for _ in queue.upcoming { walked.append(queue.advance()?.id ?? "") }
        #expect(walked == ["x", "c", "d", "a"])
        queue.repeatMode = .track
        #expect(queue.upcoming.isEmpty)
    }

    @Test func playedTracksAreTheOnesBeforeTheCurrentOne() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        #expect(queue.played.map(\.id) == ["a", "b"])
    }

    @Test func tappingATrackInTheQueuePlaysItFromThere() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        #expect(queue.jump(to: "a")?.id == "a")
        #expect(queue.played.isEmpty)
        #expect(queue.upNext.map(\.id) == ["b", "c", "d"])
        queue.playNext(track("x"))
        #expect(queue.jump(to: "x")?.id == "x")
        #expect(queue.queued.isEmpty)
        #expect(queue.advance()?.id == "b")
        #expect(queue.jump(to: "missing") == nil)
    }

    @Test func failureWalkFromTheLastTrackChecksEarlierTracksOnceAndPreservesRepeatList() {
        var queue = PlayQueue()
        queue.start(tracks, at: 3, from: "Fixture Album")
        queue.repeatMode = .list
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue)?.id == "a")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "b")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "c")
        #expect(failures.advanceAfterFailure(in: &queue) == nil)
        #expect(queue.current?.id == "c")
        #expect(queue.repeatMode == .list)
    }

    @Test func failureWalkDoesNotWrapWhenRepeatIsOff() {
        var queue = PlayQueue()
        queue.start(tracks, at: 3, from: "Fixture Album")
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue) == nil)
        #expect(queue.current?.id == "d")
        #expect(queue.repeatMode == .off)
    }

    @Test func failureWalkStopsImmediatelyWhenRepeatingOneTrack() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        queue.repeatMode = .track
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue) == nil)
        #expect(queue.current?.id == "c")
        #expect(queue.advance()?.id == "c")
    }

    @Test func failureWalkCountsDuplicateEntriesBeforeAPlayableTrack() {
        var queue = PlayQueue()
        queue.start([track("a"), track("b"), track("b"), track("c")], at: 1, from: "Fixture Album")
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue)?.id == "b")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "c")
        #expect(failures.advanceAfterFailure(in: &queue) == nil)
    }

    @Test func failureWalkIncludesQueuedTracksWhenTheCurrentTrackWasPoppedFromTheQueue() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        queue.repeatMode = .list
        queue.playNext(track("x"))
        queue.playNext(track("y"))
        #expect(queue.advance()?.id == "x")
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue)?.id == "y")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "b")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "c")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "d")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "a")
        #expect(failures.advanceAfterFailure(in: &queue) == nil)
    }

    @Test func resettingAFailureWalkAllowsAnotherFullAttemptAfterManualRetryOrProgress() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        queue.repeatMode = .list
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue)?.id == "b")
        failures.reset()
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "c")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "d")
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "a")
        #expect(failures.advanceAfterFailure(in: &queue) == nil)
    }

    @Test func aQueueEditRefreshesTheBoundedFailureWalk() {
        var queue = PlayQueue()
        queue.start([track("a"), track("b")], at: 0, from: "Fixture Album")
        var failures = PlayQueue.FailureWalk()

        #expect(failures.advanceAfterFailure(in: &queue)?.id == "b")
        #expect(failures.advanceAfterFailure(in: &queue) == nil)
        queue.playNext(track("c"))
        failures.reset()
        #expect(failures.advanceAfterFailure(in: &queue)?.id == "c")
    }
}

@Suite struct PlayQueueOrderTests {
    func track(_ id: String) -> Track {
        Track(id: id, title: id, artist: "Fixture Band", album: nil, releaseId: nil, durationMs: 1000, available: true, playsFromServices: false, liked: false)
    }

    var tracks: [Track] { ["a", "b", "c", "d", "e"].map(track) }

    @Test func shuffleNeverBringsBackSongsAlreadyHeard() {
        let songs = (0..<12).map { track("s\($0)") }
        var generator = SystemRandomNumberGenerator()
        var queue = PlayQueue()
        queue.start(songs, at: 2, from: "Fixture Album")
        var heard = [queue.current!.id]
        for _ in 0..<4 { heard.append(queue.advance()!.id) }

        queue.setShuffle(true, using: &generator)

        #expect(queue.current?.id == "s6")
        #expect(queue.played.map(\.id) == Array(heard.dropLast()))
        while let next = queue.advance() { heard.append(next.id) }
        #expect(heard.count == songs.count)
        #expect(Set(heard) == Set(songs.map(\.id)))
    }

    @Test func turningShuffleOffAndOnKeepsHeardSongsOut() {
        let songs = (0..<12).map { track("s\($0)") }
        var generator = SystemRandomNumberGenerator()
        var queue = PlayQueue()
        queue.start(songs, at: 0, from: "Fixture Album")
        queue.setShuffle(true, using: &generator)
        var heard = [queue.current!.id]
        for _ in 0..<5 { heard.append(queue.advance()!.id) }
        queue.setShuffle(false, using: &generator)
        queue.setShuffle(true, using: &generator)
        while let next = queue.advance() { heard.append(next.id) }
        #expect(heard.count == songs.count)
        #expect(Set(heard).count == songs.count)
    }

    @Test func shufflingDuringAPlayNextSongKeepsThePlaceInTheList() {
        var generator = SystemRandomNumberGenerator()
        var queue = PlayQueue()
        queue.start(Array(tracks.prefix(4)), at: 1, from: "Fixture Album")
        queue.playNext(track("d"))
        #expect(queue.advance()?.id == "d")
        queue.setShuffle(true, using: &generator)
        #expect(queue.current?.id == "d")
        #expect(Set(queue.list.map(\.id)) == ["a", "b", "c", "d"])
        #expect(queue.list.count == 4)
        #expect(Set(queue.upNext.map(\.id)) == ["a", "c"])
        queue.setShuffle(false, using: &generator)
        #expect(queue.upNext.map(\.id) == ["c", "d"])
    }

    @Test func goingBackToAShuffledSongDoesNotReplayTheOnesAfterIt() {
        let songs = (0..<10).map { track("s\($0)") }
        var generator = SystemRandomNumberGenerator()
        var queue = PlayQueue()
        queue.start(songs, at: 0, from: "Fixture Album")
        queue.setShuffle(true, using: &generator)
        for _ in 0..<5 { queue.advance() }
        let left = queue.upNext.map(\.id)
        #expect(queue.jump(to: "s0")?.id == "s0")
        #expect(queue.current?.id == "s0")
        #expect(queue.upNext.map(\.id) == left)
    }

    @Test func aRepeatedListMixesEverySongAgain() {
        var generator = SystemRandomNumberGenerator()
        var queue = PlayQueue()
        queue.start(Array(tracks.prefix(4)), at: 0, from: "Fixture Album")
        queue.repeatMode = .list
        for _ in 0..<4 { queue.advance() }
        queue.setShuffle(true, using: &generator)
        #expect(queue.current?.id == "a")
        #expect(Set(queue.upNext.map(\.id)) == ["b", "c", "d"])
    }

    @Test func aRestoredQueueRemembersWhatWasHeard() {
        var generator = SystemRandomNumberGenerator()
        var queue = PlayQueue()
        queue.start(Array(tracks.prefix(4)), at: 2, from: "Fixture Album", heard: ["a", "c"])
        #expect(queue.heard == ["a", "c"])
        queue.setShuffle(true, using: &generator)
        #expect(queue.played.map(\.id) == ["a"])
        #expect(Set(queue.upNext.map(\.id)) == ["b", "d"])
    }

    @Test func shuffleKeepsTheCurrentTrackAndMixesOnlyWhatComesNext() {
        var queue = PlayQueue()
        queue.start(tracks, at: 1, from: "Fixture Album")
        var generator = FixedGenerator()
        queue.setShuffle(true, using: &generator)
        #expect(queue.current?.id == "b")
        #expect(Set(queue.upNext.map(\.id)) == ["c", "d", "e", "a"])
        #expect(queue.upNext.map(\.id) != ["c", "d", "e", "a"])
        queue.setShuffle(false, using: &generator)
        #expect(queue.current?.id == "b")
        #expect(queue.upNext.map(\.id) == ["c", "d", "e"])
    }

    @Test func repeatingTheListStartsAgainAfterTheLastTrack() {
        var queue = PlayQueue()
        queue.start(tracks, at: 4, from: "Fixture Album")
        queue.repeatMode = .list
        #expect(queue.advance()?.id == "a")
    }

    @Test func repeatingOneTrackPlaysItAgain() {
        var queue = PlayQueue()
        queue.start(tracks, at: 2, from: "Fixture Album")
        queue.repeatMode = .track
        #expect(queue.advance()?.id == "c")
        #expect(queue.upNext.map(\.id) == ["d", "e"])
    }

    @Test func upcomingTracksMoveUpAndDown() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        queue.move(upcoming: "d", by: -1)
        #expect(queue.upNext.map(\.id) == ["b", "d", "c", "e"])
        queue.move(upcoming: "d", by: 1)
        queue.move(upcoming: "e", by: 1)
        #expect(queue.upNext.map(\.id) == ["b", "c", "d", "e"])
        queue.playNext(track("x"))
        queue.playNext(track("y"))
        queue.move(upcoming: "y", by: -1)
        #expect(queue.queued.map(\.id) == ["y", "x"])
    }

    @Test func aRemovedTrackCanBePutBack() {
        var queue = PlayQueue()
        queue.start(tracks, at: 0, from: "Fixture Album")
        queue.playNext(track("x"))
        let first = queue.remove(upcoming: "c")
        let second = queue.remove(upcoming: "x")
        #expect(queue.upNext.map(\.id) == ["b", "d", "e"])
        queue.restore(try! #require(second))
        queue.restore(try! #require(first))
        #expect(queue.queued.map(\.id) == ["x"])
        #expect(queue.upNext.map(\.id) == ["b", "c", "d", "e"])
    }
}

struct FixedGenerator: RandomNumberGenerator {
    var state: UInt64 = 0x9E37_79B9_7F4A_7C15
    mutating func next() -> UInt64 {
        state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        return state
    }
}
