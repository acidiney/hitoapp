use super::identity::{audio, calls, executable, recording, shutdown, source};
use super::{Capture, bounded_body, exchange, https, owned_aac, private, representation};
use crate::{Config, Service};
use axum::http::{Method, StatusCode};

struct Setup {
    directory: tempfile::TempDir,
    original: Vec<u8>,
    cdn: https::Fixture,
    service: Service,
    capture: Capture,
    source: String,
}

async fn setup() -> Setup {
    let directory = tempfile::tempdir().unwrap();
    let original = owned_aac(directory.path());
    let cdn = https::Fixture::start(original.clone()).await;
    let executable = executable(directory.path());
    recording(directory.path(), "HitoTone001", original.len(), &cdn.url());
    let capture = Capture::default();
    let service = Service::with_media_client(Config { executable }, cdn.client());
    let source = source(
        &service.router(),
        &capture.dispatch(),
        "HitoTone001",
        directory.path(),
    )
    .await;
    Setup {
        directory,
        original,
        cdn,
        service,
        capture,
        source,
    }
}

impl Setup {
    async fn play(&self) -> axum::response::Response {
        exchange(
            &self.service.router(),
            &self.capture.dispatch(),
            Method::GET,
            &audio(&self.source),
            None,
            &[],
        )
        .await
    }

    async fn finish(mut self) {
        shutdown(&self.service).await;
        self.cdn.shutdown().await;
    }
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn rejected_stale_link_is_reextracted_and_retried_once() {
    let setup = setup().await;
    setup.cdn.reject(403, 1);
    let response = setup.play().await;
    representation(&response, StatusCode::OK, setup.original.len(), None);
    assert_eq!(
        bounded_body(response).await.as_ref(),
        setup.original.as_slice()
    );
    assert_eq!(calls(setup.directory.path()).len(), 2);
    assert_eq!(setup.cdn.received().len(), 2);
    let output = setup.capture.0.text();
    assert!(output.contains("event\":\"youtube_upstream_rejected\""));
    assert!(output.contains("status\":403"));
    assert!(output.contains("status_class\":\"client_error\""));
    assert!(!output.contains("googlevideo.com"));
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn changed_validator_across_extractions_still_plays() {
    let setup = setup().await;
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::OK);
    bounded_body(response).await;
    setup.cdn.change_etag("owned-aac-from-another-edge");
    let response = setup.play().await;
    representation(&response, StatusCode::OK, setup.original.len(), None);
    assert_eq!(
        bounded_body(response).await.as_ref(),
        setup.original.as_slice()
    );
    assert_eq!(calls(setup.directory.path()).len(), 2);
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::OK);
    bounded_body(response).await;
    assert_eq!(calls(setup.directory.path()).len(), 2);
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn persistent_rejection_retries_once_then_reports_a_bad_gateway() {
    let setup = setup().await;
    setup.cdn.reject(403, 100);
    let before = setup.cdn.received().len();
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    private(&bounded_body(response).await, setup.directory.path());
    assert_eq!(setup.cdn.received().len() - before, 2);
    assert_eq!(calls(setup.directory.path()).len(), 2);
    let output = setup.capture.0.text();
    assert!(output.contains("upstream_rejected"));
    assert!(output.contains("reextracted"));
    assert!(output.contains("status\":403"));
    assert!(output.contains("status_class\":\"client_error\""));
    assert_eq!(output.matches("youtube_upstream_rejected").count(), 2);
    assert!(!output.contains("private-"));
    assert!(!output.contains("googlevideo.com"));
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn redirect_is_reported_and_never_followed() {
    let setup = setup().await;
    setup.cdn.reject(302, 2);
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    private(&bounded_body(response).await, setup.directory.path());
    assert_eq!(setup.cdn.received().len(), 2);
    let output = setup.capture.0.text();
    assert_eq!(output.matches("youtube_upstream_rejected").count(), 2);
    assert!(output.contains("status\":302"));
    assert!(output.contains("status_class\":\"redirect"));
    assert!(!output.contains("redirect-target"));
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn verified_edge_redirect_reuses_the_representation_and_range() {
    let setup = setup().await;
    let target = setup.cdn.url().replace(
        "sig=private-signed-url-sentinel",
        "edge=alternate&sig=private-target",
    );
    setup.cdn.redirect_to(&[&target]);
    setup.cdn.reject(302, 1);
    let response = exchange(
        &setup.service.router(),
        &setup.capture.dispatch(),
        Method::GET,
        &audio(&setup.source),
        Some("bytes=16-47"),
        &[],
    )
    .await;
    let range = format!("bytes 16-47/{}", setup.original.len());
    representation(&response, StatusCode::PARTIAL_CONTENT, 32, Some(&range));
    assert_eq!(
        bounded_body(response).await.as_ref(),
        &setup.original[16..48]
    );
    let received = setup.cdn.received();
    assert_eq!(received.len(), 2);
    assert!(received.iter().all(|request| request.method == "GET"));
    assert!(
        received
            .iter()
            .all(|request| request.headers.get("range").map(String::as_str) == Some("bytes=16-47"))
    );
    assert_eq!(
        received[0].headers.get("host"),
        received[1].headers.get("host")
    );
    assert!(received[1].target.contains("edge=alternate"));
    assert_eq!(calls(setup.directory.path()).len(), 1);
    let output = setup.capture.0.text();
    assert!(output.contains("youtube_audio_edge_relocated"));
    assert!(!output.contains("private-target"));
    assert!(!output.contains("googlevideo.com"));
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn invalid_edge_redirects_use_only_the_bounded_reextraction() {
    let setup = setup().await;
    let valid = setup.cdn.url();
    let length = setup.original.len();
    let cases = [
        valid.replace("id=opaque-media-id", "id=other-media-id"),
        valid.replace("itag=140", "itag=141"),
        valid.replace(&format!("clen={length}"), &format!("clen={}", length + 1)),
        valid.replace("lmt=1730000000000000", "lmt=1730000000000001"),
        valid.replace("&id=opaque-media-id", ""),
        valid.replace("&itag=140", ""),
        valid.replace(&format!("&clen={length}"), ""),
        valid.replace("&lmt=1730000000000000", ""),
        valid.replace(
            "&id=opaque-media-id",
            "&id=opaque-media-id&id=opaque-media-id",
        ),
        valid.replace("/videoplayback?", "/other?"),
        valid.replace("https://", "http://"),
        valid.replace("rr1---sn-hito.googlevideo.com", "example.invalid"),
        valid.replace("https://", "https://listener@"),
        valid.replace(".com/videoplayback?", ".com:444/videoplayback?"),
        format!("/videoplayback?{}", valid.split_once('?').unwrap().1),
        valid.replace("&sig=", "#fragment&sig="),
        valid.replace("expire=", "expire=1&old-expire="),
        valid.replace("&lmt=", "&expire=4102444800&lmt="),
        format!("{}&malformed=%GG", valid),
    ];
    setup.finish().await;

    for location in cases {
        assert_invalid_redirect(&location).await;
    }
    assert_invalid_redirects_with_duplicate_location(&valid).await;
}

async fn assert_invalid_redirect(location: &str) {
    let setup = setup().await;
    setup.cdn.redirect_to(&[location]);
    setup.cdn.reject(302, 2);
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    private(&bounded_body(response).await, setup.directory.path());
    assert_eq!(setup.cdn.received().len(), 2);
    assert_eq!(calls(setup.directory.path()).len(), 2);
    let output = setup.capture.0.text();
    assert!(!output.contains("youtube_audio_edge_relocated"));
    assert!(!output.contains(location));
    setup.finish().await;
}

async fn assert_invalid_redirects_with_duplicate_location(location: &str) {
    let setup = setup().await;
    setup.cdn.redirect_to(&[location, location]);
    setup.cdn.reject(302, 2);
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    assert_eq!(setup.cdn.received().len(), 2);
    assert!(
        !setup
            .capture
            .0
            .text()
            .contains("youtube_audio_edge_relocated")
    );
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn edge_redirect_is_used_once_across_reextraction() {
    let setup = setup().await;
    let target = setup.cdn.url().replace(
        "sig=private-signed-url-sentinel",
        "edge=loop&sig=private-target",
    );
    setup.cdn.redirect_to(&[&target]);
    setup.cdn.reject(302, 3);
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::BAD_GATEWAY);
    assert_eq!(setup.cdn.received().len(), 3);
    assert_eq!(calls(setup.directory.path()).len(), 2);
    let output = setup.capture.0.text();
    assert_eq!(output.matches("youtube_audio_edge_relocated").count(), 1);
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn verified_edge_redirect_preserves_head_requests() {
    let setup = setup().await;
    let target = setup.cdn.url().replace(
        "sig=private-signed-url-sentinel",
        "edge=head&sig=private-target",
    );
    setup.cdn.redirect_to(&[&target]);
    setup.cdn.reject(302, 1);
    let response = exchange(
        &setup.service.router(),
        &setup.capture.dispatch(),
        Method::HEAD,
        &audio(&setup.source),
        None,
        &[],
    )
    .await;
    representation(&response, StatusCode::OK, setup.original.len(), None);
    assert!(bounded_body(response).await.is_empty());
    let received = setup.cdn.received();
    assert_eq!(received.len(), 2);
    assert!(received.iter().all(|request| request.method == "HEAD"));
    assert_eq!(calls(setup.directory.path()).len(), 1);
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn redirected_audio_keeps_the_original_validator_and_reextracts_on_mismatch() {
    let setup = setup().await;
    let first = setup.play().await;
    representation(&first, StatusCode::OK, setup.original.len(), None);
    assert_eq!(
        bounded_body(first).await.as_ref(),
        setup.original.as_slice()
    );
    setup.cdn.change_etag("owned-aac-v2");
    let target = setup.cdn.url().replace(
        "sig=private-signed-url-sentinel",
        "edge=validator&sig=private-target",
    );
    setup.cdn.redirect_to(&[&target]);
    setup.cdn.reject(302, 1);
    let response = setup.play().await;
    representation(&response, StatusCode::OK, setup.original.len(), None);
    assert_eq!(
        bounded_body(response).await.as_ref(),
        setup.original.as_slice()
    );
    assert_eq!(setup.cdn.received().len(), 4);
    assert_eq!(calls(setup.directory.path()).len(), 2);
    let output = setup.capture.0.text();
    assert!(output.contains("youtube_audio_edge_relocated"));
    assert!(output.contains("outcome\":\"validator_changed"));
    assert!(!output.contains("googlevideo.com"));
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn reextraction_that_changes_the_source_identity_stays_not_found() {
    let setup = setup().await;
    setup.cdn.reject(403, 1);
    let changed = setup
        .cdn
        .url()
        .replace("lmt=1730000000000000", "lmt=1730000000000009");
    recording(
        setup.directory.path(),
        "HitoTone001",
        setup.original.len(),
        &changed,
    );
    let before = setup.cdn.received().len();
    let response = setup.play().await;
    assert_eq!(response.status(), StatusCode::NOT_FOUND);
    assert_eq!(setup.cdn.received().len() - before, 1);
    setup.finish().await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn rejected_range_and_head_requests_recover_the_same_way() {
    let setup = setup().await;
    setup.cdn.reject(410, 1);
    let response = exchange(
        &setup.service.router(),
        &setup.capture.dispatch(),
        Method::GET,
        &audio(&setup.source),
        Some("bytes=16-47"),
        &[],
    )
    .await;
    assert_eq!(response.status(), StatusCode::PARTIAL_CONTENT);
    assert_eq!(
        bounded_body(response).await.as_ref(),
        &setup.original[16..48]
    );
    setup.cdn.reject(404, 1);
    let response = exchange(
        &setup.service.router(),
        &setup.capture.dispatch(),
        Method::HEAD,
        &audio(&setup.source),
        None,
        &[],
    )
    .await;
    assert_eq!(response.status(), StatusCode::OK);
    setup.finish().await;
}
