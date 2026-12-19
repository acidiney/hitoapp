use hito_core::test_support::content_service as fixture;
use hito_core::test_support::support;

use hito_core::{ImportProviderPlaylist, InstallPlugin, OfferPluginService};
use serde_json::json;
use uuid::Uuid;

async fn setup_provider() -> (
    tempfile::TempDir,
    hito_core::Services,
    hito_core::Actor,
    fixture::ProviderServer,
    hito_core::PluginInstallation,
) {
    let server = fixture::ProviderServer::start().await;
    server
        .reply(
            "v1/manifest",
            json!({
                "id": "org.hito.spotify-preservation-fixture",
                "name": "Preservation fixture",
                "protocol_version": 1,
                "capabilities": ["playlists"]
            }),
        )
        .await;
    let (dir, hito, actor, _shared, _music) = support::library("metadata-preservation").await;
    let service = hito
        .plugins
        .offer_service(
            &actor,
            OfferPluginService {
                name: "Fixture".into(),
                base_url: server.url.clone(),
            },
        )
        .await
        .unwrap();
    let installed = hito
        .plugins
        .install(
            &actor,
            InstallPlugin {
                accept_manifest_digest: None,
                service_id: service.id,
                service_revision: service.revision,
                bearer_token: None,
            },
        )
        .await
        .unwrap();
    (dir, hito, actor, server, installed)
}

async fn import_playlist(
    hito: &hito_core::Services,
    actor: &hito_core::Actor,
    server: &fixture::ProviderServer,
    installation: &hito_core::PluginInstallation,
    playlist_id: &str,
    snapshot: &str,
    recording: serde_json::Value,
) -> String {
    server
        .reply(
            "v1/playlists/detail",
            json!({
                "id": playlist_id,
                "name": "Selection",
                "snapshot": snapshot,
                "total_count": 1,
                "attribution": {"label": "Fixture"}
            }),
        )
        .await;
    server
        .reply(
            "v1/playlists/items",
            json!({
                "playlist_id": playlist_id,
                "snapshot": snapshot,
                "items": [{"occurrence_id": null, "item": {"kind": "recording", "recording": recording}}],
                "next_cursor": null
            }),
        )
        .await;
    hito.collection
        .import_provider_playlist(
            actor,
            &installation.id,
            ImportProviderPlaylist {
                request_id: Uuid::new_v4(),
                installation_revision: installation.revision,
                playlist_reference: format!("https://provider.invalid/{playlist_id}"),
            },
        )
        .await
        .unwrap()
        .playlist_id
        .to_string()
}

#[tokio::test]
async fn partial_song_and_album_imports_never_downgrade_existing_release_or_credits() {
    let (_dir, hito, actor, server, installed) = setup_provider().await;
    let rich = json!({
        "id": "track-rich",
        "title": "Rich track",
        "artist": "Artist One",
        "duration_ms": 200_000,
        "release": {"id": "album-one", "title": "Album One", "artist": "Artist One"},
        "artist_urls": ["https://open.spotify.com/artist/0000000000000000000001"],
        "artists": [{
            "name": "Artist One",
            "role": "main",
            "provider_artist_id": "0000000000000000000001",
            "page_url": "https://open.spotify.com/artist/0000000000000000000001"
        }]
    });
    let song_only = json!({
        "id": "track-rich",
        "title": "Rich track",
        "artist": "Artist One",
        "duration_ms": 200_000,
        "artist_urls": ["https://open.spotify.com/artist/0000000000000000000001"],
        "artists": [{
            "name": "Artist One",
            "role": "main",
            "provider_artist_id": "0000000000000000000001",
            "page_url": "https://open.spotify.com/artist/0000000000000000000001"
        }]
    });
    let album_only = json!({
        "id": "track-rich",
        "title": "Rich track",
        "artist": "Artist One",
        "duration_ms": 200_000,
        "release": {"id": "album-one", "title": "Album One", "artist": "Artist One"}
    });

    let playlist_id =
        import_playlist(&hito, &actor, &server, &installed, "playlist-1", "s1", rich).await;
    let first_detail = hito
        .collection
        .playlist(&actor, &playlist_id)
        .await
        .unwrap();
    let rec_id = first_detail.entries[0].recording_id.clone().unwrap();
    let release_id = first_detail.entries[0].release_id.clone().unwrap();
    let initial_meta = hito
        .catalog
        .recording_metadata(&actor, &rec_id, Default::default())
        .await
        .unwrap();
    let initial_obs = initial_meta.selected_observation.unwrap().id;

    import_playlist(
        &hito,
        &actor,
        &server,
        &installed,
        "spotify:track:1",
        "s2",
        song_only,
    )
    .await;
    let after_song = hito
        .collection
        .playlist(&actor, &playlist_id)
        .await
        .unwrap();
    assert_eq!(
        after_song.entries[0].release_id.as_deref(),
        Some(release_id.as_str())
    );
    let after_song_meta = hito
        .catalog
        .recording_metadata(&actor, &rec_id, Default::default())
        .await
        .unwrap();
    assert_eq!(
        after_song_meta.selected_observation.unwrap().id,
        initial_obs
    );

    import_playlist(
        &hito,
        &actor,
        &server,
        &installed,
        "spotify:album:1",
        "s3",
        album_only,
    )
    .await;
    let after_album = hito
        .collection
        .playlist(&actor, &playlist_id)
        .await
        .unwrap();
    assert_eq!(
        after_album.entries[0].release_id.as_deref(),
        Some(release_id.as_str())
    );
    let after_album_meta = hito
        .catalog
        .recording_metadata(&actor, &rec_id, Default::default())
        .await
        .unwrap();
    assert_eq!(
        after_album_meta.selected_observation.unwrap().id,
        initial_obs
    );

    let album_first = json!({
        "id": "track-album-first",
        "title": "Album first track",
        "artist": "Artist Two",
        "duration_ms": 190_000,
        "release": {"id": "album-two", "title": "Album Two", "artist": "Artist Two"}
    });
    let song_second = json!({
        "id": "track-album-first",
        "title": "Album first track",
        "artist": "Artist Two",
        "duration_ms": 190_000,
        "artist_urls": ["https://open.spotify.com/artist/0000000000000000000002"],
        "artists": [{
            "name": "Artist Two",
            "role": "main",
            "provider_artist_id": "0000000000000000000002",
            "page_url": "https://open.spotify.com/artist/0000000000000000000002"
        }]
    });
    let album_playlist_id = import_playlist(
        &hito,
        &actor,
        &server,
        &installed,
        "spotify:album:2",
        "s4",
        album_first,
    )
    .await;
    let album_detail = hito
        .collection
        .playlist(&actor, &album_playlist_id)
        .await
        .unwrap();
    let album_release_id = album_detail.entries[0].release_id.clone().unwrap();
    import_playlist(
        &hito,
        &actor,
        &server,
        &installed,
        "spotify:track:2",
        "s5",
        song_second,
    )
    .await;
    let album_after_song = hito
        .collection
        .playlist(&actor, &album_playlist_id)
        .await
        .unwrap();
    assert_eq!(
        album_after_song.entries[0].release_id.as_deref(),
        Some(album_release_id.as_str())
    );
}
