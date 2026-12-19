use super::Server;
use crate::{Config, router};
use axum::{
    Router,
    extract::Path,
    http::{HeaderMap, StatusCode},
    response::Html,
    routing::get,
};
use hito_plugin_sdk::{
    ARTWORK_PATH, ArtworkEntity, ArtworkRequest, PlaylistItemsRequest, PlaylistPage,
    ProviderPlaylist, ProviderPlaylistItem,
};
use serde_json::{Value, json};
use std::{
    sync::{Arc, Mutex, OnceLock},
    time::Duration,
};

const ALBUM_ID: &str = "0000000000000000000010";
const TRACK_ID: &str = "0000000000000000000011";
const IMAGE: &[u8] = include_bytes!("fixtures/artwork.png");

fn embed_html(entity: Value) -> Html<String> {
    let bootstrap = json!({
        "props": {"pageProps": {"state": {"data": {"entity": entity}}}}
    });
    Html(format!(
        "<!doctype html><script id=\"__NEXT_DATA__\" type=\"application/json\">{bootstrap}</script>"
    ))
}

fn album_entity(id: &str, tracks: Value) -> Value {
    json!({
        "type": "album",
        "id": id,
        "uri": format!("spotify:album:{id}"),
        "name": "Owned fixture album",
        "subtitle": "Owned album artist",
        "trackList": tracks
    })
}

fn album_track(number: u64, title: &str, subtitle: &str) -> Value {
    json!({
        "uri": format!("spotify:track:{number:022}"),
        "title": title,
        "subtitle": subtitle,
        "duration": 180_000 + number * 1000,
        "entityType": "track"
    })
}

fn track_entity(id: &str, title: &str, artists: Value) -> Value {
    json!({
        "type": "track",
        "id": id,
        "uri": format!("spotify:track:{id}"),
        "name": title,
        "artists": artists,
        "duration": 204_000
    })
}

async fn read_page(
    client: &reqwest::Client,
    plugin: &Server,
    playlist: &ProviderPlaylist,
    cursor: Option<String>,
) -> PlaylistPage {
    let request = PlaylistItemsRequest {
        playlist_id: playlist.id.clone(),
        snapshot: playlist.snapshot.clone(),
        cursor,
        limit: 100,
    };
    request.validate().unwrap();
    let response = client
        .post(plugin.url.join("v1/playlists/items").unwrap())
        .json(&request)
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    let page = response.json::<PlaylistPage>().await.unwrap();
    page.validate(request.limit).unwrap();
    assert_eq!(page.playlist_id, playlist.id);
    assert_eq!(page.snapshot, playlist.snapshot);
    page
}

#[tokio::test]
async fn public_album_link_imports_ordered_tracks_without_query_requests_or_caller_credentials() {
    let calls = Arc::new(Mutex::new(Vec::<String>::new()));
    let embed_calls = calls.clone();
    let query_calls = calls.clone();
    let upstream = Server::start(
        Router::new()
            .route(
                "/embed/album/{id}",
                get(move |headers: HeaderMap, Path(id): Path<String>| {
                    let calls = embed_calls.clone();
                    async move {
                        assert!(headers.get("authorization").is_none());
                        assert!(headers.get("cookie").is_none());
                        calls.lock().unwrap().push(format!("embed:album:{id}"));
                        embed_html(album_entity(
                            &id,
                            json!([
                                album_track(1, "First track", "Owned album artist"),
                                album_track(2, "Second track", "Artist A,\u{00a0}Artist B"),
                            ]),
                        ))
                    }
                }),
            )
            .fallback(move || {
                let calls = query_calls.clone();
                async move {
                    calls.lock().unwrap().push("unexpected".to_owned());
                    StatusCode::INTERNAL_SERVER_ERROR
                }
            }),
    )
    .await;
    let plugin = Server::start(
        router(Config {
            public_base: upstream.url.clone(),
            query_endpoint: upstream.url.join("pathfinder/v2/query").unwrap(),
        })
        .unwrap(),
    )
    .await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    let response = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .bearer_auth("owned-caller-token")
        .header("cookie", "owned-cookie=value")
        .json(&json!({
            "kind": "reference",
            "reference": format!("https://open.spotify.com/intl-pt/album/{ALBUM_ID}?si=ownedtracking")
        }))
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    let album = response.json::<ProviderPlaylist>().await.unwrap();
    album.validate().unwrap();
    assert_eq!(album.id, format!("spotify:album:{ALBUM_ID}"));
    assert_eq!(album.name, "Owned fixture album");
    assert_eq!(album.total_count, 2);
    assert_eq!(album.attribution.label, "Spotify");

    let page = read_page(&client, &plugin, &album, None).await;
    assert_eq!(page.items.len(), 2);
    assert!(page.next_cursor.is_none());

    let ProviderPlaylistItem::Recording { recording: first } = &page.items[0].item else {
        panic!("Expected first track recording");
    };
    assert_eq!(first.id, format!("{:022}", 1));
    assert_eq!(first.title, "First track");
    assert_eq!(first.artist, "Owned album artist");
    assert_eq!(first.duration_ms, Some(181_000));
    assert_eq!(first.track_number, Some(1));
    assert_eq!(first.disc_number, None);
    assert!(first.artist_urls.is_empty());
    assert!(first.artists.is_empty());
    let release = first.release.as_ref().expect("Expected album release");
    assert_eq!(release.id, ALBUM_ID);
    assert_eq!(release.title, "Owned fixture album");
    assert_eq!(release.artist.as_deref(), Some("Owned album artist"));

    let ProviderPlaylistItem::Recording { recording: second } = &page.items[1].item else {
        panic!("Expected second track recording");
    };
    assert_eq!(second.id, format!("{:022}", 2));
    assert_eq!(second.title, "Second track");
    assert_eq!(second.artist, "Artist A, Artist B");
    assert_eq!(second.track_number, Some(2));
    assert_eq!(second.duration_ms, Some(182_000));

    let canonical = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "canonical", "playlist_id": format!("spotify:album:{ALBUM_ID}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(canonical.status(), StatusCode::OK);
    let refreshed = canonical.json::<ProviderPlaylist>().await.unwrap();
    assert_eq!(refreshed.id, album.id);
    assert_eq!(refreshed.snapshot, album.snapshot);
    assert_eq!(
        *calls.lock().unwrap(),
        [
            format!("embed:album:{ALBUM_ID}"),
            format!("embed:album:{ALBUM_ID}")
        ]
    );
}

#[tokio::test]
async fn public_album_preserves_unknown_entries_and_rejects_malformed_tracks() {
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();
    for malformed in [false, true] {
        let mut entry = album_track(1, "Valid track", "Owned artist");
        if malformed {
            entry["uri"] = json!("spotify:artist:0000000000000000000001");
        }
        let tracks = json!([
            entry,
            {
                "uri": "spotify:episode:0000000000000000000099",
                "title": "Unsupported episode",
                "subtitle": "Owned host",
                "duration": 90_000,
                "entityType": "episode"
            }
        ]);
        let upstream = Server::start(Router::new().route(
            "/embed/album/{id}",
            get(move |Path(id): Path<String>| {
                let tracks = tracks.clone();
                async move { embed_html(album_entity(&id, tracks)) }
            }),
        ))
        .await;
        let plugin = Server::start(
            router(Config {
                public_base: upstream.url.clone(),
                query_endpoint: upstream.url.join("pathfinder/v2/query").unwrap(),
            })
            .unwrap(),
        )
        .await;
        let response = client
            .post(plugin.url.join("v1/playlists/detail").unwrap())
            .json(&json!({"kind": "canonical", "playlist_id": format!("spotify:album:{ALBUM_ID}")}))
            .send()
            .await
            .unwrap();
        if malformed {
            assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
            assert_eq!(
                response.json::<Value>().await.unwrap(),
                json!({"error": "Spotify returned an invalid playlist response"})
            );
        } else {
            assert_eq!(response.status(), StatusCode::OK);
            let album = response.json::<ProviderPlaylist>().await.unwrap();
            assert_eq!(album.total_count, 2);
            let page = read_page(&client, &plugin, &album, None).await;
            assert!(matches!(
                page.items[0].item,
                ProviderPlaylistItem::Recording { .. }
            ));
            assert!(matches!(
                page.items[1].item,
                ProviderPlaylistItem::Unknown {}
            ));
        }
    }
}

#[tokio::test]
async fn public_track_link_imports_single_recording_with_artist_credits_and_urls() {
    let calls = Arc::new(Mutex::new(Vec::<String>::new()));
    let embed_calls = calls.clone();
    let query_calls = calls.clone();
    let upstream = Server::start(
        Router::new()
            .route(
                "/embed/track/{id}",
                get(move |headers: HeaderMap, Path(id): Path<String>| {
                    let calls = embed_calls.clone();
                    async move {
                        assert!(headers.get("authorization").is_none());
                        assert!(headers.get("cookie").is_none());
                        calls.lock().unwrap().push(format!("embed:track:{id}"));
                        embed_html(track_entity(
                            &id,
                            "Single fixture (feat. Guest Artist)",
                            json!([
                                {"name": "Main Artist", "uri": "spotify:artist:0000000000000000000001"},
                                {"name": "Guest Artist", "uri": "spotify:artist:0000000000000000000002"}
                            ]),
                        ))
                    }
                }),
            )
            .fallback(move || {
                let calls = query_calls.clone();
                async move {
                    calls.lock().unwrap().push("unexpected".to_owned());
                    StatusCode::INTERNAL_SERVER_ERROR
                }
            }),
    )
    .await;
    let plugin = Server::start(
        router(Config {
            public_base: upstream.url.clone(),
            query_endpoint: upstream.url.join("pathfinder/v2/query").unwrap(),
        })
        .unwrap(),
    )
    .await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    let response = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .bearer_auth("owned-caller-token")
        .header("cookie", "owned-cookie=value")
        .json(&json!({
            "kind": "reference",
            "reference": format!("https://open.spotify.com/track/{TRACK_ID}?si=ownedtracking")
        }))
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    let track = response.json::<ProviderPlaylist>().await.unwrap();
    track.validate().unwrap();
    assert_eq!(track.id, format!("spotify:track:{TRACK_ID}"));
    assert_eq!(track.name, "Single fixture (feat. Guest Artist)");
    assert_eq!(track.total_count, 1);
    assert_eq!(track.attribution.label, "Spotify");

    let page = read_page(&client, &plugin, &track, None).await;
    assert_eq!(page.items.len(), 1);
    assert!(page.next_cursor.is_none());
    let ProviderPlaylistItem::Recording { recording } = &page.items[0].item else {
        panic!("Expected single recording");
    };
    assert_eq!(recording.id, TRACK_ID);
    assert_eq!(recording.title, "Single fixture (feat. Guest Artist)");
    assert_eq!(recording.artist, "Main Artist, Guest Artist");
    assert_eq!(recording.duration_ms, Some(204_000));
    assert!(recording.release.is_none());
    assert_eq!(recording.disc_number, None);
    assert_eq!(recording.track_number, None);
    assert_eq!(
        recording.artist_urls,
        [
            "https://open.spotify.com/artist/0000000000000000000001",
            "https://open.spotify.com/artist/0000000000000000000002",
        ]
    );
    assert_eq!(recording.artists.len(), 2);
    assert!(matches!(
        recording.artists[0].role,
        hito_plugin_sdk::CreditRole::Main
    ));
    assert!(matches!(
        recording.artists[1].role,
        hito_plugin_sdk::CreditRole::Featured
    ));

    let canonical = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "canonical", "playlist_id": format!("spotify:track:{TRACK_ID}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(canonical.status(), StatusCode::OK);
    assert_eq!(
        *calls.lock().unwrap(),
        [
            format!("embed:track:{TRACK_ID}"),
            format!("embed:track:{TRACK_ID}")
        ]
    );
}

#[tokio::test]
async fn album_and_track_not_found_and_wrong_entity_fail_explicitly() {
    let upstream = Server::start(
        Router::new()
            .route(
                "/embed/album/{id}",
                get(|Path(id): Path<String>| async move {
                    if id == ALBUM_ID {
                        Html("<!doctype html><script id=\"__NEXT_DATA__\" type=\"application/json\">{\"props\":{\"pageProps\":{\"status\":404,\"title\":\"Page not found\"}}}</script>".to_owned())
                    } else {
                        embed_html(track_entity(
                            &id,
                            "Wrong entity",
                            json!([{"name": "Artist", "uri": "spotify:artist:0000000000000000000001"}]),
                        ))
                    }
                }),
            )
            .route(
                "/embed/track/{id}",
                get(|Path(id): Path<String>| async move {
                    if id == TRACK_ID {
                        Html("<!doctype html><script id=\"__NEXT_DATA__\" type=\"application/json\">{\"props\":{\"pageProps\":{\"status\":404,\"title\":\"Page not found\"}}}</script>".to_owned())
                    } else {
                        embed_html(album_entity(&id, json!([])))
                    }
                }),
            ),
    )
    .await;
    let plugin = Server::start(
        router(Config {
            public_base: upstream.url.clone(),
            query_endpoint: upstream.url.join("pathfinder/v2/query").unwrap(),
        })
        .unwrap(),
    )
    .await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    for reference in [
        format!("spotify:album:{ALBUM_ID}"),
        format!("spotify:track:{TRACK_ID}"),
    ] {
        let response = client
            .post(plugin.url.join("v1/playlists/detail").unwrap())
            .json(&json!({"kind": "reference", "reference": reference}))
            .send()
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::UNPROCESSABLE_ENTITY);
        let body = response.json::<Value>().await.unwrap();
        assert!(
            body["error"]
                .as_str()
                .unwrap()
                .contains("cannot be imported")
        );
    }

    for reference in [
        "spotify:album:0000000000000000000099",
        "spotify:track:0000000000000000000098",
    ] {
        let response = client
            .post(plugin.url.join("v1/playlists/detail").unwrap())
            .json(&json!({"kind": "reference", "reference": reference}))
            .send()
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    }
}

#[tokio::test]
async fn playlist_artwork_resolves_canonical_album_and_track_ids() {
    let calls = Arc::new(Mutex::new(Vec::<String>::new()));
    let embed_calls = calls.clone();
    let image_url = Arc::new(OnceLock::<String>::new());
    let embedded_url = image_url.clone();
    let upstream = Server::start(
        Router::new()
            .route(
                "/embed/{kind}/{id}",
                get(move |Path((kind, id)): Path<(String, String)>| {
                    let calls = embed_calls.clone();
                    let image_url = embedded_url.clone();
                    async move {
                        calls.lock().unwrap().push(format!("embed:{kind}:{id}"));
                        embed_html(json!({
                            "type": kind,
                            "id": id,
                            "uri": format!("spotify:{kind}:{id}"),
                            "visualIdentity": {
                                "image": [{"url": image_url.get().unwrap(), "maxWidth": 2, "maxHeight": 2}]
                            }
                        }))
                    }
                }),
            )
            .route(
                "/image/{asset}",
                get(|| async { ([("content-type", "image/png")], IMAGE) }),
            ),
    )
    .await;
    image_url
        .set(
            upstream
                .url
                .join(&format!("image/{:040}", 7))
                .unwrap()
                .to_string(),
        )
        .unwrap();
    let plugin = Server::start(
        router(Config {
            public_base: upstream.url.clone(),
            query_endpoint: upstream.url.join("pathfinder/v2/query").unwrap(),
        })
        .unwrap(),
    )
    .await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    for (provider_id, expected_call) in [
        (
            format!("spotify:album:{ALBUM_ID}"),
            format!("embed:album:{ALBUM_ID}"),
        ),
        (
            format!("spotify:track:{TRACK_ID}"),
            format!("embed:track:{TRACK_ID}"),
        ),
    ] {
        let response = client
            .post(plugin.url.join(ARTWORK_PATH).unwrap())
            .json(&ArtworkRequest {
                entity: ArtworkEntity::Playlist,
                provider_id,
            })
            .send()
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::OK);
        assert_eq!(response.headers()["content-type"], "image/png");
        assert_eq!(response.bytes().await.unwrap().as_ref(), IMAGE);
        assert_eq!(
            calls.lock().unwrap().last().map(String::as_str),
            Some(expected_call.as_str())
        );
    }

    let before = calls.lock().unwrap().len();
    for bad_id in [
        format!("spotify:playlist:{ALBUM_ID}"),
        "spotify:album:short".to_owned(),
        "spotify:track:000000000000000000000!".to_owned(),
    ] {
        let response = client
            .post(plugin.url.join(ARTWORK_PATH).unwrap())
            .json(&ArtworkRequest {
                entity: ArtworkEntity::Playlist,
                provider_id: bad_id,
            })
            .send()
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::BAD_REQUEST);
    }
    assert_eq!(calls.lock().unwrap().len(), before);
}
