public struct PlaybackResumePosition: Equatable, Sendable {
    private var recordingID: String?
    private var seconds: Double?

    public init() {}

    public func position(for recordingID: String) -> Double? {
        guard self.recordingID == recordingID else { return nil }
        return seconds
    }

    public mutating func set(_ seconds: Double?, for recordingID: String?) {
        guard let seconds, seconds.isFinite, seconds >= 0, let recordingID else {
            clear()
            return
        }
        self.recordingID = recordingID
        self.seconds = seconds
    }

    public mutating func clear() {
        recordingID = nil
        seconds = nil
    }
}
