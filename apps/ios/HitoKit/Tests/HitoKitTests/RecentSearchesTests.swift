import Foundation
import Testing
@testable import HitoKit

@Suite struct RecentSearchesTests {
    private func track(_ id: String, _ title: String = "Song") -> RecentSearches.Item {
        .track(Track(id: id, title: title, artist: "Shore", album: nil, releaseId: nil, durationMs: 1000, available: true, playsFromServices: false, liked: false))
    }

    private let album = Album(id: "a1", title: "Tide", artist: "Shore", trackCount: 3, year: nil, durationMs: nil)
    private let artist = Artist(id: "a1", name: "Shore", trackCount: 3, albumCount: 1)

    @Test func theLatestChoiceLeadsAndIsKeptOnce() {
        var recent = RecentSearches()
        recent.remember(track("t1", "Morning"))
        recent.remember(.album(album))
        recent.remember(.artist(artist))
        recent.remember(track("t1", "Morning, renamed"))
        #expect(recent.items.map(\.title) == ["Morning, renamed", "Shore", "Tide"])
        #expect(recent.items.map(\.detail) == ["Track · Shore", "Artist", "Album · Shore"])
    }

    @Test func oneChoiceCanBeForgottenAndTheListIsBounded() {
        var recent = RecentSearches()
        for index in 0 ..< RecentSearches.limit + 3 { recent.remember(track("t\(index)")) }
        #expect(recent.items.count == RecentSearches.limit)
        #expect(recent.items.first?.target == "t\(RecentSearches.limit + 2)")
        recent.forget(recent.items[0])
        #expect(recent.items.first?.target == "t\(RecentSearches.limit + 1)")
    }

    @Test func albumsAndArtistsOpenTheirPageAndTracksDoNot() {
        #expect(RecentSearches.Item.artist(artist).route?.title == "Shore")
        #expect(RecentSearches.Item.album(album).route?.title == "Tide")
        #expect(track("t1").route == nil)
    }

    @Test func recentSearchesBelongToOneAccount() {
        let defaults = UserDefaults(suiteName: "recent-searches-tests-\(UUID().uuidString)")!
        var recent = RecentSearches()
        recent.remember(track("t1"))
        recent.remember(.artist(artist))
        recent.save(defaults: defaults, account: "a1")
        #expect(RecentSearches.load(defaults: defaults, account: "a1") == recent)
        #expect(RecentSearches.load(defaults: defaults, account: "a2").items.isEmpty)
        RecentSearches.clear(defaults: defaults, account: "a1")
        #expect(RecentSearches.load(defaults: defaults, account: "a1").items.isEmpty)
    }
}
