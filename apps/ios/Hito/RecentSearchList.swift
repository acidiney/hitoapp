import HitoKit
import SwiftUI

@MainActor @Observable final class RecentPlay {
    private(set) var starting: String?
    var problem: String?

    func start(_ item: RecentSearches.Item, with model: AppModel) {
        guard let api = model.api, let player = model.player, starting != item.id else { return }
        starting = item.id
        problem = nil
        Task {
            defer { if starting == item.id { starting = nil } }
            do {
                let found = try await Library(api: api).lookup([item.target]).first
                guard starting == item.id, model.player === player else { return }
                guard let track = found else {
                    model.forget(item)
                    problem = "“\(item.title)” is no longer in your library."
                    return
                }
                player.playFromSearch(track, among: [track])
            } catch {
                if starting == item.id { problem = "“\(item.title)” couldn't be played. Try again." }
                model.handle(error)
            }
        }
    }
}

struct RecentSearchList: View {
    @Environment(AppModel.self) private var model
    let play: RecentPlay
    let open: (PlayerRoute) -> Void

    var body: some View {
        if let problem = play.problem {
            Text(problem).font(Theme.small).foregroundStyle(Theme.alert)
        }
        if model.recentSearches.items.isEmpty {
            VStack(alignment: .leading, spacing: 6) {
                Text("Search your library and connected services").font(Theme.bodyStrong)
                Text("Find an artist, album or track.").font(Theme.small).foregroundStyle(Theme.soft)
            }
        } else {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    Text("Recent searches").font(Theme.heading).accessibilityAddTraits(.isHeader)
                    Spacer(minLength: 8)
                    TextAction(title: "Clear all") { model.forgetSearches() }
                }
                .padding(.trailing, 8)
                ForEach(model.recentSearches.items) { item in
                    HStack(spacing: 0) {
                        Button { choose(item) } label: { row(item) }
                            .buttonStyle(.wholeLabel)
                            .accessibilityHint(item.kind == .track ? "Plays this track" : "Opens this \(item.kind.rawValue)")
                        IconButton(icon: "close", label: "Remove \(item.title) from recent searches", color: Theme.quiet) { model.forget(item) }
                    }
                }
            }
            .padding(.trailing, -8)
        }
    }

    private func choose(_ item: RecentSearches.Item) {
        guard let route = item.route else { return play.start(item, with: model) }
        model.remember(item)
        open(route)
    }

    private func row(_ item: RecentSearches.Item) -> some View {
        let isCurrent = item.kind == .track && model.player?.current?.id == item.target
        return HStack(spacing: 12) {
            if let path = item.artworkPath {
                Cover(path: path, size: 44)
            } else {
                ZStack { Theme.tile; Icon("person", size: 20).foregroundStyle(Theme.coverMark) }
                    .frame(width: 44, height: 44)
                    .clipShape(Circle())
            }
            VStack(alignment: .leading, spacing: 0) {
                Text(item.title).foregroundStyle(isCurrent ? Theme.focus : Theme.text).lineLimit(1)
                Text(item.detail).font(Theme.small).foregroundStyle(Theme.quiet).lineLimit(1)
            }
            Spacer(minLength: 8)
            if play.starting == item.id { ProgressView().tint(Theme.soft) }
        }
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }
}
