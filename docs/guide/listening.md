# Listening

This page covers playing music in the browser: the player, the queue, Now playing, downloads and Discover. To add music first, see [Library](library.md). To add sources, lyrics and more, see [Plugins](plugins.md).

## Play a list

Every list of tracks has **Play** and **Shuffle** buttons. This works on Tracks, Liked tracks, albums, artists, playlists and search results.

- **Play** queues the whole list, not only the rows you can see. The first tracks start at once and the rest load behind them.
- Click a row to play from that row to the end of the list.
- **Shuffle** plays the whole list in random order.

A queue holds up to 100,000 tracks. If a list is longer, Hito stops there and tells you.

## Use the player controls

The player sits at the bottom of every page. It has play and pause, previous, next, a seek bar, volume and mute.

- **Shuffle** turns random order on or off for the current queue. Songs you already heard in this queue stay out of the mix.
- **Repeat** steps through three modes: off, repeat the whole queue, and repeat one track. A small 1 marks repeat one.
- **Open now playing** shows the large player.
- **Open queue** shows the queue.

## Add tracks to the queue

Open the menu on any track row. On a phone, press and hold the row.

- **Play next** puts the track right after the one playing. It appears under "Queued by you · plays first".
- **Add to queue** puts the track at the end.

If nothing is playing, both start the track straight away.

## Reorder the queue

Open the queue with **Open queue** or the Q key. It shows **Now playing**, then the tracks you already heard under **Played**, then **Up next**.

- Drag a row by its handle to move it.
- Or open the row menu and choose **Move up** or **Move down**.
- From the keyboard, focus a row and press Alt with the up or down arrow. On a Mac, use Option.

Moving tracks never restarts the track that is playing.

## Remove tracks or clear the queue

- To remove one track, open its row menu and choose **Remove**.
- To empty the queue, select **Clear**, then **Clear queue** to confirm.

Clearing stops playback and empties the queue on this device. Your library and playlists do not change.

## Open Now playing

Select **Open now playing** in the player, or press N. On a phone, Now playing has three panels: **Lyrics**, **Up next** and **Source**. On a larger screen they sit side by side.

### Go to the artist or album

From the player you can open the playing track's artist or album. Now playing closes first.

- Select the title in Now playing or in the player to open the album. In the browser, a track with no album in your library opens its track page instead.
- Select the artist name to open the artist. When a track credits several artists, each name opens its own artist.
- The menu in the player and in Now playing has **Go to artist** and **Go to album**. With several artists, **Go to artist** lists them.
- In the iPhone app, select the "Playing from" line to open the playlist the queue started from, or the album. Press and hold the mini player for **Go to artist** and **Go to album**; a tap still opens Now playing.

A track from a music service that has no artist in your library opens the artist's discography when Hito has matched one. When there is no artist or album to open, the menu leaves that option out. In the browser, the artist name then searches your library for it.

### Read lyrics

Lyrics need a lyrics plugin, such as LRCLIB. Without one, the panel shows "No lyrics plugin" and a link to connect one. See [Plugins](plugins.md).

- By default Hito looks up lyrics only when you select **Load lyrics**. To look them up for every track, turn on **Load lyrics automatically** in **Settings → Privacy & lock**.
- Synced lyrics follow the song. The current line is highlighted. Select any line to jump to that point in the song.
- If you scroll by hand, following pauses. Select **Back to current line** to resume.
- Lyrics without timing show as plain text, marked "Not synced".
- If you have more than one lyrics plugin, select **Choose another provider** to compare.
- If none are found, select **Look up again**, or **Find lyrics** to search on the track's page.

### See and change the source

The **Source** panel shows where the current track is playing from: a music folder, a saved copy or a music service.

- **Change source** opens the track's page, where you can pick another source for this track. A source you choose for one track always wins over your general order.
- **Download** opens the track's page to save a copy. See below.

### Change the speed

**Speed** in the Source panel, and the speed menu in the player, change playback speed from 0.5× to 2×.

## Choose the streaming quality

Open **Settings → Playback** and pick a **Streaming quality**:

- **Original** plays the file as it is. This is the default.
- **High · AAC 256 kbit/s** converts the audio to AAC at 256 kbit/s.
- **Data saver · AAC 128 kbit/s** converts it at 128 kbit/s.

The choice applies when the next track opens. Hito converts the files on your server: tracks in your music folders and saved copies. A file that is already at or below the chosen bitrate, such as a 96 kbit/s MP3 on Data saver, plays as it is. Tracks from a music service keep the quality the service sends.

The browser keeps the choice for that browser only. The iPhone app keeps it for each account on that phone, and shows "This track plays at original quality" when a track can't be converted. The desktop app's own library doesn't offer this setting.

## Understand Ready and No source

Each track shows whether Hito can play it now.

- **Ready · Local** means the audio is in one of your music folders.
- **Ready · from YouTube**, or another service name, means a connected plugin can play it.
- **Ready · from your services** means a connected service can play it, but Hito has not checked which one yet.
- **No source** means Hito has no playable audio for this track yet. Playlists copied from other services often start this way while Hito finds sources. A playlist counts these tracks as not ready.

The queue skips tracks without a source. In the iPhone app, Hito checks early in each track that the next one has audio, and searches if it doesn't. It opens the next track about 30 seconds before the current one ends. If it finds no audio then, it looks once more, then gets the track after it ready, so the queue moves straight on with "*track* has no source that plays right now." A track you choose yourself, with Next or a tap, is still searched for. To find a source, open the row menu and choose **Find audio**. If a track has a source but plays the wrong audio, the same menu item reads **Fix source**.

## When a source fails

A track can have several sources. Hito tries them in your source order, set in Settings, Playback, **Source order**. Local files and saved copies come first unless you move them.

If a source fails to open, Hito moves to the next ready source. When a service is briefly unavailable, Hito looks for audio for the track again, up to three tries within about 15 seconds, before it skips the track. A service that refuses the request is not tried again. In the browser you may then see "An audio service is unavailable. Select the track again to retry."

To stop after the first failure instead, turn off **Try the next source if one fails** in the same settings.

In the browser, the web app and the iPhone app, when a playing track stops receiving audio, Hito shows **Buffering…** and the lock screen clock stops. After 15 seconds, Hito reopens the track where it stopped. If that doesn't help, it moves to the next source, then to the next track. If your server can't be reached, Hito keeps trying for about two minutes, then pauses with "Hito can't reach your server. Press play to try again." Play picks up where the track stopped.

While you're not listening, Hito also prepares your library in the background. One track at a time, it finds audio for tracks that have none, and checks links that services let expire. It applies only a match it is sure of, and it never changes a source you chose. It waits at least two minutes between requests to a service, and it stops while the account is playing. In the desktop app it also waits while the computer runs on battery or uses a metered network, such as a phone hotspot or macOS Low Data Mode, and carries on once both clear. To turn this off, open Settings, Playback, **Background preparation** and turn off **Prepare sources in the background**. A track it isn't sure of keeps waiting for you; there is no review list for those yet.

## Download a single track

A track that plays from a music service can be saved as a copy on your Hito server.

1. Open the track's page and go to its **Sources** tab. **Download** in Now playing takes you there too.
2. Select **Download**. The page shows progress, then **Saved on this server**.

A saved copy plays without contacting the music service. It lives on the server, so the browser still needs a connection to it. In the desktop app's own library, the copy is kept on this computer and the page says **Saved on this device**. To delete it, select **Remove download**.

If the server runs out of disk space, the page says so and Hito tries again later. If a download fails, remove it and select **Download** again.

## Keep played tracks

A track from a music service starts at once when Hito already has a copy of it. **Keep played tracks** is on by default. While it is on, Hito saves a private copy of a service track after you play it to the end. In the browser and the web app, it also saves the next two tracks in your queue while the current one plays, so the next track doesn't wait for the service.

- The copies belong to your account. Other accounts, including the administrator, can't see or play them.
- Tracks in your music folders are never copied, because they are already on the server. Neither are tracks from a plugin that allows playback only.
- The copies stay within the space your administrator sets for your account, 5 GiB unless they change it. When it is full, Hito removes the copies you play least. The track playing now and the next ones are never removed. A removed copy plays from its service again and is saved again the next time you play it to the end.
- **Settings → Playback → Keep played tracks** shows the space your copies use, for example "1.2 GiB of 5 GiB".

To turn it off, open **Settings → Playback** and turn off **Keep played tracks**. Hito removes your automatic copies right away. It never removes Downloads, downloaded playlists, saved podcast episodes or audiobook chapters, or the files in your music folders. Your library, likes, history and listening progress stay as they are.

The desktop app's own library saves a copy after a full play, but not the next tracks ahead. Its player already prepares the next track.

## Use the keyboard and media keys

Press ? to see every shortcut. The main ones:

- Space plays or pauses.
- Shift with the right or left arrow goes to the next or previous track.
- M mutes, L likes the current track, Q opens the queue and N opens Now playing.
- G then H, L or P goes to Home, Library or Plugins.

Single-key shortcuts pause while you type in a field. You can turn them off in the shortcuts list.

Hito also shares the current track with the browser. Media keys, the system media panel and lock-screen controls show the title, artist and cover, and can play, pause, seek and skip. How much of this appears depends on your browser and device.

## Find music in Discover

Open **Discover** from the sidebar.

- **Start radio** builds a radio from an artist in your library. It starts with that artist's tracks. With a similar-artists plugin such as ListenBrainz connected, it mixes in nearby artists you also have. A radio adds nothing to your library.
- **Genres you own** lists the genres in your library. They come from your file tags, and from MusicBrainz for imported music. Select one to see its albums and tracks.
- **Search music** searches a connected music service outside your library. From the results you can play a track, queue it or add it to your library.

For podcasts and audiobooks, see [Podcasts and audiobooks](podcasts-and-audiobooks.md). For the desktop app and installing Hito on a phone, see [Apps](apps.md).
