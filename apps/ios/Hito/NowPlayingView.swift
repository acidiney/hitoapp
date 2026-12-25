import HitoKit
import SwiftUI

struct NowPlayingView: View {
    enum Panel: Equatable {
        case artwork, lyrics, source
    }

    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let player: Player
    let routes: PlayerRoutes?
    let openQueue: () -> Void
    let go: (PlayerRoute) -> Void
    @State private var panel = Panel.artwork
    @State private var details: Track?
    @State private var pull = PullDown()
    @State private var height = 0.0
    @State private var closing = false
    @State private var swipe: TrackSwipe?
    @State private var coverFrame = CGRect.zero
    @State private var turning = false
    @State private var choosingArtist = false

    var body: some View {
        Group {
            if let track = player.current {
                GeometryReader { geometry in
                    Group {
                        if panel == .artwork {
                            if geometry.size.width > geometry.size.height {
                                landscapeArtwork(track, size: geometry.size)
                            } else {
                                portraitArtwork(track, height: geometry.size.height)
                            }
                        } else {
                            panels(track)
                        }
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            } else {
                VStack {
                    Spacer()
                    Text("Nothing is playing.").foregroundStyle(Theme.soft)
                    Spacer()
                }
                .frame(maxWidth: .infinity)
                .contentShape(Rectangle())
                .gesture(pullToClose)
            }
        }
        .background(Theme.stage.ignoresSafeArea())
        .foregroundStyle(Theme.text)
        .onGeometryChange(for: Double.self) { $0.size.height } action: { height = $0 }
        .offset(y: pulledOffset)
        .opacity(pulledOpacity)
        .presentationBackground(.clear)
        .accessibilityAction(.escape, close)
        .sheet(item: $details) { track in
            NavigationStack { TrackView(track: track).pushed().browsing() }
        }
        .confirmationDialog("Go to artist", isPresented: $choosingArtist, titleVisibility: .visible) {
            ForEach(routes?.artists ?? [], id: \.self) { route in
                Button(route.title) { open(route) }
            }
        }
    }

    private var pullToClose: some Gesture {
        DragGesture(minimumDistance: PullDown.directionDistance, coordinateSpace: .global)
            .onChanged { drag in
                guard !closing, !turning else { return }
                pull.drag(x: drag.translation.width, y: drag.translation.height)
                guard pull.axis == .horizontal else { return }
                if swipe == nil, panel == .artwork, coverFrame.contains(drag.startLocation) {
                    swipe = TrackSwipe(hasNext: player.queue.hasNext, hasPrevious: player.queue.preceding(at: player.position) != nil)
                }
                swipe?.drag(x: drag.translation.width)
            }
            .onEnded { drag in
                guard !closing, !turning else { return }
                if let swipe {
                    pull = PullDown()
                    finish(swipe, velocity: drag.velocity.width)
                } else if pull.closes(velocity: drag.velocity.height, height: height) {
                    close()
                } else {
                    withAnimation(reduceMotion ? nil : .spring(duration: 0.35, bounce: 0.25)) { pull = PullDown() }
                }
            }
    }

    private var pulledOffset: Double {
        if reduceMotion { return 0 }
        return closing ? height * 1.2 : pull.offset
    }

    private var pulledOpacity: Double {
        guard reduceMotion else { return 1 }
        if closing { return 0 }
        return 1 - min(pull.offset / max(height, 1), 0.5)
    }

    private func close() {
        shut(then: nil)
    }

    private func open(_ route: PlayerRoute) {
        shut { go(route) }
    }

    private func shut(then next: (() -> Void)?) {
        guard !closing else { return }
        withAnimation(reduceMotion ? .easeOut(duration: 0.2) : .spring(duration: 0.3, bounce: 0)) {
            closing = true
        } completion: {
            var instant = Transaction()
            instant.disablesAnimations = true
            withTransaction(instant) { dismiss() }
            next?()
        }
    }

    private func openArtist() {
        guard let artists = routes?.artists else { return }
        if artists.count > 1 {
            choosingArtist = true
        } else if let artist = artists.first {
            open(artist)
        }
    }

    @ViewBuilder private func link<Label: View>(_ route: PlayerRoute?, hint: String, action: @escaping () -> Void, @ViewBuilder label: () -> Label) -> some View {
        if route != nil {
            Button(action: action) { label().multilineTextAlignment(.leading).contentShape(Rectangle()) }
                .buttonStyle(.wholeLabel)
                .accessibilityHint(hint)
        } else {
            label()
        }
    }

    private func portraitArtwork(_ track: Track, height: CGFloat) -> some View {
        VStack(spacing: 20) {
            playerHeader(track)
                .simultaneousGesture(pullToClose)
            covers(track)
                .frame(maxHeight: .infinity)
                .gesture(pullToClose)
            adaptiveTrackDetails(track, scrollHeight: min(height * 0.25, 170))
            timeline
            transportControls
            Spacer(minLength: 0)
            PanelPicker(selection: .artwork) { pick($0) }
        }
        .padding(.horizontal, 24)
        .padding(.bottom, 4)
    }

    private func landscapeArtwork(_ track: Track, size: CGSize) -> some View {
        let coverSize = max(120, min(size.height - 24, size.width * 0.39))
        let availableWidth = size.width - 40
        let showsArtwork = availableWidth >= coverSize + 24 + Self.landscapeTransportMinimumWidth
        return HStack(spacing: 24) {
            if showsArtwork {
                covers(track)
                    .frame(width: coverSize, height: coverSize)
                    .clipped()
                    .gesture(pullToClose)
            }
            landscapeControls(track)
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func landscapeControls(_ track: Track) -> some View {
        VStack(spacing: 6) {
            playerHeader(track)
                .simultaneousGesture(pullToClose)
            adaptiveTrackDetails(track)
            timeline
            transportRow(spacing: 0)
                .frame(minWidth: Self.landscapeTransportMinimumWidth)
            PanelPicker(selection: .artwork) { pick($0) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func playerHeader(_ track: Track) -> some View {
        HStack {
            IconButton(icon: "chevron-down", label: "Close now playing", glyph: 22, action: close)
            Spacer()
            Menu {
                Picker("Playback speed", selection: Binding(get: { player.speed }, set: { player.setSpeed($0) })) {
                    ForEach(PlaybackSpeed.choices, id: \.self) { Text(PlaybackSpeed.label($0)).tag($0) }
                }
            } label: {
                Text(PlaybackSpeed.label(player.speed))
                    .font(Theme.smallStrong)
                    .foregroundStyle(player.speed == 1 ? Theme.soft : Theme.focus)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .accessibilityLabel("Playback speed")
            .accessibilityValue(PlaybackSpeed.label(player.speed))
            Menu {
                Button(player.isLiked(track) ? "Remove from Liked tracks" : "Like") { player.toggleLike(track) }
                GoToMenu(routes: routes, go: open)
                Button("Up next", action: openQueue)
                Button("Track details") { details = track }
            } label: {
                Icon("more", size: 20).foregroundStyle(Theme.text).frame(width: 44, height: 44).contentShape(Circle())
            }
            .accessibilityLabel("More actions")
        }
        .padding(.horizontal, -10)
        .frame(minHeight: 44)
    }

    private func adaptiveTrackDetails(_ track: Track, scrollHeight: CGFloat? = nil) -> some View {
        ViewThatFits(in: .vertical) {
            trackDetails(track, contextFirst: true)
                .fixedSize(horizontal: false, vertical: true)
            ScrollView(.vertical) { trackDetails(track, contextFirst: false) }
                .frame(maxHeight: scrollHeight ?? .infinity)
        }
    }

    private func trackDetails(_ track: Track, contextFirst: Bool) -> some View {
        HStack(alignment: .top, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                if contextFirst { playingFrom() }
                link(routes?.album, hint: "Opens the album", action: { if let route = routes?.album { open(route) } }) {
                    Text(track.title).font(Theme.playing).fixedSize(horizontal: false, vertical: true)
                }
                link(routes?.artists.first, hint: (routes?.artists.count ?? 0) > 1 ? "Chooses an artist to open" : "Opens the artist", action: openArtist) {
                    Text(track.artist).foregroundStyle(Theme.soft).fixedSize(horizontal: false, vertical: true)
                }
                if !contextFirst { playingFrom() }
                HStack(spacing: 8) {
                    Circle().fill(player.notice == nil ? Theme.text : Theme.warning).frame(width: 9, height: 9)
                    Text(status).foregroundStyle(player.notice == nil ? Theme.soft : Theme.warning).lineLimit(2).fixedSize(horizontal: false, vertical: true)
                }
                .font(Theme.small)
                .padding(.top, 4)
                .accessibilityElement(children: .combine)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            LikeButton(player: player, track: track)
        }
    }

    @ViewBuilder private func playingFrom() -> some View {
        if let context = player.queue.context {
            link(routes?.playingFrom, hint: routes?.playingFrom.map(hint) ?? "", action: { if let route = routes?.playingFrom { open(route) } }) {
                Text("Playing from \(context)").font(Theme.label).foregroundStyle(Theme.soft).lineLimit(1)
            }
        }
    }

    private var timeline: some View {
        VStack(spacing: 8) {
            Seek(player: player)
            HStack {
                Text(Duration.seconds(player.position).clock)
                Spacer()
                Text("-" + Duration.seconds(max(player.duration - player.position, 0)).clock)
            }
            .font(Theme.caption)
            .monospacedDigit()
            .foregroundStyle(Theme.soft)
            .accessibilityHidden(true)
        }
    }

    private var transportControls: some View {
        transportRow()
    }

    private static let landscapeTransportMinimumWidth: CGFloat = 280

    private func transportRow(spacing: CGFloat? = nil) -> some View {
        HStack(spacing: spacing) {
            IconButton(icon: "shuffle", label: "Shuffle", size: 48, glyph: 20, color: player.shuffled ? Theme.focus : Theme.soft, action: player.toggleShuffle)
                .accessibilityAddTraits(player.shuffled ? .isSelected : [])
            Spacer(minLength: 0)
            IconButton(icon: "previous", label: "Previous track", size: 56, glyph: 26, action: player.previous)
            Spacer(minLength: 0)
            PlayButton(player: player, size: 72, light: true, glyph: 26)
            Spacer(minLength: 0)
            IconButton(icon: "next", label: "Next track", size: 56, glyph: 26, action: player.next)
                .disabled(!player.queue.hasNext)
            Spacer(minLength: 0)
            RepeatButton(player: player)
        }
    }

    private struct CoverSlot: Identifiable {
        let track: Track
        let place: Double
        var id: String { track.id }
    }

    private static let coverGap = 32.0

    private func covers(_ track: Track) -> some View {
        ZStack {
            ForEach(coverSlots(track)) { slot in
                Cover(path: slot.track.artworkPath, radius: 16)
                    .shadow(color: .black.opacity(0.45), radius: 28, y: 24)
                    .offset(x: slot.place * (coverFrame.width + Self.coverGap))
            }
        }
        .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { coverFrame = $0 }
        .offset(x: reduceMotion ? 0 : swipe?.offset ?? 0)
        .opacity(reduceMotion ? 1 - min(abs(swipe?.translation ?? 0) / max(coverFrame.width, 1), 0.5) : 1)
    }

    private func coverSlots(_ track: Track) -> [CoverSlot] {
        var slots = [CoverSlot(track: track, place: 0)]
        guard let swipe, !reduceMotion else { return slots }
        if swipe.hasPrevious, let previous = player.queue.played.last, previous.id != track.id {
            slots.insert(CoverSlot(track: previous, place: -1), at: 0)
        }
        if swipe.hasNext, let next = player.queue.following, next.id != track.id, !slots.contains(where: { $0.id == next.id }) {
            slots.append(CoverSlot(track: next, place: 1))
        }
        return slots
    }

    private func finish(_ ended: TrackSwipe, velocity: Double) {
        guard let turn = ended.turn(velocity: velocity, width: coverFrame.width) else { return springBack() }
        guard ended.slides, !reduceMotion else {
            play(turn)
            return springBack()
        }
        turning = true
        let landing = (coverFrame.width + Self.coverGap) * (turn == .next ? -1 : 1)
        withAnimation(.spring(duration: 0.3, bounce: 0)) {
            swipe?.drag(x: landing)
        } completion: {
            var instant = Transaction()
            instant.disablesAnimations = true
            withTransaction(instant) {
                play(turn)
                swipe = nil
                turning = false
            }
        }
    }

    private func springBack() {
        withAnimation(reduceMotion ? .easeOut(duration: 0.2) : .spring(duration: 0.35, bounce: 0.25)) {
            swipe?.drag(x: 0)
        } completion: {
            if swipe?.translation == 0 { swipe = nil }
        }
    }

    private func play(_ turn: TrackSwipe.Turn) {
        switch turn {
        case .next: player.next()
        case .previous: player.previous()
        }
    }

    private func panels(_ track: Track) -> some View {
        VStack(spacing: 14) {
            HStack(spacing: 12) {
                IconButton(icon: "chevron-down", label: "Close panel, back to artwork", glyph: 22) { panel = .artwork }
                Cover(path: track.artworkPath, size: 48)
                VStack(alignment: .leading, spacing: 0) {
                    Text(track.title).font(Theme.bodyBold).lineLimit(1)
                    Text(player.subtitle).font(Theme.small).foregroundStyle(Theme.soft).lineLimit(1)
                }
                Spacer(minLength: 0)
                PlayButton(player: player, size: 48, light: true)
            }
            .contentShape(Rectangle())
            .gesture(pullToClose)
            HStack(spacing: 10) {
                Text(Duration.seconds(player.position).clock)
                Seek(player: player)
                Text(Duration.seconds(player.duration).clock)
            }
            .font(Theme.caption)
            .monospacedDigit()
            .foregroundStyle(Theme.soft)
            PanelPicker(selection: panel) { pick($0) }
            switch panel {
            case .lyrics: LyricsPanel(player: player, track: track)
            case .source: SourcePanel(player: player, track: track)
            case .artwork: EmptyView()
            }
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 28)
    }

    private func pick(_ choice: PanelPicker.Choice) {
        switch choice {
        case .lyrics: panel = .lyrics
        case .next: openQueue()
        case .source: panel = .source
        }
    }

    private func hint(_ route: PlayerRoute) -> String {
        switch route {
        case .playlist: "Opens the playlist"
        case .album: "Opens the album"
        case .artist, .artistGroup: "Opens the artist"
        }
    }

    private var status: String {
        if player.retrying != nil { return player.searching }
        if player.buffering { return "Buffering…" }
        if let notice = player.notice { return notice }
        if player.state == .loading { return player.searching }
        return player.sourceLabel.map { "Ready · from \($0)" } ?? "Ready"
    }
}

struct PanelPicker: View {
    enum Choice: CaseIterable {
        case lyrics, next, source

        var label: String {
            switch self {
            case .lyrics: "Lyrics"
            case .next: "Up next"
            case .source: "Source"
            }
        }
    }

    let selection: NowPlayingView.Panel
    let choose: (Choice) -> Void

    var body: some View {
        HStack(spacing: 4) {
            ForEach(Choice.allCases, id: \.self) { choice in
                let selected = (choice == .lyrics && selection == .lyrics) || (choice == .source && selection == .source)
                Button { choose(choice) } label: {
                    Text(choice.label)
                        .font(Theme.bodyMedium)
                        .foregroundStyle(selected ? Theme.stage : Theme.text)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(Capsule().fill(selected ? Theme.text : .clear))
                        .contentShape(Capsule())
                }
                .buttonStyle(.wholeLabel)
                .accessibilityAddTraits(selected ? .isSelected : [])
                .accessibilityShowsLargeContentViewer {
                    Text(choice.label)
                }
                .dynamicTypeSize(...DynamicTypeSize.large)
            }
        }
        .padding(4)
        .background(Capsule().fill(Theme.text.opacity(0.1)))
    }
}

struct LikeButton: View {
    let player: Player
    let track: Track

    var body: some View {
        let liked = player.isLiked(track)
        IconButton(icon: liked ? "heart-filled" : "heart", label: "Like", glyph: 24, color: liked ? Theme.liked : Theme.soft) {
            player.toggleLike(track)
        }
        .accessibilityAddTraits(liked ? .isSelected : [])
    }
}

struct RepeatButton: View {
    let player: Player

    var body: some View {
        Button(action: player.cycleRepeat) {
            ZStack(alignment: .topTrailing) {
                Icon("repeat", size: 20)
                if player.repeatMode == .track {
                    Text("1").font(Theme.tabCurrent).offset(x: 6, y: -6)
                }
            }
            .foregroundStyle(player.repeatMode == .off ? Theme.soft : Theme.focus)
            .frame(width: 48, height: 48)
            .contentShape(Circle())
        }
        .buttonStyle(.wholeLabel)
        .accessibilityLabel("Repeat")
        .accessibilityValue(player.repeatMode == .off ? "Off" : player.repeatMode == .list ? "All" : "This track")
    }
}

struct Seek: View {
    let player: Player
    @State private var dragging: Double?

    var body: some View {
        GeometryReader { geometry in
            let total = max(player.duration, 1)
            let value = dragging ?? player.position
            let fraction = CGFloat(min(max(value / total, 0), 1))
            ZStack(alignment: .leading) {
                Capsule().fill(Theme.rest).frame(height: 4)
                Capsule().fill(Theme.text).frame(width: geometry.size.width * fraction, height: 4)
                Circle().fill(Theme.text).frame(width: 12, height: 12)
                    .offset(x: geometry.size.width * fraction - 6)
            }
            .frame(maxHeight: .infinity)
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { drag in
                    dragging = Double(min(max(drag.location.x / geometry.size.width, 0), 1)) * total
                }
                .onEnded { _ in
                    if let dragging { player.seek(to: dragging) }
                    dragging = nil
                })
        }
        .frame(height: 44)
        .padding(.vertical, -10)
        .accessibilityElement()
        .accessibilityLabel("Seek")
        .accessibilityValue("\(Duration.seconds(player.position).clock) of \(Duration.seconds(player.duration).clock)")
        .accessibilityAdjustableAction { direction in
            let step = direction == .increment ? 5.0 : -5.0
            player.seek(to: min(max(player.position + step, 0), player.duration))
        }
    }
}

struct LyricsPanel: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let player: Player
    let track: Track
    @State private var result: LyricsResult?
    @State private var failed = false
    @State private var failure = "Lyrics didn't load."
    @State private var following = true
    @State private var changing = false

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            switch result {
            case let .some(.lines(lines, provider)):
                let synced = lines.contains { $0.start >= 0 }
                let current = synced ? lines.lastIndex { $0.start <= player.position } ?? 0 : -1
                ScrollViewReader { reader in
                    ZStack(alignment: .bottom) {
                        ScrollView {
                            VStack(alignment: .leading, spacing: 14) {
                                ForEach(Array(lines.enumerated()), id: \.offset) { index, line in
                                    Button {
                                        guard synced else { return }
                                        player.seek(to: line.start)
                                        following = true
                                    } label: {
                                        Text(line.text)
                                            .font(index == current ? Theme.lyricCurrent : Theme.lyric)
                                            .foregroundStyle(index == current ? Theme.text : index < current ? Theme.quiet : Theme.soft)
                                            .multilineTextAlignment(.leading)
                                            .frame(maxWidth: .infinity, alignment: .leading)
                                    }
                                    .buttonStyle(.wholeLabel)
                                    .id(index)
                                }
                            }
                            .padding(.vertical, 40)
                        }
                        .scrollIndicators(.hidden)
                        .simultaneousGesture(DragGesture().onChanged { _ in following = false })
                        if synced, !following {
                            Button {
                                following = true
                                withAnimation(reduceMotion ? nil : .default) { reader.scrollTo(current, anchor: .center) }
                            } label: {
                                HStack(spacing: 8) {
                                    Icon("arrow-up", size: 14)
                                    Text("Back to current line").font(Theme.smallMedium)
                                }
                                .foregroundStyle(Theme.stage)
                                .padding(.horizontal, 18)
                                .frame(minHeight: 44)
                                .background(Capsule().fill(Theme.text))
                                .shadow(color: .black.opacity(0.4), radius: 12, y: 8)
                            }
                            .buttonStyle(.wholeLabel)
                            .padding(.bottom, 8)
                        }
                    }
                    .onChange(of: current) { _, line in
                        guard following, synced else { return }
                        withAnimation(reduceMotion ? nil : .default) { reader.scrollTo(line, anchor: .center) }
                    }
                }
                HStack(spacing: 8) {
                    Text("from \(provider)").font(Theme.caption).foregroundStyle(Theme.soft)
                    Spacer()
                    TextAction(title: "Change lyrics") { changing = true }
                }
            case .some(.none):
                Spacer()
                VStack(alignment: .leading, spacing: 6) {
                    Text("No lyrics for this track").font(Theme.bodyStrong)
                    Text("Lyrics come from a plugin that offers them. None of your plugins has these.")
                        .font(Theme.small)
                        .foregroundStyle(Theme.soft)
                    TextAction(title: "Find lyrics") { changing = true }
                }
                Spacer()
            case nil:
                Spacer()
                if failed {
                    HStack(spacing: 8) {
                        Text(failure).foregroundStyle(Theme.soft)
                        TextAction(title: "Try again") { Task { await load() } }
                    }
                    .font(Theme.small)
                } else {
                    ProgressView().tint(Theme.soft).frame(maxWidth: .infinity)
                }
                Spacer()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .task(id: track.id) { await load() }
        .sheet(isPresented: $changing) { LyricsSheet(track: track) { Task { await load() } } }
    }

    private func load() async {
        guard let api = model.api else { return }
        result = nil
        failed = false
        do {
            do {
                result = try await LyricChoices(api: api).best(track.id, automatic: LyricChoices.automaticEnabled(account: player.account))
            } catch HitoAPI.Problem.refused(404) {
                result = try await Lyrics(api: api).load(track.id)
            }
        } catch {
            failure = PluginTrouble.message(error, otherwise: "Lyrics didn't load.")
            failed = true
            model.handle(error)
        }
    }
}

struct SourcePanel: View {
    @Environment(AppModel.self) private var model
    let player: Player
    let track: Track
    @State private var sources: [PlaybackSource]?
    @State private var failed = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                if let current = sources?.first(where: { $0.id == player.sourceId }) {
                    Text("Playing from").font(Theme.label).foregroundStyle(Theme.soft).padding(.top, 4)
                    HStack(spacing: 12) {
                        Circle().fill(Theme.text).frame(width: 10, height: 10)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(current.label).font(Theme.bodyBold)
                            Text(player.pickedSource ? "Ready · you picked it" : "Ready · picked automatically")
                                .font(Theme.small)
                                .foregroundStyle(Theme.soft)
                        }
                        Spacer(minLength: 0)
                        if player.pickedSource {
                            Button { player.useAutomaticSource() } label: {
                                Text("Automatic")
                                    .font(Theme.smallMedium)
                                    .foregroundStyle(Theme.text)
                                    .padding(.horizontal, 14)
                                    .frame(minHeight: 44)
                                    .overlay(Capsule().strokeBorder(Theme.text.opacity(0.4)))
                            }
                            .buttonStyle(.wholeLabel)
                            .accessibilityLabel("Go back to the automatic source")
                        } else {
                            Text("Current").font(Theme.smallStrong).foregroundStyle(Theme.soft)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 12)
                    .background(RoundedRectangle(cornerRadius: 16).fill(Theme.text.opacity(0.1)))
                }
                let others = (sources ?? []).filter { $0.id != player.sourceId }
                let copyable = sources?.contains(where: { $0.provider != "local" }) ?? false
                if !others.isEmpty || copyable {
                    Text("Other sources for this track").font(Theme.label).foregroundStyle(Theme.soft).padding(.top, 6)
                    if copyable {
                        SavedCopyCard(track: track, fill: Theme.text.opacity(0.06))
                    }
                    ForEach(others) { source in
                        HStack(spacing: 12) {
                            if source.ready {
                                Circle().fill(Theme.text).frame(width: 10, height: 10)
                            } else {
                                Circle().strokeBorder(Theme.warning, lineWidth: 1.5).frame(width: 10, height: 10)
                            }
                            VStack(alignment: .leading, spacing: 0) {
                                Text(source.label).font(Theme.bodyBold)
                                Text(note(source))
                                    .font(Theme.small)
                                    .foregroundStyle(source.ready ? Theme.soft : Theme.warning)
                            }
                            Spacer(minLength: 0)
                            if source.ready {
                                Button { player.play(source: source.id) } label: {
                                    Text("Use")
                                        .font(Theme.smallMedium)
                                        .foregroundStyle(Theme.stage)
                                        .padding(.horizontal, 14)
                                        .frame(minHeight: 44)
                                        .background(Capsule().fill(Theme.text))
                                }
                                .buttonStyle(.wholeLabel)
                                .accessibilityLabel("Use \(source.label)")
                            }
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 12)
                        .background(RoundedRectangle(cornerRadius: 16).fill(Theme.text.opacity(0.06)))
                    }
                }
                if sources == nil {
                    if failed {
                        HStack(spacing: 8) {
                            Text("Sources didn't load.").foregroundStyle(Theme.soft)
                            TextAction(title: "Try again") { Task { await load() } }
                        }
                        .font(Theme.small)
                    } else {
                        ProgressView().tint(Theme.soft).frame(maxWidth: .infinity, minHeight: 60)
                    }
                }
            }
        }
        .scrollIndicators(.hidden)
        .task(id: "\(track.id)-\(player.sourceId ?? "")") { await load() }
    }

    private func note(_ source: PlaybackSource) -> String {
        if source.missingFile { return "No file in your music folders" }
        if !source.ready { return "Not ready yet" }
        return source.bestGuess ? "Ready · best guess" : "Ready"
    }

    private func load() async {
        failed = false
        do {
            sources = try await player.sources()
        } catch {
            failed = true
            model.handle(error)
        }
    }
}

struct QueueSheet: View {
    @Environment(\.dismiss) private var dismiss
    let player: Player
    @State private var showingPlayed = false
    @State private var confirmingClear = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Capsule().fill(Theme.line).frame(width: 40, height: 4).frame(maxWidth: .infinity).accessibilityHidden(true)
            HStack(spacing: 4) {
                Text("Queue").font(Theme.playing).accessibilityAddTraits(.isHeader)
                Spacer()
                if player.queue.hasNext {
                    TextAction(title: "Clear upcoming", inset: 12) { confirmingClear = true }
                }
                IconButton(icon: "close", label: "Close queue", glyph: 20) { dismiss() }
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    if let current = player.current {
                        Text("Now playing · stays when you clear").font(Theme.label).foregroundStyle(Theme.quiet)
                        HStack(spacing: 12) {
                            Cover(path: current.artworkPath, size: 44)
                            VStack(alignment: .leading, spacing: 0) {
                                Text(current.title).font(Theme.bodyStrong).foregroundStyle(Theme.focus).lineLimit(1)
                                Text(current.artist).font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(8)
                        .background(RoundedRectangle(cornerRadius: 10).fill(Theme.raised))
                        .padding(.trailing, 8)
                    }
                    if !player.queue.played.isEmpty {
                        DisclosureGroup(isExpanded: $showingPlayed) {
                            VStack(spacing: 0) {
                                ForEach(player.queue.played) { QueueRow(track: $0, player: player, strong: false, among: [], played: true) }
                            }
                        } label: {
                            Text("Played (\(player.queue.played.count))").font(Theme.label).foregroundStyle(Theme.quiet)
                        }
                        .tint(Theme.quiet)
                        .padding(.top, 4)
                        .padding(.trailing, 8)
                    }
                    if !player.queue.queued.isEmpty {
                        Text("Queued by you · plays first").font(Theme.label).foregroundStyle(Theme.quiet).padding(.top, 4)
                        VStack(spacing: 0) {
                            ForEach(player.queue.queued) { QueueRow(track: $0, player: player, strong: true, among: player.queue.queued) }
                        }
                    }
                    if !player.queue.upNext.isEmpty {
                        Text("Next from \(player.queue.context ?? "this list")").font(Theme.label).foregroundStyle(Theme.quiet).padding(.top, 4)
                        VStack(spacing: 0) {
                            ForEach(player.queue.upNext) { QueueRow(track: $0, player: player, strong: $0.id == player.queue.upNext.first?.id, among: player.queue.upNext) }
                        }
                    }
                    if !player.queue.hasNext {
                        Text("Nothing is queued after this track.").font(Theme.small).foregroundStyle(Theme.soft).padding(.top, 8)
                    }
                }
            }
            .scrollIndicators(.hidden)
            if let removed = player.removed {
                HStack {
                    Text("Removed \(removed.track.title) from the queue").font(Theme.small).lineLimit(2)
                    Spacer(minLength: 8)
                    TextAction(title: "Undo", inset: 14) { player.undoRemove() }
                }
                .padding(.leading, 14)
                .padding(.trailing, 6)
                .padding(.vertical, 6)
                .background(RoundedRectangle(cornerRadius: 10).fill(Theme.menu))
                .padding(.trailing, 8)
            }
            Text("Tap a track to play it. Tracks without a source are looked up when they come up.").font(Theme.small).foregroundStyle(Theme.quiet).padding(.trailing, 8)
        }
        .padding(EdgeInsets(top: 10, leading: 16, bottom: 24, trailing: 8))
        .background(Theme.field.ignoresSafeArea())
        .foregroundStyle(Theme.text)
        .confirmationDialog("Clear the queue?", isPresented: $confirmingClear, titleVisibility: .visible) {
            Button("Clear upcoming", role: .destructive) { player.clearUpcoming() }
        } message: {
            Text("The track playing now keeps playing. Everything after it is removed from the queue.")
        }
        .presentationDetents([.fraction(0.9)])
        .presentationCornerRadius(24)
    }
}

struct QueueRow: View {
    let track: Track
    let player: Player
    let strong: Bool
    let among: [Track]
    var played = false

    var body: some View {
        if played {
            row
        } else {
            row.contextMenu {
                QueueMenu(track: track, player: player, among: among)
            } preview: {
                ItemPreview(path: track.artworkPath, title: track.title, detail: track.artist)
            }
        }
    }

    private var row: some View {
        HStack(spacing: 12) {
            Button { player.jump(to: track) } label: {
                HStack(spacing: 12) {
                    Cover(path: track.artworkPath, size: 44)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(track.title).font(strong ? Theme.bodyStrong : Theme.body).foregroundStyle(played ? Theme.soft : Theme.text).lineLimit(1)
                        Text(track.artist).font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.wholeLabel)
            .accessibilityLabel("Play \(track.title), \(track.artist)")
            if !played {
                Menu { QueueMenu(track: track, player: player, among: among) } label: {
                    Icon("more-vertical").foregroundStyle(Theme.quiet).frame(width: 44, height: 44).contentShape(Circle())
                }
                .accessibilityLabel("Actions for \(track.title): move up, move down, remove")
            }
        }
        .frame(minHeight: 60)
    }
}
