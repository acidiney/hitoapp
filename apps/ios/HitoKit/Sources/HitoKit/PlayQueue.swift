public struct PlayQueue: Equatable, Sendable {
    public enum RepeatMode: Equatable, Sendable {
        case off, list, track
    }

    public struct Removed: Equatable, Sendable {
        let track: Track
        let queued: Bool
        let index: Int
    }

    public struct FailureWalk: Sendable {
        private var remaining: Int?

        public init() {}

        public mutating func advanceAfterFailure(in queue: inout PlayQueue) -> Track? {
            guard queue.repeatMode != .track else { return nil }
            if remaining == nil {
                let currentIsListed = queue.list.indices.contains(queue.position)
                    && queue.list[queue.position].id == queue.current?.id
                remaining = queue.list.count + queue.queued.count - (currentIsListed ? 1 : 0)
            }
            guard let remaining, remaining > 0, let next = queue.advance() else { return nil }
            self.remaining = remaining - 1
            return next
        }

        public mutating func reset() {
            remaining = nil
        }
    }

    public private(set) var list: [Track] = []
    public private(set) var position = 0
    public private(set) var queued: [Track] = []
    public private(set) var current: Track?
    public private(set) var context: String?
    public private(set) var playlist: Playlist?
    public private(set) var shuffled = false
    public private(set) var heard: [String] = []
    public var repeatMode = RepeatMode.off
    private var original: [Track] = []

    public init() {}

    public var upNext: [Track] {
        guard position + 1 < list.count else { return [] }
        return Array(list[(position + 1)...])
    }

    public var following: Track? {
        if repeatMode == .track { return current }
        if let first = queued.first { return first }
        if position + 1 < list.count { return list[position + 1] }
        return repeatMode == .list ? list.first : nil
    }

    public var played: [Track] { Array(list.prefix(position)) }

    public var upcoming: [Track] {
        guard repeatMode != .track else { return [] }
        return queued + upNext + (repeatMode == .list ? played : [])
    }

    @discardableResult
    public mutating func jump(to id: String) -> Track? {
        if let index = queued.firstIndex(where: { $0.id == id }) {
            current = queued.remove(at: index)
            markHeard()
            return current
        }
        guard let index = list.firstIndex(where: { $0.id == id }) else { return nil }
        if shuffled, index < position {
            list.insert(list.remove(at: index), at: position)
        } else {
            position = index
        }
        current = list[position]
        markHeard()
        return current
    }

    public var hasNext: Bool { !queued.isEmpty || !upNext.isEmpty || (repeatMode == .list && !list.isEmpty) }

    public mutating func start(_ tracks: [Track], at index: Int, from context: String, playlist: Playlist? = nil, heard: [String] = []) {
        list = tracks
        original = list
        position = tracks.indices.contains(index) ? index : 0
        queued = []
        shuffled = false
        current = list.indices.contains(position) ? list[position] : nil
        self.context = context
        self.playlist = playlist
        self.heard = heard
        markHeard()
    }

    private mutating func markHeard() {
        guard let current else { return }
        heard.removeAll { $0 == current.id }
        heard.append(current.id)
    }

    public mutating func setShuffle<Generator: RandomNumberGenerator>(_ on: Bool, using generator: inout Generator) {
        guard on != shuffled, current != nil, list.indices.contains(position) else { return }
        shuffled = on
        if on {
            original = list
            let place = list[position]
            var others = list
            others.remove(at: position)
            let order = Dictionary(heard.enumerated().map { ($1, $0) }, uniquingKeysWith: { $1 })
            let before = others.filter { order[$0.id] != nil }.sorted { order[$0.id, default: 0] < order[$1.id, default: 0] }
            var after = others.filter { order[$0.id] == nil }
            after.shuffle(using: &generator)
            list = before + [place] + after
            position = before.count
        } else {
            let playing = list[position]
            list = original
            position = list.firstIndex { $0.id == playing.id } ?? 0
        }
    }

    public mutating func playNext(_ track: Track) {
        queued.append(track)
    }

    @discardableResult
    public mutating func advance() -> Track? {
        if repeatMode == .track, let current { return current }
        if !queued.isEmpty {
            current = queued.removeFirst()
            markHeard()
            return current
        }
        if position + 1 < list.count {
            position += 1
        } else if repeatMode == .list, !list.isEmpty {
            position = 0
            heard = []
        } else {
            return nil
        }
        current = list[position]
        markHeard()
        return current
    }

    public static let restartsAfter = 3.0

    public func preceding(at seconds: Double) -> Track? {
        guard seconds <= Self.restartsAfter, position > 0 else { return nil }
        return list[position - 1]
    }

    @discardableResult
    public mutating func back() -> Track? {
        guard position > 0 else { return nil }
        position -= 1
        current = list[position]
        markHeard()
        return current
    }

    public mutating func clearUpcoming() {
        queued = []
        list = Array(list.prefix(position + 1))
        original = list
    }

    public mutating func move(upcoming id: String, by offset: Int) {
        if let index = queued.firstIndex(where: { $0.id == id }) {
            let target = min(max(index + offset, 0), queued.count - 1)
            queued.swapAt(index, target)
            return
        }
        guard let index = list.indices.dropFirst(position + 1).first(where: { list[$0].id == id }) else { return }
        let target = min(max(index + offset, position + 1), list.count - 1)
        list.swapAt(index, target)
    }

    @discardableResult
    public mutating func remove(upcoming id: String) -> Removed? {
        if let index = queued.firstIndex(where: { $0.id == id }) {
            return Removed(track: queued.remove(at: index), queued: true, index: index)
        }
        guard let index = list.indices.dropFirst(position + 1).first(where: { list[$0].id == id }) else { return nil }
        original.removeAll { $0.id == id }
        return Removed(track: list.remove(at: index), queued: false, index: index)
    }

    public mutating func restore(_ removed: Removed) {
        if removed.queued {
            queued.insert(removed.track, at: min(removed.index, queued.count))
        } else {
            list.insert(removed.track, at: min(max(removed.index, position + 1), list.count))
            if !shuffled { original = list } else { original.append(removed.track) }
        }
    }
}
