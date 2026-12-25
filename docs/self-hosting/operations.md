# Docker operations

The normal server is `hito-server-1`. Its health endpoint checks SQLite. It also reports the server's version and two API levels, its own and the lowest it accepts from the apps, so the phone and desktop apps can tell an incompatible server before anyone signs in. Startup applies versioned SQLx migrations before accepting requests. The process exits if the database or built UI cannot be opened.

```sh
docker compose ps
docker compose logs --tail=100 server
curl --fail http://localhost:8080/health
```

## Storage

```mermaid
flowchart LR
  HostMusic[Host music folder] -->|read-only bind mount| Music[/music]
  Volume[Docker hito-data volume] -->|local persistent mount| Data[/data/hito.db]
  Server[Server process UID 10001] -->|reads| Music
  Server -->|SQLite WAL transactions| Data
```

Development setup launchers configure read-only mounts through native folder selection. Administrator Settings connects folders inside those grants. See [music folders](../guide/library.md) for setup, removal, and verification limits. Scanning never modifies original audio. Private inspection copies are removed after use. Only a completed folder walk reconciles missing files.

For a guided installation, use its generated Compose file, for example `docker compose -p hito -f "$HOME/Library/Application Support/Hito/compose.json" ps` on macOS. Substitute the saved project and platform configuration directory. The repository Compose file remains the advanced development setup.

Tag-only changes preserve recording and source identities when verified audio evidence matches. Actual replaced audio receives a different recording and source, preserving references to the old recording. Recording identity explains conservative legacy matching and unavailable historical records.

Scanning is a persistent job. Workers claim queued jobs with a lease and renew it during enumeration, verification, and reconciliation. A restarted worker can reclaim an expired lease. Failed jobs report a generic actionable message through the API, except that missing FFmpeg tools report "FFmpeg is not installed" with `failure: "media_tools_missing"`. Changed files in connected server folders queue a rescan automatically, and that rescan reads only the files that changed (see [music scanning](#music-scanning)). A scan started by hand reads every file again and compares its checksum. Both reuse completed inspections of unchanged files. FFmpeg and FFprobe are required and included in the Docker images. `HITO_FFMPEG` and `HITO_FFPROBE` can override their executable paths in a binary deployment. Raw media-tool diagnostics are discarded.

The backend persists its host identity in `hito.device-id` beside `hito.db`. Preserve this file with the database when backing up or moving the service. An existing prototype database without a sidecar adopts its legacy `server` identity so its audio stays available. Fresh installations generate a UUID. `HITO_DEVICE_ID` explicitly overrides the saved identity without rewriting it. Synchronization client IDs are separate and do not grant access to local files.

### Automatic copies

While an account has **Keep played tracks** on, the server saves private copies of the service tracks it plays and of the next ones in its queue. See [Keep played tracks](../guide/listening.md#keep-played-tracks). The copies live with Downloads in `hito.downloads` beside `hito.db`, inside the data volume, so a whole-volume backup includes them. They can be fetched again, so a backup can do without them.

Each account has its own budget for these copies: 5 GiB by default, from 0 to 1 TiB. The administrator sets it in **Settings → Accounts**; see [Set the space for played tracks](../guide/administration.md#set-the-space-for-played-tracks). Downloads don't count toward it. Plan the volume for the number of accounts times their budgets, plus Downloads.

The server stops saving new copies while less than 10% of the data volume is free. If free space falls below 10% while a copy is being fetched, that copy is not kept, and the server tries again a few minutes later. Playback keeps working from the services meanwhile. Free space on the volume, or lower the budgets, and saving resumes by itself.

### Music scanning

Hito watches connected server music folders and rescans a folder shortly after its audio files change. `HITO_FOLDER_WATCH` selects `auto` (default: native events, with polling where native events are unavailable or unreliable), `poll` (always poll) or `off`; values are case-insensitive and an empty value means the default. `HITO_FOLDER_WATCH_POLL_SECONDS` sets the polling interval, from 5 to 86400 seconds (default 30, ignored when watching is off). Invalid values stop startup. Changes are grouped for two seconds of quiet before a scan is queued.

An automatic scan opens every file but reads only the ones whose size, modification time, change time or inode differ from the last time Hito read them. The operating system sets the change time itself on every write, so an edit that keeps the old modification time is still found. A program that keeps a file mapped in memory can write to it again for a short while without a new change time, so a file that changed in the last minute is read again by the next scan too. Hito relies on this only on file systems known to keep it: ext2, ext3, ext4, XFS, Btrfs, ZFS, F2FS and overlay on Linux, and APFS and HFS+ on a Mac. Everywhere else, including network shares, FAT and exFAT drives, FUSE mounts, Docker Desktop bind mounts and Windows, an automatic scan reads every file in full. So does the first scan after upgrading from a release that did not record these details.

**Scan** in Settings always reads every file in full. Use it to look for damage that leaves no trace in the file details, such as a failing disk.

A scan inspects several files at once and keeps a private copy of each file in flight in the temporary directory. `HITO_SCAN_PARALLELISM` sets the number of files (1 to 64; default the CPU count, at least 2 and at most 8). `HITO_SCAN_TEMP_BUDGET_MIB` sets the most that all those copies may add up to (1 to 1048576 MiB; default 2048). A file larger than the budget is inspected alone, so very large files (high-resolution FLAC, DSD, long audiobooks) slow the scan but never fill the disk with several copies. `HITO_SCAN_TEMP_DIR` moves the copies to another existing, writable directory, for example a larger volume. Empty values mean the default and invalid values stop startup. Set the budget below the free space of that directory. If the temporary disk fills anyway, the scan fails with "There is not enough temporary disk space to scan" and removes its partial copies; free space and scan again.

Native watching keeps one kernel watch per directory, which counts against the host's `fs.inotify.max_user_watches` and container memory. Polling walks the whole folder each interval and slows itself down on large folders. Network shares, removable drives and Docker Desktop bind mounts often miss native events, so Hito polls them. Raise the host limit if the log reports `watch_limit_reached`. Log events are `folder_watching_started`, `folder_watch_started`, `folder_watch_polling` (with a `reason`), `folder_watch_scan_retry` and `folder_watch_stopped`; frequent request events are debug level. Logs never contain folder paths. When the server starts, each folder is compared cheaply with its last scan and rescanned only if something changed.

## Compose files

The documented command for the normal server stays `docker compose` with the root `compose.yaml`, project `hito`, container `hito-server-1` and volume `hito_hito-data`. Plugin overlays do not change that service. They live in `deploy/compose/<plugin>.yaml`, extend `deploy/compose/plugin-base.yaml` for the hardened runtime (read-only root, all capabilities dropped, `no-new-privileges`, process and memory limits) and build `docker/plugin.Dockerfile`. Run one beside the root file:

```sh
docker compose -f compose.yaml -f deploy/compose/folder.yaml up -d plugin-folder
```

Check an overlay without starting anything:

```sh
docker compose -p hito -f compose.yaml -f deploy/compose/spotify.yaml --profile plugins config --quiet
```

`deploy/compose/addons.yaml` includes the Spotify and YouTube overlays and sets `HITO_PLUGIN_SERVICES` on the server, so one command starts all three on the shared network:

```sh
docker compose -p hito -f compose.yaml -f deploy/compose/addons.yaml --profile plugins up -d --build
```

`HITO_PLUGIN_SERVICES` is a comma-separated list of `label=address` pairs. The server offers each address like an administrator's offer and never connects an account. See the [self-hosting guide](README.md#the-server-offers-them-for-you).

[Development](../develop/development.md#docker-only) has the Compose layout diagram and the plugin image build arguments.

## Restart and upgrade

```sh
docker compose restart server
docker compose up --build -d server
```

The data volume survives both commands. Do not run `docker compose down -v` against a library you want to keep. Desktop update approval, signed packages, and automated rollback verification are still release work.

Unix binaries handle SIGTERM and SIGINT; Windows uses Ctrl+C. Shutdown stops accepting connections, allows five seconds for HTTP responses to drain, then cancels and joins remaining connections. The core finishes transaction boundaries, requeues interrupted scans, and reaps inspection subprocesses before the host finishes. Public regressions cover active inspection, pending HTTP handlers and bodies, and restart ownership. Disconnected-drive behavior and full recovery acceptance remain release gates.

## Backups

Preserve `hito.plugin-key` beside the database. It decrypts personal plugin credentials and saved remote-server sessions; a database-only backup cannot recover those tokens. A missing or invalid key leaves local playback enabled but disables credential-dependent operations. Restore the matching private key and restart. See [plugin recovery](../develop/plugins.md).

When using the development replica capability, also retain the sibling `hito.replicas` directory. It contains separate profile databases and unsent local changes. Stop every owner before archiving them together with the standalone database and key. The whole-volume procedure below includes these files; a database-only copy does not. Replica backup restoration still needs its own acceptance test.

Until the online backup interface is implemented, stop the normal server and archive the complete data volume. Copying only `hito.db` while SQLite is running can miss committed WAL data.

```sh
docker compose stop server
mkdir -p backups
chmod 700 backups
docker run --rm -v hito_hito-data:/data:ro -v "$PWD/backups:/backup" debian:bookworm-slim sh -c 'umask 077; tar -C /data -czf /backup/hito-data.tar.gz .'
docker compose start server
```

To restore, stop the server, extract into a new empty Docker volume, and start a separate Hito instance against that volume. Keep the original volume until the restored library has been checked. A stopped local whole-volume backup was restored and migrated in an isolated container with byte, permission, ownership and database checks. Repeatable packaged backup/restore acceptance on every supported platform remains a release gate.

## Recover administrator access

If the last administrator deletes their account, setup stays closed. Existing member accounts and shared libraries remain available, but no account can administer the server. An operator with access to the machine can create one fresh administrator with the local `hito-server` recovery command. Recovery does not restore the deleted account or its private data. It grants the new administrator access to the existing shared libraries and creates no account session.

For Docker, stop the server and make a whole-volume backup using the steps above. Omit the final start command there and leave it stopped until recovery completes. Confirm the deployment's Compose project and data volume before running maintenance. The example uses the repository Compose project and schema version 107, with the server image's `/data/hito.db` path and `hito-server` entrypoint. For another installation, use its Compose file, project, volume, image and expected schema version.

```bash
(
  set +x
  set -eu
  set -o pipefail
  docker compose stop server
  unset username password
  read -r -p 'New administrator username: ' username
  read -r -s -p 'New administrator password: ' password
  builtin printf '\n'
  if builtin printf '%s\n%s\n' "$username" "$password" | docker compose run --rm --no-deps -T --entrypoint hito-server server recover-administrator --database /data/hito.db --expect-version 107; then
    unset username password
    docker compose start server
  else
    result=$?
    unset username password
    exit "$result"
  fi
)
```

The password is read without echo and passed over standard input. Run this in an interactive Bash shell with tracing disabled. Do not put the password in a command argument, environment variable, script file, terminal transcript or shell history. Use a unique password. If recovery fails, the server remains stopped in this example. Review the error code, verify the expected schema version and restore from backup only if needed. The recovery command refuses unrecognized databases, unexpected versions, installations that are not configured, username collisions and installations that still have an administrator. It never reopens public first-run setup.

After recovery, start the server and sign in with the new account. Check that the existing shared libraries remain intact. Keep the backup until sign-in, library access and playback have been verified.

## Network and sessions

The default listener is exposed only on `127.0.0.1`. A public installation needs an HTTPS reverse proxy and an exact `HITO_PUBLIC_ORIGIN` matching the browser URL. Set that environment variable in Compose when changing the origin. HTTPS makes session cookies Secure; cookies are always HttpOnly and SameSite Strict.

For access over a local network, publish the server port on the host's LAN address and explicitly list any other browser origins in `HITO_ADDITIONAL_ORIGINS`. For example, a primary origin of `http://192.168.1.50:8080` can also accept `http://localhost:8080,http://127.0.0.1:8080`. The list permits at most 16 comma-separated, canonical HTTP(S) origins, with no paths, trailing slash, credentials or wildcards. The primary origin still controls cookies and authorization callbacks. An HTTPS primary requires HTTPS aliases so its Secure cookies remain usable.

Browsers with Web Crypto retain encrypted Inertia history. On local HTTP without `crypto.subtle`, browser history contains only a navigation marker and bounded scroll coordinates. Back and Forward fetch an authenticated page again while keeping the player mounted. Private page and form data are never written to unencrypted history. UUID creation uses cryptographic `getRandomValues` when `randomUUID` is unavailable.

Current behavior, with an external dependency. Each open page keeps one long-lived server-sent event stream, `GET /api/v1/changes/events`, so changes made elsewhere show up without a reload. A page hidden for 30 seconds closes its stream. A reverse proxy has to pass that stream through without buffering it. If it buffers, those changes appear only when the page next loads its data.

Cookie-authenticated mutations send `X-Hito-Request: 1`. API clients can use bearer tokens. Login/setup have per-client rate limits, bounded request bodies, a body-read timeout, and limited password-hashing concurrency. Do not trust arbitrary forwarded IP headers; the server uses its actual connection peer. Behind a reverse proxy, shared peer limits apply until trusted-proxy handling is implemented.

Logs omit session tokens and request bodies. Compose enables structured JSON with bounded rotation. [Logging](../develop/logging.md) documents filters, browser logs, correlation, and redaction tests. Plugin installation and credential workflows have dedicated trace-redaction checks. Future capability operations and official provider adapters require their own verification before release.

## When the server cannot be reached

Current behavior. The browser client notices four kinds of trouble: the connection fails (server stopped, restarting or off the network), the server does not answer within 90 seconds, a proxy answers 502, 503 or 504 with its own page instead of a Hito error (a 5xx that carries a Hito error message is not an outage), and the same during a page visit. Plugin install and preview, source preparation requests and removing missing recordings wait up to 10 minutes before they count as timed out. It then shows one banner that says "Cannot reach Hito", what to check and that it is reconnecting. It never shows status codes, addresses, request paths or proxy page text. Errors that Hito itself sends, such as a provider failing behind a 502 with a Hito message, are not treated as an outage and keep their own wording.

The page, scroll position, typed text and the playing queue stay where they were. The client asks `/health` after 2, 4, 8 and then every 15 seconds, also when the browser reports it is online again or the tab becomes visible, and has a "Try now" button. When the server answers, the banner disappears by itself. If a page visit failed during the outage, the current page reloads its data in place, at most once every 15 seconds. A form or other change submitted by a page visit that failed is never sent again automatically. The page says "Your last change was not saved" until dismissed. Signing in, out or switching account clears any outage state. If the server is already down when the page first opens, the page keeps retrying and reloads itself when the server returns, at most once every 15 seconds so that a server that answers `/health` but still fails the session check cannot cause a reload loop. A skipped reload is retried after the remaining wait. The limit survives a reload through session storage, or the window name when storage is blocked, and is cleared once a page loads. "Try now" there reloads at once. Only the page and background data stop updating while it is down. Audio already buffered by the browser can keep playing, but starting a new track needs the server.

Evidence. 34 new web cases cover each failure class, the backoff, recovery, the plain wording and that no raw text leaks. A Chromium test aborts the isolated server's requests mid-session, then answers with a proxy 502 page, and checks the banner, the unchanged page and typed text, and automatic and manual recovery. Limits: a request that stays open after the server has sent its headers is not timed out, a 503 with an unreadable body is only treated as an outage when the caller reads error bodies, and the test simulates the outage in the browser rather than stopping the server container. Native desktop playback uses the same client against its private local backend, so a backend failure there looks the same.

## Metadata contact

`HITO_METADATA_CONTACT` is optional. When set, it is added to the User-Agent of the requests the server makes to MusicBrainz, the Cover Art Archive, Wikidata and Wikimedia Commons, as `Hito/<version> (<contact>)`, so those services can reach the operator. Use an address or page you are willing to publish to them. It must be 1 to 128 visible ASCII characters with no spaces or parentheses; any other value stops the server from starting. Unset, the User-Agent is `Hito/<version>`. The value is never logged or sent elsewhere.
