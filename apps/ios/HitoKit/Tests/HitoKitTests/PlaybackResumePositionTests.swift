import Testing
@testable import HitoKit

@Suite struct PlaybackResumePositionTests {
    @Test func aRequestedPositionBelongsOnlyToItsRecording() {
        var resume = PlaybackResumePosition()
        resume.set(80, for: "a")
        #expect(resume.position(for: "a") == 80)

        resume.set(30, for: "b")
        #expect(resume.position(for: "a") == nil)
        #expect(resume.position(for: "b") == 30)
        resume.clear()
        #expect(resume.position(for: "b") == nil)
    }
}
