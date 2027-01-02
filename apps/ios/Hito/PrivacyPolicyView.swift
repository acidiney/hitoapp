import SwiftUI

struct PrivacyPolicyView: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    Text("Privacy policy").font(Theme.title).tracking(Theme.titleTracking)
                    Text("Hito is a self-hosted music player. The iOS app connects to the server address you provide. The person or organization operating that server controls its data, access, backups and retention. Your server may also send requests to other services described below. Each service operator handles the requests it receives.")
                    section("Information on your server", "Your server processes account details, libraries, playlists, likes, listening history, playback progress, settings and other information needed for features you use. It may also store profile details, plugin credentials and copies of tracks. The server operator decides how the server is hosted, who can access it, how long data is kept and how backups are removed.")
                    section("Information on your device", "The app stores the server address, session information, playback state, app preferences and any music you download on your device. Downloads are left out of device backups, belong to the account that made them and stay after you sign out until you remove them, forget the server or account, or delete the account. The app also keeps a list of the tracks, albums and artists you open from Search, until you clear it, forget the server or account, or delete the account. Sign out removes the active session. Removing the app may remove its local data under iOS behavior. The app does not access your contacts or location. If you choose a profile photo, iOS presents its photo picker and the selected image is sent to your server.")
                    section("Plugins and service requests", "Plugins are separate services connected by your server. When a feature uses a plugin, your server sends it the request needed for that feature, such as a search, playback request, playlist action or metadata lookup. The plugin operator receives those requests and handles them under their own practices. Your administrator chooses which plugins to offer, and you choose which to connect and which capabilities to allow.")
                    section("Metadata, artwork and search", "For accounts without saved preferences, automatic artist lookup and artwork lookup are on by default. In Privacy & lock, the iOS app lets you turn off automatic artist lookup and album artwork lookup. Automatic artist lookup may send recording identifiers, artist links and sometimes artist names from your server to MusicBrainz. If you search for an artist yourself, the text you enter is sent from your server to the selected metadata provider. Album cover requests use MusicBrainz identifiers with the Cover Art Archive. Artist photo requests send a MusicBrainz artist identifier to MusicBrainz, a Wikidata entity identifier to Wikidata and a Commons filename to Wikimedia Commons. These services receive requests from your server and are operated separately from your Hito server.")
                    Text("Automatic service search is on by default for accounts without saved preferences. In Privacy & lock, the iOS app shows Search connected services when the server returns this setting. Older servers that omit it do not show the switch. When enabled, the text you type in Search is sent from your server to every connected plugin that can search, as you type. In iOS Search you can turn a plugin off for that search. The same setting allows the server to search for album track audio, which can send the track title, credited artist, duration and album name to connected audio plugins. It also allows the server to look for similar songs when your library has few, which can send artist or genre names to those plugins. The web client has the same setting in Settings > Privacy. Turning it off controls automatic searches. With it off, nothing you type in iOS Search goes to a plugin until you turn that plugin on there.")
                    Text("When you subscribe to a podcast, your server fetches the publisher's feed. The feed publisher receives requests from the server hosting your Hito service.")
                    section("Community services", "A server operator can configure a separate community service. If an account enables Use community source rankings in a client that provides that setting, the server sends public provider and recording identifiers to the configured service when it requests source rankings. The iOS app does not provide this setting. Some clients also offer an opt-in to report successful plays. When enabled and supported by the server, reports send public provider and recording identifiers with a pseudonymous reporter credential to the configured community service. The iOS app does not provide this setting. The community service operator receives these requests and controls its own data handling. Deleting your Hito account does not retract contributions the community service has already accepted.")
                    section("Retention and deletion", "You can delete listening history from Privacy & lock settings. If your server and app version provide Profile > Delete my account, you can delete your account after confirming your username and password. Deletion removes account records from the active server database and revokes its sessions. Saved copy files are queued for cleanup and may take time to be removed. An administrator can confirm deletion even when they are the last administrator. The server remains configured with public setup closed. Shared music and other accounts remain. Only the machine owner can restore an administrator using local recovery tools. Older server versions may not support account self-deletion. Signing out alone does not delete server data. The server operator controls backups and when expired backups are removed.")
                    section("Advertising and tracking", "The Hito iOS app does not include advertising or use data for cross-app tracking.")
                    section("Contact", "For private questions or requests about data on your server, contact its operator. Do not post passwords, session details, private URLs, account information or other sensitive material in public issues. For non-sensitive app reports or feedback, use this public issues page.")
                    if let issuesURL = URL(string: "https://github.com/acidiney/hitoapp/issues") {
                        SwiftUI.Link("Hito project issues", destination: issuesURL)
                            .font(Theme.smallStrong)
                            .foregroundStyle(Theme.focus)
                            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                            .contentShape(Rectangle())
                    }
                    Text("This policy may be updated when the app or its data practices change.")
                        .font(Theme.small).foregroundStyle(Theme.quiet)
                }
                .font(Theme.body)
                .foregroundStyle(Theme.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(20)
            }
            .background(Theme.ground.ignoresSafeArea())
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }.foregroundStyle(Theme.focus)
                }
            }
            .toolbarBackground(Theme.ground, for: .navigationBar)
        }
        .presentationDragIndicator(.visible)
    }

    private func section(_ title: String, _ detail: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(Theme.bodyStrong)
            Text(detail).font(Theme.small).foregroundStyle(Theme.soft)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
