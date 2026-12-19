# JSON API

The implemented API uses `/api/v1`. The [OpenAPI document](../openapi.json) is generated from actual route registrations and Rust wire types. The server publishes it at `/api/v1/openapi.json`. Account responses never include password hashes or local filesystem paths. [Development instructions](development.md) cover regeneration and drift checks.

Sign in with `POST /api/v1/login`. Browser clients use an HttpOnly cookie; non-browser clients can use the returned token as `Authorization: Bearer <token>`. Send `X-Hito-Request: 1` with browser mutations. Browser origins must match the configured public origin. A client that keeps account-specific work should send `X-Hito-Account` with the expected user ID so account switching cannot apply it to a different account.

Responses include a generated `X-Request-Id` for correlation. Errors use an `error` string. Malformed JSON and query fields receive static error messages so submitted private values cannot enter extractor rejection logs, including at trace level.

| Operation | Endpoint |
| --- | --- |
| First-run status / create administrator | `GET` / `POST /setup` |
| Sessions | `POST /login`, `POST /logout`, `GET /me` |
| Screen lock and optional PIN ([details](../guide/account.md)) | `GET` / `POST /account/lock`, `POST /account/unlock`, `PUT /account/pin`, `POST /account/pin/remove` |
| Change password, list and revoke the account's own sessions ([details](../guide/account.md)) | `POST /account/password`, `GET` / `DELETE /account/sessions`, `DELETE /account/sessions/{id}` |
| Delete the signed-in account after username and password confirmation | `DELETE /account` with `username`, `current_password` and optional `confirm_admin_loss` |
| Set or clear the account's own display name ([details](../guide/account.md)) | `PUT /account/display-name` |
| Upload, replace or remove the account's own avatar photo; read it (own account and administrators) ([details](../guide/account.md)) | `PUT` / `DELETE /account/avatar`, `GET /accounts/{id}/avatar` |
| Administrator account management | `GET` / `POST /users`, `DELETE /users/{id}` with `{"username"}` ([account deletion](architecture.md#account-deletion)) |
| Accessible libraries | `GET /libraries` |
| Grant / revoke library membership | `PUT` / `DELETE /libraries/{id}/members/{user}` |
| Schedule scan / inspect progress | `POST /libraries/{id}/scan`, `GET /jobs/{id}` |
| Paginated full-text search | `GET /recordings?q=&offset=&limit=&liked=true` |
| Resolve verified sources | `GET /recordings/{id}/sources` |
| Read the copies of a song, split one off | `GET /recordings/{id}/copies`, `POST /recordings/{id}/copies/split` |
| Authorized embedded or folder artwork | `GET /recordings/{id}/artwork` |
| Original audio with byte ranges | `GET /sources/{id}/audio` |
| Personal playlists | `GET /playlists`, `GET /playlists/{id}` |
| Private recent listening history | `GET /activity` |
| Pause or resume recording history, delete history | `GET`/`PUT /history/preferences`, `DELETE /history` ([listening history](../guide/account.md)) |
| Apply operations / pull accepted events | `POST /sync`, `GET /sync?cursor=0` |
| Name the playing track and the next two ([details](#playing-and-upcoming-tracks)) | `POST /playback/upcoming` |
| Private change notices for open views ([details](#change-notices)) | `GET /changes/events` |

Artwork returns PNG, JPEG, GIF, or WebP bytes with `Cache-Control: private, no-store`. Access follows the recording's library permissions. Missing images and inaccessible recordings return 404. Embedded front covers take priority, followed by other embedded pictures and neighboring `cover`, `folder`, or `front` JPEG/PNG files. The reader accepts regular files only, limits image bodies to 8 MiB and cumulative metadata reads to 16 MiB, and shares four blocking-reader permits across catalog clones. A canceled HTTP request retains its permit until the blocking read finishes. Compressed ID3 parsing is disabled because decompression bypasses the physical-read budget; artwork falls back to neighboring cover files when those tags cannot be read.

## Synchronization

A batch contains a device ID and at most 100 operations. Each operation has a UUID and a typed action. The server applies the entire batch in one transaction. Replaying the same operation acknowledges it without reapplying. Reusing its ID with different contents or a different device returns 409. Operation IDs are scoped to the authenticated account.

```json
{
  "device_id": "desktop-a",
  "operations": [{
    "id": "8c9dfc30-dd85-4bea-aafb-041988a1c909",
    "action": {
      "kind": "playlist_create",
      "playlist_id": "31a45c44-f0d7-48a7-af4a-cbc9697de033",
      "name": "Late evenings"
    }
  }]
}
```

Actions currently include `playlist_create`, `playlist_rename`, `playlist_delete`, `entry_insert`, `entry_move`, `entry_remove`, `like_set`, and `progress_set`. Entry inserts contain stable `entry_id`, `recording_id`, and integer `position`. Equal positions sort by entry ID. Deletes leave tombstones. Later edits to deleted playlists or entries cannot restore them. Conflicting live fields follow server acceptance order.

```mermaid
sequenceDiagram
  participant Client as Device client
  participant API as Hito API
  participant DB as SQLite
  Client->>API: Batch with stable operation IDs
  API->>DB: Begin immediate transaction
  API->>DB: Check account ownership and prior operations
  alt Identical replay
    DB-->>API: Existing accepted operation
  else New operation
    API->>DB: Apply action and append event
  end
  API->>DB: Commit
  API-->>Client: Acknowledged IDs
  Client->>API: GET sync with account cursor
  API-->>Client: Up to 200 events, cursor, has_more
```

This is the server synchronization contract. A desktop cache and durable offline outbox are not implemented yet. The browser currently requires its server connection for edits and playback.

A `progress_set` that moves a recording from below 90% of its duration to 90% or more counts one full play. Later updates in the same playthrough, such as the end position, do not count again; the next play counts once progress has dropped below 90%. A full play adds one to the recording's play count in listening history when history is on, and, while Keep played tracks is on, asks for an automatic copy if the account has none. Recordings with no known duration never count.

## Playing and upcoming tracks

A player tells the server what it is playing and what comes next, so the server can save automatic copies before they are needed:

```json
{
  "client": "web-3f9c1a2e",
  "current": "7d0e2c1a-5b8f-4c33-9a41-2f6e8d1b0c57",
  "recording_ids": ["0b6f3e2d-9c1a-4f7e-8d25-6a4c3b2e1f90"]
}
```

- `client` is optional: 1 to 64 letters, digits, dashes, dots, colons or underscores. Each announcement replaces the previous one from the same session and client tag. The web app sends one tag per browser tab, so two tabs on one session do not overwrite each other. The iOS app will send one per device. The server only keys by the tag.
- `current` is optional. Leave it out or send `null` when nothing is playing.
- `recording_ids` holds at most 2 recordings, in play order.

Recordings the account cannot open are ignored. Announcements expire after 6 hours. An account may announce 30 times a minute.

While Keep played tracks is on, the server saves the upcoming recordings first and then the current one, if it has no copy yet. Copies of a current or upcoming recording are never evicted to stay within the budget. When no player of the account has named a current recording, a copy whose listening progress changed in the last 15 minutes is protected instead. Otherwise eviction removes the copy with the lowest score first: last play plus one week for each full play, counting up to 8. With history paused, copies have no score and leave in the order they were saved.

## Change notices

`GET /changes/events` is a server-sent event stream that tells open views of one account what to refetch. Each `data` frame is a `ChangeNotice` with a `kind` and only identifiers: never titles, names, paths or source details. The stream does not replace reads; clients refetch through the ordinary endpoints.

| Kind | Fields | Meaning |
| --- | --- | --- |
| `resync` | `reason`: `connected` or `lagged` | Refetch everything that is open. `connected` is always the first frame, so a reconnect covers notices missed while disconnected. `lagged` means this stream fell behind and notices were dropped. |
| `sources` | `recording_id` | The recording's sources, choice, resolution or preparation state changed. |
| `recording` | `recording_id` | A recording edit or like changed. |
| `recordings` | none | A release-level edit can change many recordings. |
| `playlist` | `playlist_id` | The playlist or its entries changed. |
| `playlists` | none | The playlist list changed. |
| `artwork` | `entity` (`recording`, `release`, `playlist`), `id` | Provider artwork arrived. |

Core capability services publish a notice only after their transaction commits. Private changes, such as likes, metadata overrides, source choices, playlists and an account's own resolution or preparation status, go only to the account that made them. Changes to shared source data, such as a new provider binding, refreshed sources or a prepared source becoming ready, go to every account that is a member of the recording's library when the transaction commits; a member removed before then is not notified. A rolled-back batch or rejected command publishes nothing. Each account keeps one bounded in-memory channel of 32 notices; a stream that falls behind receives `resync` with reason `lagged` instead of buffering. An account can hold 8 open streams; more return 429. Notices are not stored, so a restart or reconnect relies on the `connected` resync. The web app opens one stream per signed-in page while the page is visible. A page hidden for 30 seconds closes its stream and reconnects when it is shown again, so background tabs do not hold one of the browser's few connections to the server.

The stream authenticates through the shared session extractor and returns `Cache-Control: private, no-store`. It ends when its session signs out, is revoked, is locked, expires or is deleted with its account. After the initial `connected` resync, which carries no identifiers and directly follows the connection's own session check, a stream re-checks its own session against the database, with a one-second bound, before it delivers each notice. An expired, revoked, deleted or locked session, including one that has idled past its lock period, ends the stream instead of receiving the notice. The check only reads: it never counts as activity and never defers the idle lock. Sign-out, revocation, password change, locking and account deletion also signal open streams, so idle streams end promptly. Expiry and idle locks without a signal end an idle stream within 30 seconds, and always before its next notice. A new stream registers for notices before its first session check, so a sign-out that races the connection is still seen. The registration is owned from the moment it is made, so a connection cancelled or rejected during that check releases its slot.

```mermaid
sequenceDiagram
  participant Service as Core capability service
  participant DB as SQLite
  participant Hub as Account change channel
  participant Stream as Change stream
  participant View as Open view
  Service->>DB: Commit transaction
  Service->>Hub: Publish ids and kind
  Hub-->>Stream: Notice, or lagged when the channel overflowed
  Stream-->>View: SSE data frame
  View->>Service: Refetch through the ordinary endpoint
```

| Producer | Notices | Recipients |
| --- | --- | --- |
| Synchronization batches | `recording`, `recordings`, `playlist`, `playlists` | acting account |
| Manual source choice and reset | `sources` | acting account |
| Automatic source resolution | `sources` | library members when a source is bound; otherwise the acting account |
| Resolution of a recording whose source is already available | `sources` | acting account |
| Source preparation requests and failed or blocked outcomes | `sources` | requesting account |
| Source preparation becoming ready | `sources` | library members |
| Provider adoption, reviewed attachment and source refresh | `sources` | library members |
| Playlist import, follow and follow refresh that changes entries | `playlist`, `playlists` | owning account |
| Playlist metadata refresh | `playlist`, `playlists`, `recordings` | owning account |
| Provider artwork jobs | `artwork`; playlist artwork also sends `playlist`, `playlists` | owning account |

Library-member delivery currently reaches only the owner. Every source producer works on provider bindings, and provider bindings and provider recordings are only created in the actor's own personal provider library: adoption and playlist copies publish there, reviewed attachment and automatic resolution require the actor to own the recording's library, and preparation needs an existing binding. A personal library has exactly one member, its owner, and administrators cannot grant other accounts access to it. So no current workflow can deliver a shared `sources` notice to a second account, or leave one queued for a member whose library access is later removed. For that reason the stream re-checks the session before each notice but does not re-check library access. If provider sources are ever allowed in shared libraries, delivery must also re-check that the recipient can still read the recording. Lyrics, plugin health, artist identity, Cover Art Archive artwork, audiobook and progress changes do not publish notices yet.

## Plugin sign-in from a native app

Current behavior of the server and the iOS app. A plugin that declares an OAuth 2 PKCE sign-in needs the provider to come back to Hito. The web app finishes the sign-in with its session cookie, and the desktop app with its loopback address. A native app signed in with a bearer token has neither, so it finishes the sign-in itself with two one-time secrets.

1. The app creates a random verifier of at least 43 URL-safe characters and keeps it in memory. It starts the sign-in with `POST /plugins/{id}/authorization` and `{"revision", "verifier_hash"}`, where `verifier_hash` is the unpadded base64url SHA-256 of the verifier. A bearer start without a verifier hash is refused with 422, and so is a cookie start with one.
2. The app opens `authorization_url` in `ASWebAuthenticationSession` with the callback scheme `hito`.
3. The provider sends the browser to the server's normal callback. The server keeps the provider's answer encrypted on the attempt and sends the browser to `hito://plugin-authorization/return?attempt=<id>&return=<secret>`. The address never carries the provider code, the state or the verifier. If the provider declines or the attempt can't continue, the browser shows a Hito page instead, and the attempt reads `failed`.
4. The app checks that `attempt` is the attempt it started, then calls `POST /plugins/{id}/authorization/{attempt}/completion` with `{"verifier", "return_secret"}` and the same bearer session. The answer is `{"outcome"}`: `connected`, `denied`, `provider_error`, `exchange_failed`, `expired`, `changed`, `used` or `invalid`.

```mermaid
sequenceDiagram
  participant App as Native app
  participant Browser as Sign-in browser
  participant Hito as Hito server
  participant Provider
  App->>Hito: Start with the verifier hash
  Hito-->>App: Attempt and provider sign-in address
  App->>Browser: Open the sign-in
  Browser->>Provider: Sign in and approve
  Provider->>Hito: Callback with code and state
  Hito-->>Browser: hito:// return with the attempt and a return secret
  Browser-->>App: Return handed only to the app that opened it
  App->>Hito: Complete with the verifier and the return secret
  Hito->>Provider: Exchange the code
  Hito-->>App: Outcome
```

The server exchanges the code only when both secrets match, the bearer session is the one that started the attempt and is still signed in and unlocked, and the attempt is unexpired and unused. The verifier proves who started the sign-in. The return secret proves that the approval came back to the same app. Without it, a member could send someone else the provider link and connect that person's provider account to their own Hito account. A wrong secret closes the attempt. A missing field is refused with 422 and leaves the attempt as it was. Another account or session gets 404, a signed-out session 401 and a locked one 423, and none of those use the attempt.

`GET /plugins/{id}/authorization/{attempt}` reads `pending` until the provider returns, `returned` while the answer waits for the app, then `exchanging`, `completed` or `failed`. An app that was closed during sign-in can use it to decide whether to finish or start again. The iOS app keeps the attempt, its verifier and, once it arrives, the return secret in the Keychain on this device until the attempt ends, so it can finish a returned attempt after a restart. A server older than this flow answers a start with a verifier hash with 422, and the app then offers to connect on the web. Attempts last ten minutes. The stored answer is deleted when the attempt completes, fails or is disconnected. An expired attempt is refused, and its stored answer is deleted by the completion call or by the expiry sweep that runs whenever a sign-in starts.

## Plugin contract

`hito-plugin-sdk` validates protocol version 1 manifests and the declared capability vocabulary. No plugin installation, plugin HTTP client, or provider service is implemented yet. The full language-neutral data specification and reference services remain release work. Unknown capabilities such as arbitrary code execution are rejected by manifest deserialization.
