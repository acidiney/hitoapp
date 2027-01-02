import Foundation

public struct RecentSearches: Equatable, Sendable {
    public static let limit = 20

    public struct Item: Codable, Equatable, Identifiable, Sendable {
        public enum Kind: String, Codable, Sendable { case track, album, artist }

        public let kind: Kind
        public let target: String
        public let title: String
        public let artist: String?

        public var id: String { "\(kind.rawValue):\(target)" }

        public init(kind: Kind, target: String, title: String, artist: String? = nil) {
            self.kind = kind
            self.target = target
            self.title = title
            self.artist = artist
        }

        public static func track(_ track: Track) -> Item {
            Item(kind: .track, target: track.id, title: track.title, artist: track.artist)
        }

        public static func album(_ album: Album) -> Item {
            Item(kind: .album, target: album.id, title: album.title, artist: album.credit)
        }

        public static func artist(_ artist: Artist) -> Item {
            Item(kind: .artist, target: artist.id, title: artist.name)
        }

        public var detail: String {
            let label = switch kind {
            case .track: "Track"
            case .album: "Album"
            case .artist: "Artist"
            }
            return [label, artist].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
        }

        public var route: PlayerRoute? {
            switch kind {
            case .track: nil
            case .album: .album(Album(id: target, title: title, artist: artist, trackCount: 0, year: nil, durationMs: nil))
            case .artist: .artist(Artist(id: target, name: title, trackCount: 0, albumCount: 0))
            }
        }

        public var artworkPath: [String]? {
            switch kind {
            case .track: ["api", "v1", "recordings", target, "artwork"]
            case .album: ["api", "v1", "releases", target, "artwork"]
            case .artist: nil
            }
        }
    }

    public private(set) var items: [Item]

    public init(items: [Item] = []) {
        self.items = Array(items.prefix(Self.limit))
    }

    public mutating func remember(_ item: Item) {
        items = Array(([item] + items.filter { $0.id != item.id }).prefix(Self.limit))
    }

    public mutating func forget(_ item: Item) {
        items.removeAll { $0.id == item.id }
    }

    static func key(_ account: String) -> String { "app.hito.recent-searches.\(account)" }

    public static func load(defaults: UserDefaults = .standard, account: String) -> RecentSearches {
        guard let data = defaults.data(forKey: key(account)), let items = try? JSONDecoder().decode([Item].self, from: data) else { return RecentSearches() }
        return RecentSearches(items: items)
    }

    public func save(defaults: UserDefaults = .standard, account: String) {
        guard let data = try? JSONEncoder().encode(items) else { return }
        defaults.set(data, forKey: Self.key(account))
    }

    public static func clear(defaults: UserDefaults = .standard, account: String) {
        defaults.removeObject(forKey: key(account))
    }
}
