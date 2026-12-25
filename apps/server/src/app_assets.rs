use crate::Config;
use axum::{
    Extension, Router,
    extract::Request,
    http::{HeaderValue, StatusCode, Uri, header},
    middleware::{self, Next},
    response::Response,
};
use hito_core::Services;
use sha2::{Digest, Sha256};
use std::{io, path::Path, time::SystemTime};
use tower_http::services::ServeDir;

const KEPT: &str = "public, max-age=31536000, immutable";
const APP_FILES: [&str; 2] = ["/assets/app.js", "/assets/app.css"];
const HASH_LENGTH: usize = 8;

#[derive(Clone)]
pub struct AssetVersion {
    digest: String,
    modified: [Option<SystemTime>; 2],
}

impl Default for AssetVersion {
    fn default() -> Self {
        Self {
            digest: "development".into(),
            modified: [None; 2],
        }
    }
}

impl AssetVersion {
    pub(crate) async fn load(web_dir: &Path) -> io::Result<Self> {
        let modified = modified(web_dir).await;
        let script = tokio::fs::read(web_dir.join("assets/app.js")).await?;
        let styles = match tokio::fs::read(web_dir.join("assets/app.css")).await {
            Err(error) if error.kind() == io::ErrorKind::NotFound => Vec::new(),
            styles => styles?,
        };
        let digest = Sha256::new()
            .chain_update(Sha256::digest(script))
            .chain_update(Sha256::digest(styles))
            .finalize();
        Ok(Self {
            digest: format!("{digest:x}"),
            modified,
        })
    }

    pub fn as_str(&self) -> &str {
        &self.digest
    }

    async fn names(&self, uri: &Uri, web_dir: &Path) -> bool {
        APP_FILES.contains(&uri.path())
            && uri.query().and_then(|query| query.strip_prefix("v=")) == Some(self.as_str())
            && modified(web_dir).await == self.modified
    }
}

async fn modified(web_dir: &Path) -> [Option<SystemTime>; 2] {
    let mut times = [None; 2];
    for (time, name) in times.iter_mut().zip(["assets/app.js", "assets/app.css"]) {
        *time = tokio::fs::metadata(web_dir.join(name))
            .await
            .and_then(|file| file.modified())
            .ok();
    }
    times
}

pub fn router(web_dir: &Path) -> Router<Services> {
    Router::new()
        .nest_service("/assets", ServeDir::new(web_dir.join("assets")))
        .route_layer(middleware::from_fn(cache_policy))
}

async fn cache_policy(
    Extension(config): Extension<Config>,
    mut request: Request,
    next: Next,
) -> Response {
    let names_its_contents = named_after_its_contents(request.uri().path())
        || config
            .asset_version
            .names(request.uri(), &config.web_dir)
            .await;
    if !names_its_contents {
        request.headers_mut().remove(header::RANGE);
    }
    let mut response = next.run(request).await;
    let status = response.status();
    if names_its_contents && (status.is_success() || status == StatusCode::NOT_MODIFIED) {
        response
            .headers_mut()
            .insert(header::CACHE_CONTROL, HeaderValue::from_static(KEPT));
    }
    response
}

fn named_after_its_contents(path: &str) -> bool {
    let Some((name, hash)) = path
        .rsplit_once('/')
        .and_then(|(_, file)| file.rsplit_once('.'))
        .and_then(|(stem, _)| stem.split_at_checked(stem.len().checked_sub(HASH_LENGTH)?))
    else {
        return false;
    };
    name.len() > 1
        && name.ends_with('-')
        && hash
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_'))
        && !hash.bytes().all(|byte| byte.is_ascii_lowercase())
}
