import HitoKit
import SwiftUI

struct SearchView: View {
    @Environment(AppModel.self) private var model
    var active = true
    let open: (PlayerRoute) -> Void
    @State private var text = ""
    @State private var tracks = Feed<Track>()
    @State private var artists: [Artist] = []
    @State private var albums: [Album] = []
    @State private var scope = SearchScope.all
    @State private var searchable: [PluginConnection] = []
    @State private var services = SearchedServices()
    @State private var remotes: [String: Remote] = [:]
    @State private var searchFailed = false
    @State private var attempt = 0
    @State private var adopting: Set<Adoption> = []
    @State private var serviceResults = ServiceResults()
    @State private var importing: String?
    @State private var opened: Playlist?
    @State private var recentPlay = RecentPlay()
    @FocusState private var focused: Bool

    struct Adoption: Hashable {
        let key: ServiceResults.Key
        let play: Bool
    }

    enum RemoteState: Equatable {
        case idle, searching, failed, credentials
    }

    struct Remote {
        let query: String
        var items: [PluginResult] = []
        var state = RemoteState.searching
        var hasMore = false
        var extending = false
        var note: String?
    }

    struct Section: Identifiable {
        let plugin: PluginConnection
        let remote: Remote
        let items: [PluginResult]

        var id: String { plugin.id }
    }

    var query: String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return PlaylistLink.looksLikePlaylist(trimmed) ? "" : trimmed
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 10) {
                Icon("search").foregroundStyle(Theme.quiet)
                TextField("", text: $text, prompt: Text("Search, or paste a playlist link").foregroundStyle(Theme.quiet))
                    .accessibilityLabel("Search")
                    .focused($focused)
                    .submitLabel(.search)
                    .onSubmit { focused = false }
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                if !text.isEmpty {
                    IconButton(icon: "close", label: "Clear search", color: Theme.quiet) { text = "" }
                }
                if focused {
                    TextAction(title: "Done", inset: 8) { focused = false }
                }
            }
            .padding(.leading, 16)
            .padding(.trailing, 4)
            .frame(minHeight: 48)
            .background(Capsule().fill(Theme.field))
            .overlay(Capsule().strokeBorder(focused ? Theme.accent : Theme.line, lineWidth: focused ? 2 : 1))
            .padding(.horizontal, 16)
            if PlaylistLink.looksLikePlaylist(text) {
                HStack(spacing: 12) {
                    Icon("link", size: 20).foregroundStyle(Theme.focus)
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(PlaylistLink.service(of: text) ?? "Playlist") playlist link").font(Theme.bodyStrong)
                        Text("Follow it or copy it").font(Theme.small).foregroundStyle(Theme.quiet)
                    }
                    Spacer(minLength: 8)
                    Button { importing = text.trimmingCharacters(in: .whitespacesAndNewlines) } label: {
                        Text("Open").font(Theme.smallStrong).foregroundStyle(Theme.onAccent).padding(.horizontal, 18).frame(minHeight: 40).background(Capsule().fill(Theme.accent))
                    }
                    .buttonStyle(.wholeLabel)
                }
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 14).fill(Theme.field))
                .padding(.horizontal, 16)
                .accessibilityElement(children: .combine)
            }
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(SearchScope.allCases) { option in
                        let on = scope == option
                        Button { scope = option } label: {
                            Text(option.label)
                                .font(Theme.smallMedium)
                                .foregroundStyle(on ? Theme.ground : Theme.text)
                                .padding(.horizontal, 14)
                                .frame(minHeight: 44)
                                .background(Capsule().fill(on ? Theme.text : Color.clear))
                                .overlay(Capsule().strokeBorder(on ? Color.clear : Theme.line))
                        }
                        .buttonStyle(.wholeLabel)
                        .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 16)
            }
            .scrollIndicators(.hidden)
            .accessibilityLabel("Search scope")
            if !searchable.isEmpty {
                ScrollView(.horizontal) {
                    HStack(spacing: 8) {
                        Text("Your library")
                            .font(Theme.smallMedium)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 44)
                            .background(Capsule().fill(Theme.field))
                        ForEach(searchable) { plugin in
                            let on = isAsked(plugin)
                            Button {
                                services.turn(plugin.id, on: !on)
                                if !on, scope == .albums || scope == .artists { scope = .all }
                            } label: {
                                HStack(spacing: 8) {
                                    if on { Icon("check", size: 14).foregroundStyle(Theme.focus) }
                                    Text(plugin.name).font(Theme.smallMedium)
                                }
                                .foregroundStyle(Theme.text)
                                .padding(.horizontal, 14)
                                .frame(minHeight: 44)
                                .background(Capsule().fill(on ? Theme.field : Color.clear))
                                .overlay(Capsule().strokeBorder(on ? Theme.accent : Theme.line))
                            }
                            .buttonStyle(.wholeLabel)
                            .accessibilityLabel("Also search \(plugin.name)")
                            .accessibilityAddTraits(on ? .isSelected : [])
                        }
                    }
                    .padding(.horizontal, 16)
                }
                .scrollIndicators(.hidden)
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 14) {
                    if query.isEmpty {
                        RecentSearchList(play: recentPlay, open: open)
                    } else if searchFailed && tracks.isEmpty && artists.isEmpty && albums.isEmpty {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Your library couldn't be searched").font(Theme.bodyStrong)
                            HStack(spacing: 8) {
                                Text("Hito didn't get an answer.").font(Theme.small).foregroundStyle(Theme.soft)
                                TextAction(title: "Try again") { attempt += 1 }
                            }
                        }
                    } else if tracks.isEmpty && artists.isEmpty && albums.isEmpty {
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Nothing in your library matches “\(query)”").font(Theme.bodyStrong)
                            Text("Check the spelling, or try fewer words.").font(Theme.small).foregroundStyle(Theme.soft)
                        }
                    } else {
                        results
                    }
                    if !query.isEmpty {
                        ForEach(sections) { remoteSection($0) }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 16)
            }
            .scrollIndicators(.hidden)
        }
        .task(id: "\(query)|\(attempt)") {
            searchFailed = false
            guard !query.isEmpty, let api = model.api else {
                artists = []
                albums = []
                return
            }
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            let library = Library(api: api)
            let search = query
            tracks.reset { try await library.tracks(offset: $0, search: search) }
            async let foundArtists = try? library.artists(offset: 0, search: search).items
            async let foundAlbums = try? library.albums(offset: 0, search: search).items
            await tracks.more(model)
            let (matchedArtists, matchedAlbums) = await (foundArtists, foundAlbums)
            guard !Task.isCancelled else { return }
            artists = matchedArtists ?? []
            albums = matchedAlbums ?? []
            searchFailed = matchedArtists == nil || matchedAlbums == nil || tracks.failed
        }
        .task(id: [query] + asked.map(\.id)) { await searchRemotes() }
        .task(id: active) { if active { await loadSearchable() } }
        .fullScreenCover(item: Binding(get: { importing.map(Link.init) }, set: { importing = $0?.value })) { link in
            ImportSheet(initialLink: link.value) { id in
                Task {
                    guard let api = model.api else { return }
                    opened = (try? await Playlists(api: api).list())?.first { $0.id == id }
                }
            }
            .presentationBackground(.clear)
        }
        .navigationDestination(item: $opened) { PlaylistView(playlist: $0).pushed(tint: Theme.header) }
        .onAppear { focused = active }
        .onChange(of: query) { recentPlay.problem = nil }
        .onChange(of: active) { focused = active }
    }

    private func isAsked(_ plugin: PluginConnection) -> Bool {
        (scope == .all || scope == .tracks) && services.isOn(plugin.id)
    }

    private var asked: [PluginConnection] { searchable.filter(isAsked) }

    private var sections: [Section] {
        var shown = ShownSongs(library: tracks.items)
        return asked.map { plugin in
            let answer = remotes[plugin.id]
            let remote = answer?.query == query ? answer ?? Remote(query: query) : Remote(query: query)
            let items = shown.unrepeated(remote.items) { serviceResults.wasUsed(ServiceResults.Key(plugin: plugin.id, result: $0.id)) }
            return Section(plugin: plugin, remote: remote, items: items)
        }
    }

    private var top: SearchScope.Top? {
        SearchScope.topKind(query: query, tracks: tracks.items.count, albums: albums.count, artistNames: artists.map(\.name))
    }

    private func choose(_ item: RecentSearches.Item, _ route: PlayerRoute) {
        model.remember(item)
        open(route)
    }

    private var topArtist: Artist? {
        guard top == .artist else { return nil }
        let wanted = query.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: .current)
        return artists.first { $0.name.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: .current) == wanted } ?? artists.first
    }

    @ViewBuilder private var results: some View {
        if scope == .all {
            switch top {
            case .artist: if let topArtist { TopResult(artist: topArtist).artistActions(topArtist, detail: topArtist.countLabel) }
            case .track: if let first = tracks.items.first { TopTrack(track: first) { model.player?.playFromSearch(first, among: [first]) }.trackActions(first) }
            case .album: if let first = albums.first { Button { choose(.album(first), .album(first)) } label: { TopAlbum(album: first) }.buttonStyle(.wholeLabel).albumActions(first) }
            case nil: EmptyView()
            }
        }
        if scope == .all || scope == .tracks, !tracks.items.isEmpty {
            trackSection
        }
        if scope == .all || scope == .albums, !albums.isEmpty {
            Text("Albums").font(Theme.heading).padding(.top, 4).accessibilityAddTraits(.isHeader)
            ScrollView(.horizontal) {
                HStack(alignment: .top, spacing: 12) {
                    ForEach(albums) { album in
                        Button { choose(.album(album), .album(album)) } label: { AlbumCard(album: album, width: 132) }.buttonStyle(.wholeLabel)
                            .albumActions(album)
                    }
                }
            }
            .scrollIndicators(.hidden)
        }
        let others = scope == .artists ? artists : artists.filter { $0.id != topArtist?.id }
        if scope == .all || scope == .artists, !others.isEmpty {
            Text("Artists").font(Theme.heading).padding(.top, 4).accessibilityAddTraits(.isHeader)
            ForEach(others) { artist in
                Button { choose(.artist(artist), .artist(artist)) } label: {
                    HStack(spacing: 12) {
                        ZStack { Theme.tile; Icon("person", size: 20).foregroundStyle(Theme.coverMark) }
                            .frame(width: 44, height: 44)
                            .clipShape(Circle())
                        VStack(alignment: .leading, spacing: 0) {
                            Text(artist.name).lineLimit(1)
                            Text(artist.countLabel).font(Theme.small).foregroundStyle(Theme.quiet)
                        }
                        Spacer(minLength: 8)
                        Icon("chevron-right", size: 16).foregroundStyle(Theme.quiet)
                    }
                    .frame(minHeight: 60)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.wholeLabel)
                .artistActions(artist, detail: artist.countLabel)
            }
        }
    }

    private var trackSection: some View {
        let limited = scope == .all
        let shown = limited ? Array(tracks.items.prefix(SearchScope.trackPreview)) : tracks.items
        return VStack(alignment: .leading, spacing: 0) {
            Text("Tracks").font(Theme.heading).padding(.top, 4).padding(.bottom, 14).accessibilityAddTraits(.isHeader)
            ForEach(shown, id: \.id) { track in
                HStack(spacing: 0) {
                    Button {
                        model.player?.playFromSearch(track, among: shown)
                    } label: {
                        SearchRow(track: track, isCurrent: model.player?.current?.id == track.id)
                    }
                    .buttonStyle(.wholeLabel)
                    if !track.isPlayable {
                        FindButton(track: track) { tracks.replace(track.id, with: $0) }
                    }
                    Menu { TrackMenu(track: track) } label: {
                        Icon("more-vertical").foregroundStyle(Theme.quiet).frame(width: 44, height: 44).contentShape(Circle())
                    }
                    .accessibilityLabel("More actions for \(track.title)")
                }
                .trackActions(track)
            }
            if limited {
                if tracks.total.map({ $0 > shown.count }) ?? (tracks.items.count > shown.count) {
                    TextAction(title: "Show all \(tracks.total ?? tracks.items.count) tracks") { scope = .tracks }
                        .padding(.top, 6)
                }
            } else {
                FeedFooter(feed: tracks)
            }
        }
        .padding(.trailing, -8)
    }

    private func remoteSection(_ section: Section) -> some View {
        let plugin = section.plugin
        let remote = section.remote
        let limited = scope == .all && asked.count > 1
        let shown = limited ? Array(section.items.prefix(SearchScope.servicePreview)) : section.items
        return VStack(alignment: .leading, spacing: 0) {
            Text("From \(plugin.name)").font(Theme.heading).padding(.top, 4).padding(.bottom, 14).accessibilityAddTraits(.isHeader)
            switch remote.state {
            case .searching where section.items.isEmpty:
                Text("Searching \(plugin.name)…").font(Theme.small).foregroundStyle(Theme.soft).padding(.vertical, 8)
            case .failed:
                Text("\(plugin.name) couldn't be searched. Your other results are unaffected.").font(Theme.small).foregroundStyle(Theme.alert).padding(.vertical, 8)
            case .credentials:
                Text(HitoAPI.Problem.credentialsMessage + " Open Plugins to sign in again.").font(Theme.small).foregroundStyle(Theme.alert).padding(.vertical, 8)
            default:
                if remote.items.isEmpty {
                    Text("Nothing on \(plugin.name) matches “\(query)”.").font(Theme.small).foregroundStyle(Theme.soft).padding(.vertical, 8)
                } else if section.items.isEmpty {
                    Text("Everything \(plugin.name) found is already shown above.").font(Theme.small).foregroundStyle(Theme.soft).padding(.vertical, 8)
                }
            }
            ForEach(shown) { result in
                remoteRow(result, from: plugin)
            }
            if let note = remote.note {
                Text(note).font(Theme.small).foregroundStyle(Theme.alert).padding(.vertical, 6)
            }
            if limited {
                if section.items.count > shown.count || remote.hasMore {
                    TextAction(title: "See all results from \(plugin.name)") { scope = .tracks }
                        .padding(.top, 6)
                }
            } else if remote.hasMore {
                TextAction(title: remote.extending ? "Searching \(plugin.name)…" : "Show more from \(plugin.name)") { Task { await extendRemote(plugin) } }
                    .disabled(remote.extending)
                    .padding(.top, 6)
            }
        }
        .padding(.trailing, -8)
    }

    private func remoteRow(_ result: PluginResult, from plugin: PluginConnection) -> some View {
        let key = ServiceResults.Key(plugin: plugin.id, result: result.id)
        let isCurrent = serviceResults.isCurrent(key, playing: model.player?.current?.id)
        let playing = isCurrent && model.player?.state == .playing
        let starting = adopting.contains(Adoption(key: key, play: true)) || (isCurrent && model.player?.state == .loading)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                if let cover = plugin.cover(for: result) {
                    Cover(path: cover.path, query: cover.query, size: 44)
                } else {
                    ZStack { Theme.raised }.frame(width: 44, height: 44).clipShape(RoundedRectangle(cornerRadius: 6)).accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: 0) {
                    Text(result.title).font(Theme.bodyStrong).foregroundStyle(isCurrent ? Theme.focus : Theme.text).lineLimit(1)
                    Text([result.knownArtist, result.durationMs.map { Duration.milliseconds($0).clock }].compactMap { $0 }.joined(separator: " · ")).font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(1)
                }
                Spacer(minLength: 4)
                if plugin.capabilities.contains("sources") {
                    RoundAction(icon: playing ? "pause" : "play", label: "\(playing ? "Pause" : "Play") \(result.title)", busy: starting) { play(result, from: plugin, key: key) }
                }
                if serviceResults.track(key) == nil {
                    RoundAction(icon: "plus", label: "Add \(result.title) to your library", busy: adopting.contains(Adoption(key: key, play: false))) { Task { await adopt(result, from: plugin, key: key, play: false) } }
                } else {
                    Icon("check", size: 16)
                        .foregroundStyle(Theme.soft)
                        .frame(width: 44, height: 44)
                        .accessibilityElement()
                        .accessibilityLabel("\(result.title) is in your library")
                }
            }
            .frame(minHeight: 60)
            if let note = serviceResults.note(key) {
                Text(note).font(Theme.small).foregroundStyle(Theme.alert).padding(.leading, 56).padding(.bottom, 8)
            }
        }
        .accessibilityElement(children: .contain)
    }

    private func loadSearchable() async {
        guard let api = model.api else { return }
        async let choice = try? Privacy(api: api).lookups()
        async let loaded = try? Plugins(api: api).load()
        let (lookups, state) = await (choice, loaded)
        guard !Task.isCancelled else { return }
        services.automatic = lookups?.automaticServiceSearch ?? false
        if let state { searchable = SearchedServices.ordered(state.connections) }
    }

    private func searchRemotes() async {
        let search = query
        if remotes.values.contains(where: { $0.query != search }) {
            remotes = [:]
            serviceResults.startSearch()
        }
        let waiting = asked.filter { remotes[$0.id].map { $0.state != .idle } ?? true }
        guard !search.isEmpty, !waiting.isEmpty, let api = model.api else { return }
        for plugin in waiting { remotes[plugin.id] = Remote(query: search) }
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled else { return }
        await withTaskGroup(of: Void.self) { group in
            for plugin in waiting {
                group.addTask { await searchRemote(plugin, for: search, api: api) }
            }
        }
    }

    private func searchRemote(_ plugin: PluginConnection, for search: String, api: HitoAPI) async {
        do {
            let found = try await Plugins(api: api).search(plugin.id, revision: plugin.revision, query: search, limit: SearchScope.servicePage)
            guard !Task.isCancelled, search == query else { return }
            serviceResults.know(found, from: plugin.id)
            remotes[plugin.id] = Remote(query: search, items: found, state: .idle, hasMore: found.count >= SearchScope.servicePage)
        } catch is CancellationError {
        } catch {
            guard !Task.isCancelled, search == query else { return }
            remotes[plugin.id]?.state = error as? HitoAPI.Problem == .credentialsRequired ? .credentials : .failed
            model.handle(error)
        }
    }

    private func extendRemote(_ plugin: PluginConnection) async {
        guard let api = model.api, let remote = remotes[plugin.id], !remote.extending else { return }
        let search = remote.query
        remotes[plugin.id]?.extending = true
        remotes[plugin.id]?.note = nil
        do {
            let found = try await Plugins(api: api).search(plugin.id, revision: plugin.revision, query: search, limit: SearchScope.serviceLimit)
            guard remotes[plugin.id]?.query == search else { return }
            serviceResults.know(found, from: plugin.id)
            let known = Set(remotes[plugin.id]?.items.map(\.id) ?? [])
            remotes[plugin.id]?.items += found.filter { !known.contains($0.id) }
            remotes[plugin.id]?.hasMore = false
            remotes[plugin.id]?.extending = false
        } catch {
            guard remotes[plugin.id]?.query == search else { return }
            remotes[plugin.id]?.extending = false
            remotes[plugin.id]?.note = PluginTrouble.message(error, otherwise: "\(plugin.name) couldn't load more results. Try again.")
            model.handle(error)
        }
    }

    private func play(_ result: PluginResult, from plugin: PluginConnection, key: ServiceResults.Key) {
        guard let player = model.player else { return }
        let next = serviceResults.play(key, playing: player.current?.id)
        serviceResults.choose(key)
        switch next {
        case .toggle: player.toggle()
        case .start(let track): player.playFromSearch(track, among: [track])
        case .add: Task { await adopt(result, from: plugin, key: key, play: true) }
        }
    }

    private func adopt(_ result: PluginResult, from plugin: PluginConnection, key: ServiceResults.Key, play: Bool) async {
        guard let api = model.api else { return }
        let adoption = Adoption(key: key, play: play)
        guard adopting.insert(adoption).inserted else { return }
        defer { adopting.remove(adoption) }
        do {
            let track = try await Plugins(api: api).adopt(plugin.id, revision: plugin.revision, result: result.id)
            serviceResults.save(track, for: key)
            guard play else { return }
            if !track.available {
                serviceResults.explain("No source is ready to play \(track.title) yet. It was added to your library.", for: key)
            } else if serviceResults.isChosen(key) {
                model.player?.playFromSearch(track, among: [track])
            }
        } catch {
            serviceResults.explain(PluginTrouble.message(error, otherwise: "\(plugin.name) couldn't add \(result.title). Try again."), for: key)
            model.handle(error)
        }
    }
}

struct RoundAction: View {
    let icon: String
    let label: String
    var busy = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Group {
                if busy { ProgressView().tint(Theme.soft) } else { Icon(icon, size: icon == "play" ? 14 : 16) }
            }
            .foregroundStyle(Theme.text)
            .frame(width: 44, height: 44)
            .overlay(Circle().strokeBorder(Theme.line))
        }
        .buttonStyle(.wholeLabel)
        .disabled(busy)
        .accessibilityLabel(label)
    }
}

struct TopResult: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize
    let artist: Artist

    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                Theme.tile
                Icon("person", size: 28).foregroundStyle(Theme.coverMark)
            }
            .frame(width: 64, height: 64)
            .clipShape(Circle())
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 0) {
                Text("Top result").font(Theme.label).foregroundStyle(Theme.focus)
                Text(artist.name).font(Theme.result).lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                Text("Artist · \(artist.countLabel) in your library")
                    .font(Theme.small)
                    .foregroundStyle(Theme.quiet)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
            }
            Spacer(minLength: 0)
            Button(action: play) {
                Icon("play", size: 16)
                    .foregroundStyle(Theme.onAccent)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(Theme.accent))
            }
            .buttonStyle(.wholeLabel)
            .accessibilityLabel("Play \(artist.name)")
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 16).fill(Theme.field))
    }

    private func play() {
        guard let api = model.api else { return }
        model.remember(.artist(artist))
        let id = artist.id
        let name = artist.name
        Task {
            do {
                let page = try await Library(api: api).tracks(offset: 0, artist: id)
                model.player?.play(page.items, at: 0, from: name)
            } catch {
                model.handle(error)
            }
        }
    }
}

struct Link: Identifiable {
    let value: String
    var id: String { value }
}

struct TopTrack: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    let track: Track
    let play: () -> Void

    var body: some View {
        HStack(spacing: 14) {
            Cover(path: track.artworkPath, size: 64, radius: 8)
            VStack(alignment: .leading, spacing: 0) {
                Text("Top result").font(Theme.label).foregroundStyle(Theme.focus)
                Text(track.title).font(Theme.result).lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                Text("Track · \(track.artist)").font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
            }
            Spacer(minLength: 0)
            Button(action: play) {
                Icon("play", size: 16)
                    .foregroundStyle(Theme.onAccent)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(Theme.accent))
            }
            .buttonStyle(.wholeLabel)
            .accessibilityLabel("Play \(track.title)")
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 16).fill(Theme.field))
    }
}

struct TopAlbum: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    let album: Album

    var body: some View {
        HStack(spacing: 14) {
            Cover(path: album.artworkPath, size: 64, radius: 8)
            VStack(alignment: .leading, spacing: 0) {
                Text("Top result").font(Theme.label).foregroundStyle(Theme.focus)
                Text(album.title).font(Theme.result).lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                Text(["Album", album.credit].compactMap { $0 }.joined(separator: " · ")).font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
            }
            Spacer(minLength: 0)
            Icon("chevron-right", size: 16).foregroundStyle(Theme.quiet)
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 16).fill(Theme.field))
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}
