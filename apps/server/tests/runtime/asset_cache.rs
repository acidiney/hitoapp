use axum::{
    Router,
    body::Body,
    http::{HeaderMap, Method, Request, StatusCode},
};
use hito_server::RuntimeConfig;
use http_body_util::BodyExt;
use serde_json::Value;
use std::{
    path::{Path, PathBuf},
    time::{Duration, SystemTime},
};
use tower::ServiceExt;

const KEPT: &str = "public, max-age=31536000, immutable";
const NOT_KEPT: &str = "private, no-store";
const LONG_AGO: &str = "Sat, 01 Jan 2000 00:00:00 GMT";
const FAR_AHEAD: &str = "Fri, 01 Jan 2100 00:00:00 GMT";

struct Answer {
    status: StatusCode,
    headers: HeaderMap,
    body: Vec<u8>,
}

impl Answer {
    fn cache_control(&self) -> &str {
        self.headers["cache-control"].to_str().unwrap()
    }
}

fn web(directory: &Path, files: &[(&str, &str)]) -> PathBuf {
    let web = directory.join("web");
    std::fs::create_dir_all(web.join("assets")).unwrap();
    for (name, contents) in files {
        std::fs::write(web.join("assets").join(name), contents).unwrap();
    }
    web
}

async fn start(directory: &Path, files: &[(&str, &str)]) -> Router {
    let config = RuntimeConfig::load(
        directory.join("hito.db"),
        directory.join("music"),
        web(directory, files),
        None,
    )
    .await
    .unwrap();
    let services = hito_core::open(config.core).await.unwrap();
    hito_server::router_with_config(services, config.http)
}

async fn send(app: &Router, method: Method, path: &str, headers: &[(&str, &str)]) -> Answer {
    let mut request = Request::builder().method(method).uri(path);
    for (name, value) in headers {
        request = request.header(*name, *value);
    }
    let response = app
        .clone()
        .oneshot(request.body(Body::empty()).unwrap())
        .await
        .unwrap();
    Answer {
        status: response.status(),
        headers: response.headers().clone(),
        body: response
            .into_body()
            .collect()
            .await
            .unwrap()
            .to_bytes()
            .to_vec(),
    }
}

async fn get(app: &Router, path: &str) -> Answer {
    send(app, Method::GET, path, &[]).await
}

async fn version(app: &Router) -> String {
    let page = send(app, Method::GET, "/", &[("x-inertia", "true")]).await;
    let page: Value = serde_json::from_slice(&page.body).unwrap();
    page["version"].as_str().unwrap().to_owned()
}

#[tokio::test]
async fn a_page_links_app_files_that_a_browser_keeps_until_the_next_version() {
    let directory = tempfile::tempdir().unwrap();
    let app = start(
        directory.path(),
        &[("app.js", "export {};\n"), ("app.css", "body{}\n")],
    )
    .await;
    let page = get(&app, "/").await;
    assert_eq!(page.status, StatusCode::OK);
    assert_eq!(page.cache_control(), NOT_KEPT);
    let html = String::from_utf8(page.body).unwrap();
    let version = version(&app).await;
    let script = format!("/assets/app.js?v={version}");
    let styles = format!("/assets/app.css?v={version}");
    assert!(html.contains(&format!(
        r#"<script type="module" src="{script}"></script>"#
    )));
    assert!(html.contains(&format!(r#"<link rel="stylesheet" href="{styles}">"#)));
    for (path, contents) in [(script, "export {};\n"), (styles, "body{}\n")] {
        for method in [Method::GET, Method::HEAD] {
            let answer = send(&app, method.clone(), &path, &[]).await;
            assert_eq!(answer.status, StatusCode::OK, "{method} {path}");
            assert_eq!(answer.cache_control(), KEPT, "{method} {path}");
            assert_eq!(answer.headers["x-content-type-options"], "nosniff");
            let expected = if method == Method::HEAD { "" } else { contents };
            assert_eq!(answer.body, expected.as_bytes(), "{method} {path}");
        }
    }
}

#[tokio::test]
async fn the_version_changes_with_either_app_file_and_returns_with_the_old_files() {
    let mut versions = Vec::new();
    for files in [
        [("app.js", "one"), ("app.css", "one")],
        [("app.js", "two"), ("app.css", "one")],
        [("app.js", "one"), ("app.css", "two")],
        [("app.js", "one"), ("app.css", "one")],
    ] {
        let directory = tempfile::tempdir().unwrap();
        versions.push(version(&start(directory.path(), &files).await).await);
    }
    assert_ne!(versions[0], versions[1]);
    assert_ne!(versions[0], versions[2]);
    assert_ne!(versions[1], versions[2]);
    assert_eq!(versions[0], versions[3]);
}

#[tokio::test]
async fn files_named_after_their_contents_are_kept() {
    let names = [
        "Dialog-DKgo1Q5E.js",
        "figtree-latin-ext-wght-normal-DCwSJGxG.woff2",
        "figtree-latin-wght-normal-D_ZTVpCC.woff2",
        "hito-mark-on-light-Cn_jYV-B.svg",
        "first-open-DoHvWoRP.js",
    ];
    let directory = tempfile::tempdir().unwrap();
    let mut files = vec![("app.js", "export {};\n")];
    files.extend(names.map(|name| (name, "contents")));
    let app = start(directory.path(), &files).await;
    for name in names {
        let answer = get(&app, &format!("/assets/{name}")).await;
        assert_eq!(answer.status, StatusCode::OK, "{name}");
        assert_eq!(answer.cache_control(), KEPT, "{name}");
        assert_eq!(answer.body, b"contents", "{name}");
    }
}

#[tokio::test]
async fn anything_whose_address_does_not_name_its_contents_is_not_kept() {
    let directory = tempfile::tempdir().unwrap();
    let app = start(
        directory.path(),
        &[
            ("app.js", "export {};\n"),
            ("app.css", "body{}\n"),
            ("Dialog-DKgo1Q5E.js", "export {};\n"),
            ("hito-wordmark.svg", "<svg/>"),
            ("first-open.js", "export {};\n"),
            ("DKgo1Q5E.js", "export {};\n"),
            ("chunk-DKgo1Q5.js", "export {};\n"),
            ("chunk-DKgo1Q5E", "export {};\n"),
        ],
    )
    .await;
    let current = version(&app).await;
    for (path, status) in [
        ("/assets/app.js".to_owned(), StatusCode::OK),
        ("/assets/app.css".into(), StatusCode::OK),
        ("/assets/app.js?v=".into(), StatusCode::OK),
        ("/assets/app.js?v=older".into(), StatusCode::OK),
        ("/assets/app.css?v=newer".into(), StatusCode::OK),
        (format!("/assets/app.js?v={current}0"), StatusCode::OK),
        (
            format!("/assets/app.js?v={current}&v=older"),
            StatusCode::OK,
        ),
        (format!("/assets/app.js?{current}"), StatusCode::OK),
        (
            format!("/assets/hito-wordmark.svg?v={current}"),
            StatusCode::OK,
        ),
        ("/assets/hito-wordmark.svg".into(), StatusCode::OK),
        ("/assets/first-open.js".into(), StatusCode::OK),
        ("/assets/DKgo1Q5E.js".into(), StatusCode::OK),
        ("/assets/chunk-DKgo1Q5.js".into(), StatusCode::OK),
        ("/assets/chunk-DKgo1Q5E".into(), StatusCode::OK),
        ("/assets/Dialog-Bq7Zx0Lw.js".into(), StatusCode::NOT_FOUND),
        (
            format!("/assets/Dialog-Bq7Zx0Lw.js?v={current}"),
            StatusCode::NOT_FOUND,
        ),
        ("/assets/".into(), StatusCode::NOT_FOUND),
        (format!("/library?v={current}"), StatusCode::OK),
        (format!("/api/v1/me?v={current}"), StatusCode::UNAUTHORIZED),
    ] {
        for method in [Method::GET, Method::HEAD] {
            let answer = send(&app, method.clone(), &path, &[]).await;
            assert_eq!(answer.status, status, "{method} {path}");
            assert_eq!(answer.cache_control(), NOT_KEPT, "{method} {path}");
        }
    }
}

#[tokio::test]
async fn a_missing_stylesheet_is_not_kept_under_the_current_version() {
    let directory = tempfile::tempdir().unwrap();
    let app = start(directory.path(), &[("app.js", "export {};\n")]).await;
    let answer = get(&app, &format!("/assets/app.css?v={}", version(&app).await)).await;
    assert_eq!(answer.status, StatusCode::NOT_FOUND);
    assert_eq!(answer.cache_control(), NOT_KEPT);
}

#[tokio::test]
async fn an_interrupted_download_resumes_only_when_the_address_names_the_same_contents() {
    let directory = tempfile::tempdir().unwrap();
    let app = start(
        directory.path(),
        &[
            ("app.js", "0123456789"),
            ("Dialog-DKgo1Q5E.js", "abcdefghij"),
        ],
    )
    .await;
    let current = version(&app).await;
    for (path, rest) in [
        (format!("/assets/app.js?v={current}"), "456789"),
        ("/assets/Dialog-DKgo1Q5E.js".into(), "efghij"),
    ] {
        let resumed = send(
            &app,
            Method::GET,
            &path,
            &[("range", "bytes=4-"), ("if-range", LONG_AGO)],
        )
        .await;
        assert_eq!(resumed.status, StatusCode::PARTIAL_CONTENT, "{path}");
        assert_eq!(resumed.headers["content-range"], "bytes 4-9/10");
        assert_eq!(resumed.cache_control(), KEPT, "{path}");
        assert_eq!(resumed.body, rest.as_bytes(), "{path}");
    }
    for path in ["/assets/app.js?v=older", "/assets/app.js"] {
        let whole = send(
            &app,
            Method::GET,
            path,
            &[("range", "bytes=4-"), ("if-range", LONG_AGO)],
        )
        .await;
        assert_eq!(whole.status, StatusCode::OK, "{path}");
        assert_eq!(whole.cache_control(), NOT_KEPT, "{path}");
        assert_eq!(whole.body, b"0123456789", "{path}");
    }
}

#[tokio::test]
async fn an_unchanged_answer_keeps_the_policy_of_the_file_it_confirms() {
    let directory = tempfile::tempdir().unwrap();
    let app = start(directory.path(), &[("app.js", "export {};\n")]).await;
    let current = version(&app).await;
    for (path, policy) in [
        (format!("/assets/app.js?v={current}"), KEPT),
        ("/assets/app.js?v=older".into(), NOT_KEPT),
        ("/assets/app.js".into(), NOT_KEPT),
    ] {
        let answer = send(
            &app,
            Method::GET,
            &path,
            &[("if-modified-since", FAR_AHEAD)],
        )
        .await;
        assert_eq!(answer.status, StatusCode::NOT_MODIFIED, "{path}");
        assert_eq!(answer.cache_control(), policy, "{path}");
    }
}

#[tokio::test]
async fn files_replaced_under_a_running_server_are_not_kept_as_the_version_it_started_with() {
    let directory = tempfile::tempdir().unwrap();
    let app = start(
        directory.path(),
        &[("app.js", "0123456789"), ("app.css", "body{}\n")],
    )
    .await;
    let path = format!("/assets/app.js?v={}", version(&app).await);
    assert_eq!(get(&app, &path).await.cache_control(), KEPT);
    let script = directory.path().join("web/assets/app.js");
    std::fs::write(&script, "abcdefghij").unwrap();
    std::fs::File::options()
        .write(true)
        .open(&script)
        .unwrap()
        .set_modified(SystemTime::now() - Duration::from_secs(86_400))
        .unwrap();
    let replaced = send(&app, Method::GET, &path, &[("range", "bytes=4-")]).await;
    assert_eq!(replaced.status, StatusCode::OK);
    assert_eq!(replaced.cache_control(), NOT_KEPT);
    assert_eq!(replaced.body, b"abcdefghij");
}
