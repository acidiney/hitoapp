import HitoKit
import SwiftUI

struct SearchView: View {
    @Environment(AppModel.self) private var model
    var active = true
    @State private var text = ""
    @State private var tracks = Feed<Track>()
    @State private var artists: [Artist] = []
    @State private var albums: [Album] = []
    @State private var scope = SearchScope.all
    @State private var searchable: [PluginConnection] = []
    @State private var service: PluginConnection?
    @State private var remote: [PluginResult] = []
    @State private var remoteState = RemoteState.idle
    @State private var searchFailed = false
    @State private var attempt = 0
    @State private var adopting: String?
    @State private var adoptNote: String?
    @State private var importing: String?
    @State private var opened: Playlist?
    @FocusState private var focused: Bool

    enum RemoteState: Equatable {
        case idle, searching, failed, credentials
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
                            let on = service?.id == plugin.id
                            Button {
                                service = on ? nil : plugin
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
                        VStack(alignment: .leading, spacing: 6) {
                            Text("Search your library and connected services").font(Theme.bodyStrong)
                            Text("Find an artist, album or track.").font(Theme.small).foregroundStyle(Theme.soft)
                        }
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
                    if let service, !query.isEmpty {
                        remoteSection(service)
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
        .task(id: "\(query)|\(service?.id ?? "")") { await searchRemote() }
        .task { await loadSearchable() }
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
        .onChange(of: active) { focused = active }
    }

    private var top: SearchScope.Top? {
        SearchScope.topKind(query: query, tracks: tracks.items.count, albums: albums.count, artistNames: artists.map(\.name))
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
            case .track: if let first = tracks.items.first { TopTrack(track: first) { model.player?.play([first], at: 0, from: "Search") }.trackActions(first) }
            case .album: if let first = albums.first { NavigationLink(value: first) { TopAlbum(album: first) }.buttonStyle(.wholeLabel).albumActions(first) }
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
                        NavigationLink(value: album) { AlbumCard(album: album, width: 132) }.buttonStyle(.wholeLabel)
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
                NavigationLink(value: artist) {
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
            ForEach(Array(shown.enumerated()), id: \.element.id) { index, track in
                HStack(spacing: 0) {
                    Button {
                        model.player?.play(shown, at: index, from: "Search")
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

    private func remoteSection(_ plugin: PluginConnection) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("From \(plugin.name)").font(Theme.heading).padding(.top, 4).padding(.bottom, 14).accessibilityAddTraits(.isHeader)
            switch remoteState {
            case .searching where remote.isEmpty:
                Text("Searching \(plugin.name)…").font(Theme.small).foregroundStyle(Theme.soft).padding(.vertical, 8)
            case .failed:
                Text("\(plugin.name) couldn't be searched. Your library results are unaffected.").font(Theme.small).foregroundStyle(Theme.alert).padding(.vertical, 8)
            case .credentials:
                Text(HitoAPI.Problem.credentialsMessage + " Open Plugins to sign in again.").font(Theme.small).foregroundStyle(Theme.alert).padding(.vertical, 8)
            default:
                if remote.isEmpty {
                    Text("Nothing on \(plugin.name) matches “\(query)”.").font(Theme.small).foregroundStyle(Theme.soft).padding(.vertical, 8)
                }
            }
            if let adoptNote {
                Text(adoptNote).font(Theme.small).foregroundStyle(Theme.soft).padding(.vertical, 6)
            }
            ForEach(remote) { result in
                HStack(spacing: 12) {
                    ZStack { Theme.raised }.frame(width: 44, height: 44).clipShape(RoundedRectangle(cornerRadius: 6)).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(result.title).font(Theme.bodyStrong).lineLimit(1)
                        Text(([result.artist] + (result.durationMs.map { [Duration.milliseconds($0).clock] } ?? [])).joined(separator: " · ")).font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(1)
                    }
                    Spacer(minLength: 4)
                    if plugin.capabilities.contains("sources") {
                        RoundAction(icon: "play", label: "Play \(result.title)", busy: adopting == result.id) { Task { await adopt(result, from: plugin, play: true) } }
                    }
                    RoundAction(icon: "plus", label: "Add \(result.title) to your library", busy: adopting == result.id) { Task { await adopt(result, from: plugin, play: false) } }
                }
                .frame(minHeight: 60)
                .accessibilityElement(children: .contain)
            }
        }
        .padding(.trailing, -8)
    }

    private func loadSearchable() async {
        guard let api = model.api, let state = try? await Plugins(api: api).load() else { return }
        searchable = state.connections.filter { $0.capabilities.contains("search") }
        if let service, !searchable.contains(where: { $0.id == service.id }) { self.service = nil }
    }

    private func searchRemote() async {
        remote = []
        adoptNote = nil
        guard let service, !query.isEmpty, let api = model.api else {
            remoteState = .idle
            return
        }
        remoteState = .searching
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled else { return }
        do {
            let found = try await Plugins(api: api).search(service.id, revision: service.revision, query: query)
            guard !Task.isCancelled else { return }
            remote = found
            remoteState = .idle
        } catch is CancellationError {
        } catch {
            guard !Task.isCancelled else { return }
            remoteState = error as? HitoAPI.Problem == .credentialsRequired ? .credentials : .failed
            model.handle(error)
        }
    }

    private func adopt(_ result: PluginResult, from plugin: PluginConnection, play: Bool) async {
        guard let api = model.api else { return }
        adopting = result.id
        defer { adopting = nil }
        do {
            let track = try await Plugins(api: api).adopt(plugin.id, revision: plugin.revision, result: result.id)
            remote.removeAll { $0.id == result.id }
            if play && track.available {
                model.player?.play([track], at: 0, from: "Search")
                adoptNote = nil
            } else {
                adoptNote = play ? "No source is ready to play \(track.title) yet. It was added to your library." : "Added \(track.title) to your library."
            }
        } catch {
            adoptNote = PluginTrouble.message(error, otherwise: "\(plugin.name) couldn't add \(result.title). Try again.")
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
