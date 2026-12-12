import Testing
@testable import HitoKit

@Suite struct PlaybackInterruptionTests {
    @Test func aMatchedInterruptionResumesPriorPlaybackOnlyOnce() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.mayPlay)
        #expect(playback.handle(.began) == .hold)
        #expect(!playback.mayPlay)
        #expect(playback.handle(.began) == .ignored)
        #expect(!playback.mayPlay)
        #expect(playback.handle(.ended, shouldResume: true) == .resume)
        #expect(playback.mayPlay)
        #expect(playback.handle(.ended, shouldResume: true) == .ignored)
    }

    @Test func anInterruptionDuringLoadingHoldsCompletionUntilResumeIsAllowed() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.began) == .hold)
        #expect(!playback.mayPlay)
        #expect(playback.handle(.ended, shouldResume: true) == .resume)
        #expect(playback.mayPlay)
    }

    @Test func aPausedListenerDoesNotResumeWhenAnInterruptionEnds() {
        var playback = PlaybackInterruption()
        playback.requestPause()
        #expect(playback.handle(.began) == .hold)
        #expect(playback.handle(.ended, shouldResume: true) == .ignored)
        #expect(!playback.mayPlay)
    }

    @Test func anEndWithoutShouldResumeDoesNotKeepAStalePlaybackIntent() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.began) == .hold)
        #expect(playback.handle(.ended, shouldResume: false) == .ignored)
        #expect(!playback.mayPlay)
    }

    @Test func anUnmatchedOrMissingInterruptionEventIsIgnored() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.ended, shouldResume: true) == .ignored)
        #expect(playback.handle(nil, shouldResume: true) == .ignored)
        #expect(playback.mayPlay)
    }

    @Test func aPauseDuringInterruptionRevokesAutomaticResumeIntent() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.began) == .hold)
        playback.requestPause()
        #expect(playback.handle(.ended, shouldResume: true) == .ignored)
        #expect(!playback.mayPlay)
    }

    @Test func losingTheAudioRouteRevokesPendingPlaybackIntent() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.began) == .hold)
        #expect(playback.hasPlaybackIntent)
        #expect(!playback.mayPlay)
        playback.requestPause()
        #expect(!playback.hasPlaybackIntent)
        #expect(playback.isInterrupted)
        #expect(playback.handle(.ended, shouldResume: true) == .ignored)
        #expect(!playback.mayPlay)
    }

    @Test func invalidatingPlaybackMakesAStaleEndHarmless() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.began) == .hold)
        playback.invalidate()
        #expect(playback.handle(.ended, shouldResume: true) == .ignored)
        #expect(!playback.mayPlay)
    }

    @Test func anExplicitPlayCanRecoverWhenTheSystemNeverSendsAnEndEvent() {
        var playback = PlaybackInterruption()
        playback.requestPlay()
        #expect(playback.handle(.began) == .hold)
        #expect(!playback.mayPlay)
        playback.requestPlay()
        #expect(playback.mayPlay)
    }
}
