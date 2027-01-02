package app.hito.android.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.hito.android.ui.components.TextAction
import app.hito.android.ui.theme.HitoColors
import app.hito.android.ui.theme.HitoTypography

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyPolicyScreen(onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val uriHandler = LocalUriHandler.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HitoColors.Ground,
        contentColor = HitoColors.Text
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(HitoColors.Ground)
                .systemBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextAction(title = "Done", horizontalPadding = 8.dp, onClick = onDismiss)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                Text(
                    text = "Privacy policy",
                    style = HitoTypography.title,
                    color = HitoColors.Text,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Hito is a self-hosted music player. The Android app connects to the server address you provide. The person or organization operating that server controls its data, access, backups and retention. Your server may also send requests to other services described below. Each service operator handles the requests it receives.",
                    style = HitoTypography.body,
                    color = HitoColors.Text
                )
                PolicySection(
                    title = "Information on your server",
                    detail = "Your server processes account details, libraries, playlists, likes, listening history, playback progress, settings and other information needed for features you use. It may also store profile details, plugin credentials and copies of tracks. The server operator decides how the server is hosted, who can access it, how long data is kept and how backups are removed."
                )
                PolicySection(
                    title = "Information on your device",
                    detail = "The app stores the server address, session information, playback state, app preferences and any music you download on your device. Downloads are left out of device backups, belong to the account that made them and stay after you sign out until you remove them, forget the server or account, or delete the account. The app also keeps a list of the tracks, albums and artists you open from Search, until you clear it, forget the server or account, or delete the account. Sign out removes the active session. Removing the app removes its local data under Android behavior. The app does not access your contacts or location. If you choose a profile photo, Android presents its photo picker and the selected image is sent to your server."
                )
                PolicySection(
                    title = "Plugins and service requests",
                    detail = "Plugins are separate services connected by your server. When a feature uses a plugin, your server sends it the request needed for that feature, such as a search, playback request, playlist action or metadata lookup. The plugin operator receives those requests and handles them under their own practices. Your administrator chooses which plugins to offer, and you choose which to connect and which capabilities to allow."
                )
                PolicySection(
                    title = "Metadata, artwork and search",
                    detail = "For accounts without saved preferences, automatic artist lookup and artwork lookup are on by default. In Privacy & lock, the Android app lets you turn off automatic artist lookup and album artwork lookup. Automatic artist lookup may send recording identifiers, artist links and sometimes artist names from your server to MusicBrainz. If you search for an artist yourself, the text you enter is sent from your server to the selected metadata provider. Album cover requests use MusicBrainz identifiers with the Cover Art Archive. Artist photo requests send a MusicBrainz artist identifier to MusicBrainz, a Wikidata entity identifier to Wikidata and a Commons filename to Wikimedia Commons. These services receive requests from your server and are operated separately from your Hito server."
                )
                Text(
                    text = "Automatic service search is on by default for accounts without saved preferences. In Privacy & lock, the Android app shows Search connected services when the server returns this setting. Older servers that omit it do not show the switch. When enabled, the text you type in Search is sent from your server to every connected plugin that can search, as you type. In Android Search you can turn a plugin off for that search. The same setting allows the server to search for album track audio, which can send the track title, credited artist, duration and album name to connected audio plugins. It also allows the server to look for similar songs when your library has few, which can send artist or genre names to those plugins. The web client has the same setting in Settings > Privacy. Turning it off controls automatic searches. With it off, nothing you type in Android Search goes to a plugin until you turn that plugin on there.",
                    style = HitoTypography.body,
                    color = HitoColors.Text
                )
                Text(
                    text = "When you subscribe to a podcast, your server fetches the publisher's feed. The feed publisher receives requests from the server hosting your Hito service.",
                    style = HitoTypography.body,
                    color = HitoColors.Text
                )
                PolicySection(
                    title = "Community services",
                    detail = "A server operator can configure a separate community service. If an account enables Use community source rankings in a client that provides that setting, the server sends public provider and recording identifiers to the configured service when it requests source rankings. The Android app does not provide this setting. Some clients also offer an opt-in to report successful plays. When enabled and supported by the server, reports send public provider and recording identifiers with a pseudonymous reporter credential to the configured community service. The Android app does not provide this setting. The community service operator receives these requests and controls its own data handling. Deleting your Hito account does not retract contributions the community service has already accepted."
                )
                PolicySection(
                    title = "Retention and deletion",
                    detail = "You can delete listening history from Privacy & lock settings. If your server and app version provide Profile > Delete my account, you can delete your account after confirming your username and password. Deletion removes account records from the active server database and revokes its sessions. Saved copy files are queued for cleanup and may take time to be removed. An administrator cannot delete their account while they are the last administrator. Older server versions may not support account self-deletion. Signing out alone does not delete server data. The server operator controls backups and when expired backups are removed."
                )
                PolicySection(
                    title = "Advertising and tracking",
                    detail = "The Hito Android app does not include advertising or use data for cross-app tracking."
                )
                PolicySection(
                    title = "Contact",
                    detail = "For private questions or requests about data on your server, contact its operator. Do not post passwords, session details, private URLs, account information or other sensitive material in public issues. For non-sensitive app reports or feedback, use this public issues page."
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .clickable(role = Role.Button) {
                            runCatching {
                                uriHandler.openUri("https://github.com/acidiney/hitoapp/issues")
                            }
                        },
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = "Hito project issues",
                        style = HitoTypography.smallStrong,
                        color = HitoColors.Focus
                    )
                }
                Text(
                    text = "This policy may be updated when the app or its data practices change.",
                    style = HitoTypography.small,
                    color = HitoColors.Quiet
                )
            }
        }
    }
}

@Composable
private fun PolicySection(title: String, detail: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = HitoTypography.bodyStrong,
            color = HitoColors.Text
        )
        Text(
            text = detail,
            style = HitoTypography.small,
            color = HitoColors.Soft
        )
    }
}
