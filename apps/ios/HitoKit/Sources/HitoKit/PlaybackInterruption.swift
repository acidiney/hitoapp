public struct PlaybackInterruption: Sendable {
    public enum Event: Sendable {
        case began
        case ended
    }

    public enum Decision: Equatable, Sendable {
        case ignored
        case hold
        case resume
    }

    private var playbackRequested = false
    private var interrupted = false

    public init() {}

    public var mayPlay: Bool { playbackRequested && !interrupted }
    public var isInterrupted: Bool { interrupted }
    public var hasPlaybackIntent: Bool { playbackRequested }

    public func canReconcilePlayingState(engineIsPlaying: Bool) -> Bool {
        mayPlay && engineIsPlaying
    }

    public func shouldPlayHandoff(ended: Bool, wasPlaying: Bool) -> Bool {
        mayPlay && (ended || wasPlaying)
    }

    public mutating func requestPlay() {
        playbackRequested = true
        interrupted = false
    }

    public mutating func requestPause() {
        playbackRequested = false
    }

    public mutating func invalidate() {
        playbackRequested = false
        interrupted = false
    }

    public mutating func handle(_ event: Event?, shouldResume: Bool = false) -> Decision {
        guard let event else { return .ignored }
        switch event {
        case .began:
            guard !interrupted else { return .ignored }
            interrupted = true
            return .hold
        case .ended:
            guard interrupted else { return .ignored }
            interrupted = false
            guard shouldResume, playbackRequested else {
                playbackRequested = false
                return .ignored
            }
            return .resume
        }
    }
}
