# iOS app

The iOS app lives in `apps/ios`. It's a SwiftUI app that connects to a Hito server. It doesn't keep a library on the phone.

What it does today:

- Opens with a server-only welcome and one **Connect to a server** action. With no `http://` or `https://` typed, it tries `https` first, and `http` only when nothing answers there. A typed scheme is used exactly as typed. The welcome also opens the privacy policy in the app.
- Shows **This connection is not encrypted** once per `http` server, before any password field.
- Asks to **Set up Hito** when the server has no accounts, and otherwise to **Sign in**.
- Keeps the session token in the Keychain and sends it as `Authorization: Bearer`. The server address and the last five servers are kept on the device.
- Shows **Can't reach your server** when the saved server doesn't answer at launch, and tries again every ten seconds.
- After **Sign out**, shows **Welcome back** with the remembered account. **Use another account** and **Forget me on this device** are on the same screen.
- On servers that support self-deletion, **Settings → Profile → Delete my account** asks for the current password and username. It removes the account's private server data and signs this device out. Music files remain untouched. A last administrator can confirm deletion in the app. The server remains configured with setup closed, and only its machine owner can restore an administrator through the local recovery command. Other accounts and shared music remain. Older servers may reject the confirmation field. If the server's response is lost, the app asks the person to sign in again to check the outcome.
- When the account has a PIN, shows **Locked** once the server's idle time has passed, and asks for the PIN.

- Once signed in, shows **Home**, **Search**, **Discover**, **Library** and **Plugins**. Home ends with **Your artists**, the first 20 library artists. Discover has artist radio and **Genres you own**, each opening a genre page. Library has tracks (with a sort sheet), albums, artists, playlists, podcasts and audiobooks. There are album and playlist pages, a mini player, **Now playing** with lyrics and the source list, and the queue. Dragging Now playing down closes it to the mini player. Swiping its artwork left plays the next track, and swiping right plays the previous one or starts the track again, as **Previous** does. Its title, artist and "Playing from" line open the album, the artist or the playlist, and its menu and a long press on the mini player offer **Go to artist** and **Go to album**. Likes sync to the server.
- Search can also ask one connected plugin that offers search, and adds or plays its results.
- **Plugins** shows what your plugins power and your connections. A plugin's page checks its connection, asks before accepting new permissions and disconnects it. Connecting a plugin happens in the app. A plugin with **Account sign-in** opens the provider in an in-app sheet and finishes through the native sign-in flow in [the API](api.md#plugin-sign-in-from-a-native-app); a server too old for that flow gets **Connect on the web**.
- **Settings**, from the account button on Home, has Profile (photo, name, password and devices), Privacy & lock, Music, Playback (source order, **Streaming quality** and lyrics) and About. Administrators also get Accounts, and manage folders in Music. **Streaming quality** is kept per account on the device.
- Plays through the server's playback lease: it asks for the recording's sources in the listener's order, leases the first ready one and moves on to the next when one fails. Once a track has played for 15 seconds, it looks for a source for the next one if the server has none ready, without taking a lease. About 30 seconds before a direct next track, it leases and inserts that track into the native player's queue, using the account's selected stream quality when the server confirms it. If the quality check cannot confirm a conversion, original audio is staged. A server that doesn't answer is asked again up to three times, and a staged item that fails is replaced from another source. Other authorization or lease errors cancel staging and leave the regular source and retry path in charge. A search still running when the track ends is joined, not started again. At the end, it advances the Hito queue only if the staged item still belongs after the same current item. Queue edits, seeks, source changes and quality changes invalidate the staged item; a seek keeps its lease for the same next track. Each run of the app tags its leases. On the next start the app returns the leases an earlier run left behind, and a lease request whose answer was lost is sent again with the same request identity, so it can't take a second lease. AVPlayer sends a per-asset `hito_session` cookie scoped to the exact server origin, port and lease audio path; it uses the cookie API without a global cookie or a bearer header on the asset. Audio keeps playing with the screen locked. The app publishes the track to iOS Now Playing for the lock screen and headphones; those controls are still awaiting device qualification. A stream that stops sending audio shows **Buffering…**, is reopened after 15 seconds, then falls through to the next source. When the server itself can't be reached, the app pauses after about two minutes with "Hito can't reach your server. Press play to try again."
- The app publishes the current track to iOS Now Playing. Actual playback and transport controls from the physical lock screen or headphones are still pending device qualification.
- Tells the server the playing track and the next two in play order whenever they change, and that nothing is playing when it stops, so the server can save automatic copies ahead of time. A failed or rate-limited announcement never affects playback. **Keep played tracks**, with the space used, is in Settings › Playback › Played tracks on servers that offer it.

[The tracking issue](https://github.com/acidiney/hitoapp/issues/187) lists what the app still lacks.

## Build and test

iOS can't build in Docker, so this part runs on a Mac with Xcode.

```sh
(cd apps/ios/HitoKit && swift test)
xcodebuild -project apps/ios/Hito.xcodeproj -scheme Hito -destination 'platform=iOS Simulator,name=iPhone 18 Pro' build
```

`HitoKit` holds the address, connection and account rules, and its tests use a fake server at the URL loading boundary. To try the app against a real server, run an isolated test server on a local port and connect the simulator to `localhost:<port>`. Never use your own server or library for this.
