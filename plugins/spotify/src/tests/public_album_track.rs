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

    for (reference, expected) in [
        (
            format!("spotify:album:{ALBUM_ID}"),
            "Spotify does not serve this album to a public link, so it cannot be imported",
        ),
        (
            format!("spotify:track:{TRACK_ID}"),
            "Spotify does not serve this song to a public link, so it cannot be imported",
        ),
    ] {
        let response = client
            .post(plugin.url.join("v1/playlists/detail").unwrap())
            .json(&json!({"kind": "reference", "reference": reference}))
            .send()
            .await
            .unwrap();
        assert_eq!(response.status(), StatusCode::UNPROCESSABLE_ENTITY);
        let body = response.json::<Value>().await.unwrap();
        assert_eq!(body["error"].as_str(), Some(expected));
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

#[tokio::test]
async fn album_handles_empty_tracks_subtitle_fallback_and_repeated_track_ids() {
    let repeated_id = "0000000000000000000050";
    let unique_id = "0000000000000000000051";
    let empty_id = "0000000000000000000052";
    let conflict_id = "0000000000000000000053";
    let upstream = Server::start(Router::new().route(
        "/embed/album/{id}",
        get(move |Path(id): Path<String>| async move {
            match id.as_str() {
                s if s == empty_id => embed_html(album_entity(&id, json!([]))),
                s if s == conflict_id => embed_html(album_entity(
                    &id,
                    json!([
                        {
                            "uri": format!("spotify:track:{repeated_id}"),
                            "title": "Version A",
                            "subtitle": "Artist",
                            "duration": 100_000,
                            "entityType": "track"
                        },
                        {
                            "uri": format!("spotify:track:{repeated_id}"),
                            "title": "Version B",
                            "subtitle": "Artist",
                            "duration": 100_000,
                            "entityType": "track"
                        }
                    ]),
                )),
                _ => embed_html(album_entity(
                    &id,
                    json!([
                        {
                            "uri": "spotify:episode:0000000000000000000099",
                            "title": "Intro episode",
                            "subtitle": "Host",
                            "duration": 10_000,
                            "entityType": "episode"
                        },
                        {
                            "uri": format!("spotify:track:{repeated_id}"),
                            "title": "Repeated track",
                            "subtitle": "   ",
                            "duration": 150_000,
                            "entityType": "track"
                        },
                        {
                            "uri": format!("spotify:track:{unique_id}"),
                            "title": "Unique track",
                            "duration": 160_000,
                            "entityType": "track"
                        },
                        {
                            "uri": format!("spotify:track:{repeated_id}"),
                            "title": "Repeated track",
                            "subtitle": null,
                            "duration": 150_000,
                            "entityType": "track"
                        }
                    ]),
                )),
            }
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
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    let empty = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:album:{empty_id}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(empty.status(), StatusCode::OK);
    let empty_album = empty.json::<ProviderPlaylist>().await.unwrap();
    assert_eq!(empty_album.total_count, 0);
    assert!(
        read_page(&client, &plugin, &empty_album, None)
            .await
            .items
            .is_empty()
    );

    let conflict = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:album:{conflict_id}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(conflict.status(), StatusCode::BAD_GATEWAY);

    let response = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:album:{ALBUM_ID}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    let album = response.json::<ProviderPlaylist>().await.unwrap();
    assert_eq!(album.total_count, 4);
    let page = read_page(&client, &plugin, &album, None).await;
    assert!(matches!(
        page.items[0].item,
        ProviderPlaylistItem::Unknown {}
    ));
    let ProviderPlaylistItem::Recording { recording: first } = &page.items[1].item else {
        panic!("Expected first repeated recording");
    };
    let ProviderPlaylistItem::Recording { recording: second } = &page.items[2].item else {
        panic!("Expected unique recording");
    };
    let ProviderPlaylistItem::Recording { recording: third } = &page.items[3].item else {
        panic!("Expected second repeated recording");
    };
    assert_eq!(first.artist, "Owned album artist");
    assert_eq!(first.track_number, None);
    assert_eq!(second.artist, "Owned album artist");
    assert_eq!(second.track_number, Some(2));
    assert_eq!(third.artist, "Owned album artist");
    assert_eq!(third.track_number, None);
    assert!(first == third);
}

#[tokio::test]
async fn track_deduplicates_artist_urls_and_handles_more_than_sixteen_artists() {
    let dup_id = "0000000000000000000060";
    let many_id = "0000000000000000000061";
    let upstream = Server::start(Router::new().route(
        "/embed/track/{id}",
        get(move |Path(id): Path<String>| async move {
            let artists = if id == dup_id {
                json!([
                    {"name": "Main Artist", "uri": "spotify:artist:0000000000000000000001"},
                    {"name": "Main Artist", "uri": "spotify:artist:0000000000000000000001"}
                ])
            } else {
                json!((1..=17)
                    .map(|n| json!({"name": format!("Artist {n}"), "uri": format!("spotify:artist:{n:022}")}))
                    .collect::<Vec<_>>())
            };
            embed_html(track_entity(&id, "Fixture song", artists))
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
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    let dup_res = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:track:{dup_id}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(dup_res.status(), StatusCode::OK);
    let dup_playlist = dup_res.json::<ProviderPlaylist>().await.unwrap();
    let dup_page = read_page(&client, &plugin, &dup_playlist, None).await;
    let ProviderPlaylistItem::Recording { recording: dup_rec } = &dup_page.items[0].item else {
        panic!("Expected duplicate artist recording");
    };
    assert_eq!(
        dup_rec.artist_urls,
        ["https://open.spotify.com/artist/0000000000000000000001"]
    );
    assert!(dup_rec.artists.is_empty());

    let many_res = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:track:{many_id}")}))
        .send()
        .await
        .unwrap();
    assert_eq!(many_res.status(), StatusCode::OK);
    let many_playlist = many_res.json::<ProviderPlaylist>().await.unwrap();
    let many_page = read_page(&client, &plugin, &many_playlist, None).await;
    let ProviderPlaylistItem::Recording {
        recording: many_rec,
    } = &many_page.items[0].item
    else {
        panic!("Expected many-artist recording");
    };
    assert!(many_rec.artist_urls.is_empty());
    assert!(many_rec.artists.is_empty());
}

#[tokio::test]
async fn embed_deserialization_rejects_oversized_collections() {
    let too_many_tracks = json!(vec![json!({}); hito_plugin_sdk::MAX_PLAYLIST_ITEMS + 1]);
    let too_many_artists = json!(
        (0..33)
            .map(|i| json!({"name": format!("A{i}")}))
            .collect::<Vec<_>>()
    );
    let upstream = Server::start(
        Router::new()
            .route(
                "/embed/album/{id}",
                get(move |Path(id): Path<String>| {
                    let tracks = too_many_tracks.clone();
                    async move { embed_html(album_entity(&id, tracks)) }
                }),
            )
            .route(
                "/embed/track/{id}",
                get(move |Path(id): Path<String>| {
                    let artists = too_many_artists.clone();
                    async move { embed_html(track_entity(&id, "Too many", artists)) }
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
        assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    }
}

#[tokio::test]
async fn real_http_404_returns_404_for_album_and_track() {
    let upstream = Server::start(Router::new().fallback(|| async { StatusCode::NOT_FOUND })).await;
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
        assert_eq!(response.status(), StatusCode::NOT_FOUND);
    }
}

#[tokio::test]
async fn identical_bare_ids_do_not_collide_across_playlist_album_and_track_caches() {
    use super::public_fixture::{PLAYLIST_ID, owned_entry};
    let shared_id = PLAYLIST_ID;
    let fixture = super::public_fixture::Fixture::with_routes(
        vec![owned_entry(0)],
        Router::new()
            .route(
                "/embed/album/{id}",
                get(|Path(id): Path<String>| async move {
                    embed_html(album_entity(&id, json!([album_track(1, "Album song", "Album artist")])))
                }),
            )
            .route(
                "/embed/track/{id}",
                get(|Path(id): Path<String>| async move {
                    embed_html(track_entity(
                        &id,
                        "Standalone song",
                        json!([{"name": "Track artist", "uri": "spotify:artist:0000000000000000000001"}]),
                    ))
                }),
            ),
    )
    .await;
    let plugin = Server::start(
        router(Config {
            public_base: fixture.server.url.clone(),
            query_endpoint: fixture.server.url.join("pathfinder/v2/query").unwrap(),
        })
        .unwrap(),
    )
    .await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    let playlist = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:playlist:{shared_id}")}))
        .send()
        .await
        .unwrap()
        .json::<ProviderPlaylist>()
        .await
        .unwrap();
    let album = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:album:{shared_id}")}))
        .send()
        .await
        .unwrap()
        .json::<ProviderPlaylist>()
        .await
        .unwrap();
    let track = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": format!("spotify:track:{shared_id}")}))
        .send()
        .await
        .unwrap()
        .json::<ProviderPlaylist>()
        .await
        .unwrap();

    assert_eq!(playlist.id, shared_id);
    assert_eq!(album.id, format!("spotify:album:{shared_id}"));
    assert_eq!(track.id, format!("spotify:track:{shared_id}"));
    assert_eq!(
        read_page(&client, &plugin, &playlist, None)
            .await
            .items
            .len(),
        1
    );
    let album_page = read_page(&client, &plugin, &album, None).await;
    let track_page = read_page(&client, &plugin, &track, None).await;
    let ProviderPlaylistItem::Recording { recording: album_r } = &album_page.items[0].item else {
        panic!("Expected album recording");
    };
    let ProviderPlaylistItem::Recording { recording: track_r } = &track_page.items[0].item else {
        panic!("Expected track recording");
    };
    assert_eq!(album_r.title, "Album song");
    assert_eq!(track_r.title, "Standalone song");
}

#[tokio::test]
async fn album_and_track_imports_do_not_log_titles_artists_or_references() {
    let secret_title = "PRIVATE_EMBED_TITLE_MARKER";
    let secret_artist = "PRIVATE_EMBED_ARTIST_MARKER";
    let upstream = Server::start(Router::new().route(
        "/embed/track/{id}",
        get(move |Path(id): Path<String>| async move {
            embed_html(track_entity(
                &id,
                secret_title,
                json!([{"name": secret_artist, "uri": "spotify:artist:0000000000000000000001"}]),
            ))
        }),
    ))
    .await;
    let app = router(Config {
        public_base: upstream.url.clone(),
        query_endpoint: upstream.url.join("pathfinder/v2/query").unwrap(),
    })
    .unwrap();
    let captured = Arc::new(Mutex::new(Vec::<u8>::new()));
    let writer = LogBuffer(captured.clone());
    let subscriber = tracing_subscriber::fmt()
        .with_max_level(tracing::Level::TRACE)
        .with_ansi(false)
        .with_writer(move || writer.clone())
        .finish();
    let _guard = tracing::subscriber::set_default(subscriber);
    let plugin = Server::start(app).await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();
    let reference = format!("https://open.spotify.com/track/{TRACK_ID}?si=PRIVATE_QUERY_MARKER");
    let response = client
        .post(plugin.url.join("v1/playlists/detail").unwrap())
        .json(&json!({"kind": "reference", "reference": reference}))
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    let logs = String::from_utf8(captured.lock().unwrap().clone()).unwrap();
    assert!(!logs.contains(secret_title));
    assert!(!logs.contains(secret_artist));
    assert!(!logs.contains("PRIVATE_QUERY_MARKER"));
    assert!(!logs.contains(TRACK_ID));
}

#[derive(Clone)]
struct LogBuffer(Arc<Mutex<Vec<u8>>>);

impl std::io::Write for LogBuffer {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        self.0.lock().unwrap().extend_from_slice(buf);
        Ok(buf.len())
    }

    fn flush(&mut self) -> std::io::Result<()> {
        Ok(())
    }
}
