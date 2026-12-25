use crate::{Error, Result};
use std::{path::PathBuf, time::Duration};

#[derive(Clone)]
pub struct MediaTools {
    pub ffmpeg: PathBuf,
    pub ffprobe: PathBuf,
    pub timeout: Duration,
    pub parallelism: usize,
    pub temp_budget: u64,
    pub temp_dir: Option<PathBuf>,
    pub file_settle_time: Duration,
}

pub const DEFAULT_TEMP_BUDGET: u64 = 2 * 1024 * 1024 * 1024;
pub const DEFAULT_FILE_SETTLE_TIME: Duration = Duration::from_secs(60);

impl Default for MediaTools {
    fn default() -> Self {
        Self {
            ffmpeg: "ffmpeg".into(),
            ffprobe: "ffprobe".into(),
            timeout: Duration::from_secs(300),
            parallelism: std::thread::available_parallelism()
                .map_or(2, usize::from)
                .clamp(2, 8),
            temp_budget: DEFAULT_TEMP_BUDGET,
            temp_dir: None,
            file_settle_time: DEFAULT_FILE_SETTLE_TIME,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct HostDeviceId(String);

impl HostDeviceId {
    pub fn new(value: impl Into<String>) -> Result<Self> {
        let value = value.into();
        if value.is_empty()
            || value.len() > 128
            || !value
                .bytes()
                .all(|c| c.is_ascii_alphanumeric() || b"-_".contains(&c))
        {
            return Err(Error::Invalid(
                "Use a host device ID of 1 to 128 letters, numbers, hyphens, or underscores".into(),
            ));
        }
        Ok(Self(value))
    }

    pub fn as_str(&self) -> &str {
        &self.0
    }
}

pub struct CoreConfig {
    #[cfg(any(test, feature = "test-support"))]
    pub(crate) database_owner: Option<crate::test_support::database_owner::DatabaseOwner>,
    pub database: PathBuf,
    pub storage: StorageConfig,
    pub host_device: HostDeviceId,
    pub media_tools: MediaTools,
    pub conversion_parallelism: usize,
    pub podcast_network: crate::PodcastNetworkConfig,
    pub community: Option<crate::CommunityConfig>,
    pub community_rankings: Option<crate::CommunityRankingConfig>,
    pub folder_watching: crate::FolderWatchSettings,
    pub metadata_contact: Option<String>,
    #[cfg(any(test, feature = "test-support"))]
    pub musicbrainz_loopback_endpoint: Option<url::Url>,
    #[cfg(any(test, feature = "test-support"))]
    pub cover_art_loopback_endpoint: Option<url::Url>,
    #[cfg(any(test, feature = "test-support"))]
    pub artist_image_loopback_endpoint: Option<url::Url>,
    #[cfg(any(test, feature = "test-support"))]
    pub stream_pace: crate::StreamPace,
}

impl CoreConfig {
    pub fn new(database: PathBuf, music_root: PathBuf, host_device: HostDeviceId) -> Self {
        Self::with_storage(
            database,
            StorageConfig::LegacyFolder(music_root),
            host_device,
        )
    }

    pub fn with_shared_directories(
        database: PathBuf,
        host_device: HostDeviceId,
        directories: Vec<SharedDirectoryConfig>,
    ) -> Self {
        Self::with_storage(
            database,
            StorageConfig::SharedDirectories(directories),
            host_device,
        )
    }

    pub fn with_storage(
        database: PathBuf,
        storage: StorageConfig,
        host_device: HostDeviceId,
    ) -> Self {
        Self {
            #[cfg(any(test, feature = "test-support"))]
            database_owner: None,
            database,
            storage,
            host_device,
            media_tools: MediaTools::default(),
            conversion_parallelism: 2,
            podcast_network: Default::default(),
            community: None,
            community_rankings: None,
            folder_watching: Default::default(),
            metadata_contact: None,
            #[cfg(any(test, feature = "test-support"))]
            musicbrainz_loopback_endpoint: None,
            #[cfg(any(test, feature = "test-support"))]
            cover_art_loopback_endpoint: None,
            #[cfg(any(test, feature = "test-support"))]
            artist_image_loopback_endpoint: None,
            #[cfg(any(test, feature = "test-support"))]
            stream_pace: crate::StreamPace::DEFAULT,
        }
    }
}

pub enum StorageConfig {
    LegacyFolder(PathBuf),
    SharedDirectories(Vec<SharedDirectoryConfig>),
}

#[derive(Clone, serde::Deserialize)]
#[serde(deny_unknown_fields)]
pub struct SharedDirectoryConfig {
    pub id: String,
    pub name: String,
    pub root: PathBuf,
}
