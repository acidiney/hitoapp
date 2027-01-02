# Your library

Your library is the music Hito knows about: files from music folders and tracks you saved through plugins. This page covers folders, browsing, search, editing track details and how Hito works out who the artists are.

## Add a music folder

Only the administrator can add folders. If you are a member and see no music, ask your administrator for access to a library.

1. Open **Settings → Music**.
2. Under **Music folders**, select **Add folder**.
3. Browse to a folder and select **Use this folder**.

The folder browser shows only locations that were shared with the server during setup. To add a folder on another drive, run the setup launcher again on the server computer and share that location. Then add it here. See [self-hosting](../self-hosting/README.md).

In the desktop app, **Choose folder…** opens your computer's own folder chooser. The desktop app may also offer "Add your Music folder?". Select **Use Music folder** to add it, or **Not now** to skip.

## Your files stay as they are

Folders are read-only. Hito reads the audio and its tags. It never moves, renames or retags your files. Edits you make in Hito stay in Hito.

## Scan a folder

Hito scans a folder as soon as you add it. It also watches connected folders and scans again when audio files are added, removed or changed.

To scan by hand, open **Settings → Music**. Select **Scan** next to a folder, or **Scan all** to scan every folder. A scan by hand reads every file again, so it takes longer than an automatic one. It finds new files, changed tags and files that can no longer be read.

Each folder shows its state:

- "Waiting to scan" or "Scanning · 120 files read" while it works.
- "Unavailable. Check that the drive is connected." when the drive is missing.
- "Scan failed. Check the folder and try again." when the scan could not finish.

## Remove a music folder

1. Open **Settings → Music**.
2. Open the menu next to the folder and select **Remove folder…**.
3. Select **Remove folder**.

Your files stay on disk. Playlists, likes and library records are kept. Music that exists only in that folder becomes unavailable.

Tracks whose files disappear are kept for 30 days, then removed. Tracks in someone's playlists, likes or downloads are kept. The administrator can clear them sooner. See [administration](administration.md#clear-out-missing-tracks).

## Browse your music

Open **Library** in the sidebar. The tabs across the top are **Tracks**, **Albums**, **Artists**, **Playlists**, **Podcasts**, **Audiobooks** and **History**. **Liked tracks** is in the sidebar.

Albums and artists come from the tags in your files and from tracks you saved through plugins.

To browse by genre, open **Discover**. **Genres you own** lists the busiest genres in your library. Genres come from your file tags. Tracks without a genre tag can get one from MusicBrainz when automatic artist lookups are on.

## Add a whole album

An album page shows the full edition: tracks you own, and tracks you don't. If you own none of them, select **Add album**. If you own some, select **Add the other N**. On a phone, both are in the **More actions** menu.

Every missing track joins your library at once, filed under that album, even before Hito has found audio for it. Hito looks for audio when you play a track, or in the background if **Prepare sources in the background** is on.

Right after adding, **Undo** takes the tracks out again. A track you have already liked, put in a playlist, played, or that has audio, stays in your library, and Hito tells you how many it kept.

## Search

Open **Search** in the sidebar and start typing. Results update as you type and are grouped into tracks, albums and artists. Search ignores case and accents, so "bjork" finds "Björk".

The closest matches come first: a track or artist with exactly the name you typed, then names that start with it, then everything else. Between equally close tracks, the ones you like come first. **Show all** opens the full list for tracks, albums or artists.

Search covers your library first. That includes every track you played or saved from a connected service, with its artist and, when the service names it, its album. Only you see them. As you type, Hito also searches every plugin you connected that can search, and shows each one's results below your own. A song that is already in your results, or in an earlier service's, is not shown again. Other versions, such as a live recording or a remix, still are.

Select a service's name at the top of the page to leave it out or bring it back. To stop sending searches on their own, turn off **Search connected services** in [Privacy settings](#choose-what-hito-looks-up-online). A service is then searched only when you select its name or **Find more on**. **Show more from** loads a longer list from that service.

### Pick up a recent search

When the search box is empty, **Recent searches** lists the last 20 tracks, albums and artists you opened from Search, newest first. Select one to play the track or open its page. Text you only typed isn't kept.

Select the **×** next to an entry to remove it, or **Clear all** to empty the list. Each browser, phone or desktop app keeps its own list for your account, and your server never stores it. Signing out of the browser or desktop app clears it there. A phone keeps it until you clear it, forget the server or account, or delete the account. Turning off **Save listening history** doesn't affect this list.

## Edit track details

You can change a track's title and artist. The change is private to your account. It does not touch the file or what other people see.

1. Open a track's menu and select **Track details**.
2. Open the **Metadata** tab.
3. Under **Details**, select the edit button next to **Title** or **Artist**.
4. Type the new value and select **Save personal title** or **Save personal artist**.

The edit follows the track everywhere in your account: albums, playlists, search and history. To go back to the file's value, select **Use source title** or **Use source artist**. **Reset all to source** undoes every edit on that track.

To change an album's title or album artist, open the album, open **More actions** and select **Edit album details**. Track artists stay as they are.

## How Hito identifies artists

Two files can say "Pedro" and mean different people. Hito does not treat equal names as the same artist. It looks for proof instead: MusicBrainz identifiers in your file tags, ISRC codes and artist links from plugins. When the proof is clear, Hito links the track to a MusicBrainz artist. Tracks linked to the same artist are grouped under one card in **Chosen artists** on the **Artists** page.

This runs in the background on the server. The **Artists** page shows how it is going, for example "Matching finished · 120 matched". Select **Match again** to run it now.

### Review artists Hito could not decide

When Hito finds a few possible artists but cannot prove which one is right, it asks you. On the **Artists** page, select the button that says how many artists need review.

- Select **Confirm** on the right artist. Hito applies it to that credit's tracks that have no artist yet.
- Select **None of these** if no candidate is right.
- Select **Search** on a credit marked "No match found automatically" to look it up yourself.

Suggestions you turned down stay under **Dismissed suggestions**. Select **Restore** to see one again.

### Choose the artist yourself

1. Open the track's **Track details** and go to the **Metadata** tab.
2. Under **Linked artist**, select **Change artist**.
3. Select **Search artists**. Results show details such as the artist's type and country, so you can tell namesakes apart.
4. Select **Review artist** on the right result, then **Use this artist**.
5. Select **Choose this reviewed artist** to group the track under that artist.

Nothing changes until you confirm.

On an artist credit page, **Choose the artist** can apply one artist to every track with that credit. Hito shows what will change before it writes anything. Tracks that already have a different artist keep it.

Once you confirm or choose an artist for some of a credit's tracks, the next background match gives that artist to the credit's other tracks that have no artist yet. Their **Saved artist reviews** say "Matched to the artist you chose for this credit's other tracks." Hito skips this when another artist is linked to any track of that credit, when you dismissed that artist for the credit, and when the credit names several artists. Tracks with a personal artist edit keep what they have.

### Choose the artist for one credited artist

When a track credits more than one artist, such as a featured guest, you can pick the artist for each of them separately.

1. In the track's **Metadata** tab, open **Credited artists**.
2. Next to the credit, select **Choose artist**. Select **Search artists**, then **Preview artist** on the right result and **Use this artist**.
3. To undo it, select **Clear choice**. The credit goes back to **Not chosen yet**.

This choice is yours alone. It does not change the track's other credits or its **Linked artist**.

### How Hito matches credited artists on its own

Automatic matching also picks an artist for each credited artist when your own library vouches for it:

- Another track of yours is credited to that name alone and already has exactly one artist.
- The file lists a MusicBrainz identifier beside each name.
- The file's artist identifiers leave exactly one identifier for the last credited artist that has none.

A combined name such as "Ada & Bo, Cy" is only split when MusicBrainz has no artist with the whole name and every part has its own track with an artist, as above. So a duo whose name contains "&" stays whole when MusicBrainz knows the duo. A name you chose or cleared for the whole credit also keeps it whole. Parts after "feat." are listed as featured. A split credit lists its parts under **Credited artists** and leaves the review queue once every part has an artist. If a part loses its own artist, the next matching run puts the name back together, unless you changed the choice for one of its parts yourself.

Hito never replaces a choice you made, including **Clear choice**, and leaves tracks with a personal artist edit alone.

### Undo an artist link

- To unlink one track, open its **Metadata** tab and select **Unlink** under **Saved artist reviews**. **Undo last artist review change** brings it back.
- If a chosen artist holds tracks by someone else, open that artist and select **Correct this artist**. Tick the tracks or albums, choose where they go and select **Move selected tracks**. **Undo last artist change** reverses the last move.

Your own choices always win over automatic matching. Moves do not change recordings, playlists, likes or your edits.

## Similar artists

A chosen artist's page can show **Similar artists**. This needs a plugin that offers similar artists, such as the ListenBrainz plugin, added to your metadata providers. Hito sends only the artist's MusicBrainz identity, never your listening history. Nothing is added to your library.

**Start radio** on a chosen artist plays tracks by that artist from your library, mixed with tracks by similar artists you also have.

## Set artist detail preferences

Open **Settings → Music → Artist details**.

- **Use metadata providers** turns artist profiles from providers on or off.
- MusicBrainz is built in and selected by default.
- Select **Add provider** to add a plugin you connected. You can select up to eight.
- Use **Move earlier** and **Move later** to set the order Hito asks them in.
- Select **Save metadata preferences** to keep your changes.

File tags and your own edits are always kept.

## Choose what Hito looks up online

Open **Settings → Privacy & lock**. The **What Hito sends out** card has three switches. Each is on until you turn it off.

- **Look up artists on MusicBrainz** sends track codes, artist links and sometimes artist names. Never album titles, file paths or audio.
- **Fetch album covers** asks the Cover Art Archive, using only a MusicBrainz identifier.
- **Search connected services** sends what you type in Search to your plugins, as you type. It also lets Hito look there for similar songs when your library has few, by sending artist or genre names.

The same card has **Load lyrics automatically**. That choice is saved in each browser, not with your account.

Turn off **Look up artists on MusicBrainz** and Hito stops background artist matching for your account. You can still choose artists by hand.
