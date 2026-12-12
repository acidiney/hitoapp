import SwiftUI

struct PrivacyPolicyView: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    Text("Privacy policy").font(Theme.title).tracking(Theme.titleTracking)
                    Text("Hito is a self-hosted music player. The person or organization operating your Hito server controls that server and its data. This policy describes the Hito iOS app; the operator may have additional policies for their service.")
                    section("Information handled by your server", "When you sign in and use Hito, the server processes your account details, library, playlists, likes, listening history, playback progress, settings and other actions needed to provide the features you use. Your server may also store profile details and credentials for plugins you choose to connect. The server operator controls hosting, access, backups and retention. Hito does not send this information to a central Hito service.")
                    section("Your device", "The app stores connection and session information, playback preferences and other app settings on your device so it can connect and work. Sign out removes the active local session. Removing the app may remove local app data according to iOS behavior. The app does not access your contacts or location. If you choose a profile photo, iOS presents the photo picker and the selected image is sent to your server.")
                    section("Plugins and external services", "Plugins are separate services connected by your server. When a feature uses a plugin, relevant requests such as searches, playback requests, playlist actions or metadata lookups are sent through your server to that plugin. The plugin operator may receive information in those requests and handles it under their own policy. You and your server administrator choose which plugins to connect and which capabilities to allow.")
                    section("Optional lookups", "If enabled in Privacy & lock settings, artist lookup can send recording identifiers, artist links and sometimes artist names to MusicBrainz. Album cover lookup can send a MusicBrainz identifier to the configured artwork service. You can turn these lookups off in settings.")
                    section("Retention and deletion", "You can delete listening history from Privacy & lock settings. If your server and app version provide Profile > Delete my account, you can delete your account there after confirming your username and password. Deletion removes the account's data from the active server database and signs out its sessions. Saved copy files are queued for cleanup and may take time to be removed. The last administrator cannot delete their account. Older server versions may not support account self-deletion. Signing out alone does not delete server data. The server operator controls backups and when expired backups are removed.")
                    section("Sharing", "Hito does not include advertising or cross-app tracking. Your data may be disclosed to the server operator and to plugins or external services involved in features you enable, as described above. Account deletion removes the account's records from the active database. Saved copy files are queued for cleanup, while the operator's backups may retain data until those backups expire. The server operator may also be subject to their own legal obligations.")
                    section("Contact", "For questions or requests about information stored by your Hito server, contact its operator. For questions about the Hito app, use the contact channel on the Hito project repository.")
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
