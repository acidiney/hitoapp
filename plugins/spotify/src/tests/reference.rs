use super::Server;
use crate::{Config, router};
use axum::{Router, http::StatusCode};
use serde_json::json;
use std::{
    sync::{
        Arc,
        atomic::{AtomicUsize, Ordering},
    },
    time::Duration,
};

#[tokio::test]
async fn noncanonical_playlist_references_are_rejected_without_an_upstream_request() {
    let calls = Arc::new(AtomicUsize::new(0));
    let observed = calls.clone();
    let spotify = Server::start(Router::new().fallback(move || {
        let observed = observed.clone();
        async move {
            observed.fetch_add(1, Ordering::SeqCst);
            StatusCode::INTERNAL_SERVER_ERROR
        }
    }))
    .await;
    let plugin = Server::start(
        router(Config {
            public_base: spotify.url.clone(),
            query_endpoint: spotify.url.join("pathfinder/v2/query").unwrap(),
        })
        .unwrap(),
    )
    .await;
    let client = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(3))
        .build()
        .unwrap();

    for (case, reference) in [
        (
            "explicit default port",
            "https://open.spotify.com:443/playlist/0000000000000000000001",
        ),
        (
            "literal dot segment",
            "https://open.spotify.com/artist/../playlist/0000000000000000000001",
        ),
        (
            "encoded dot segment",
            "https://open.spotify.com/artist/%2e%2e/playlist/0000000000000000000001",
        ),
        (
            "scheme and host case",
            "HTTPS://OPEN.SPOTIFY.COM/playlist/0000000000000000000001",
        ),
        (
            "backslashes",
            r"https:\\open.spotify.com\playlist\0000000000000000000001",
        ),
        (
            "unrelated host",
            "https://spotify.example/playlist/0000000000000000000001",
        ),
        (
            "fragment",
            "https://open.spotify.com/playlist/0000000000000000000001#fixture",
        ),
        (
            "credentials",
            "https://fixture@open.spotify.com/playlist/0000000000000000000001",
        ),
    ] {
        let response = client
            .post(plugin.url.join("v1/playlists/detail").unwrap())
            .json(&json!({"kind": "reference", "reference": reference}))
            .send()
            .await
            .unwrap();

        assert_eq!(
            response.status(),
            StatusCode::BAD_REQUEST,
            "reference case: {case}; upstream calls: {}",
            calls.load(Ordering::SeqCst)
        );
        assert_eq!(
            response.json::<serde_json::Value>().await.unwrap(),
            json!({
                "error": "The playlist request is invalid"
            })
        );
        assert_eq!(calls.load(Ordering::SeqCst), 0, "reference case: {case}");
    }
}

#[test]
fn shared_playlist_album_and_track_links_resolve_to_their_resource_kind() {
    use crate::public::{ResourceKind, ResourceRef};
    let id = "37i9dQZF1DXcBWIGoYBM5M";
    for (reference, kind) in [
        (
            format!("https://open.spotify.com/playlist/{id}"),
            ResourceKind::Playlist,
        ),
        (
            format!("https://open.spotify.com/playlist/{id}?si=a1b2c3d4e5f6"),
            ResourceKind::Playlist,
        ),
        (
            format!("https://open.spotify.com/intl-pt/playlist/{id}"),
            ResourceKind::Playlist,
        ),
        (
            format!("https://open.spotify.com/intl-pt/playlist/{id}?si=a1b2c3d4e5f6"),
            ResourceKind::Playlist,
        ),
        (
            format!("https://open.spotify.com/intl-pt-br/playlist/{id}"),
            ResourceKind::Playlist,
        ),
        (format!("spotify:playlist:{id}"), ResourceKind::Playlist),
        (
            format!("https://open.spotify.com/album/{id}"),
            ResourceKind::Album,
        ),
        (
            format!("https://open.spotify.com/album/{id}?si=a1b2c3d4e5f6"),
            ResourceKind::Album,
        ),
        (
            format!("https://open.spotify.com/intl-pt/album/{id}"),
            ResourceKind::Album,
        ),
        (
            format!("https://open.spotify.com/intl-pt-br/album/{id}?si=a1b2c3d4e5f6"),
            ResourceKind::Album,
        ),
        (format!("spotify:album:{id}"), ResourceKind::Album),
        (
            format!("https://open.spotify.com/track/{id}"),
            ResourceKind::Track,
        ),
        (
            format!("https://open.spotify.com/track/{id}?si=a1b2c3d4e5f6"),
            ResourceKind::Track,
        ),
        (
            format!("https://open.spotify.com/intl-pt/track/{id}"),
            ResourceKind::Track,
        ),
        (
            format!("https://open.spotify.com/intl-pt-br/track/{id}?si=a1b2c3d4e5f6"),
            ResourceKind::Track,
        ),
        (format!("spotify:track:{id}"), ResourceKind::Track),
    ] {
        assert_eq!(
            crate::public::parse_reference(&reference).ok(),
            Some(ResourceRef {
                kind,
                id: id.to_owned(),
            }),
            "{reference}"
        );
    }
    for reference in [
        format!("https://open.spotify.com/intl-/playlist/{id}"),
        format!("https://open.spotify.com/intl-PT/playlist/{id}"),
        format!("https://open.spotify.com/intl-pt/x/playlist/{id}"),
        format!("https://open.spotify.com/intl-toolongcode/playlist/{id}"),
        format!("https://open.spotify.com/intl-/album/{id}"),
        format!("https://open.spotify.com/intl-PT/track/{id}"),
        format!("https://open.spotify.com/intl-pt/x/album/{id}"),
        format!("https://open.spotify.com/artist/{id}"),
        format!("https://open.spotify.com/episode/{id}"),
        format!("spotify:playlist:{id}:extra"),
        format!("spotify:album:{id}:extra"),
        format!("spotify:track:{id}:extra"),
        format!("spotify:artist:{id}"),
    ] {
        assert!(
            crate::public::parse_reference(&reference).is_err(),
            "{reference}"
        );
    }
    assert_eq!(
        crate::public::parse_canonical(id).ok(),
        Some(ResourceRef {
            kind: ResourceKind::Playlist,
            id: id.to_owned(),
        })
    );
    assert_eq!(
        crate::public::parse_canonical(&format!("spotify:album:{id}")).ok(),
        Some(ResourceRef {
            kind: ResourceKind::Album,
            id: id.to_owned(),
        })
    );
    assert_eq!(
        crate::public::parse_canonical(&format!("spotify:track:{id}")).ok(),
        Some(ResourceRef {
            kind: ResourceKind::Track,
            id: id.to_owned(),
        })
    );
    assert!(crate::public::parse_canonical(&format!("spotify:playlist:{id}")).is_err());
    assert!(crate::public::parse_canonical("short").is_err());
}
