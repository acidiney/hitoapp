#![cfg(unix)]

use hito_core::test_support::{media_tool, metadata_tag_logs::CapturedLogs, support};
use hito_core::{
    Actor, CoreConfig, FolderWatchSettings, HostDeviceId, MediaTools, Search, Services,
};
use lofty::{
    prelude::{Accessor, TagExt},
    tag::{Tag, TagType},
};
use sqlx::Connection;
use std::{
    os::{fd::AsRawFd, unix::fs::MetadataExt},
    path::{Path, PathBuf},
    time::{Duration, SystemTime, UNIX_EPOCH},
};
use tokio::sync::watch;
use tracing::instrument::WithSubscriber;

const WAIT: Duration = Duration::from_secs(20);
const SETTLE_TIME: Duration = Duration::from_secs(2);
const SETTLED: Duration = Duration::from_millis(2100);
const INSTANT_PROBE: &str = r#"printf '%s' '{"streams":[{"codec_name":"unverifiable"}],"format":{"format_name":"wav","duration":"1"}}'"#;

#[derive(Debug, PartialEq, Eq)]
struct Scan {
    read: u64,
    unchanged: u64,
    skipped: u64,
}

fn scan(read: u64, unchanged: u64) -> Scan {
    Scan {
        read,
        unchanged,
        skipped: 0,
    }
}

struct Rescan {
    directory: tempfile::TempDir,
    hito: Services,
    actor: Actor,
    library: String,
    music: PathBuf,
}

impl Rescan {
    async fn new() -> Self {
        Self::settling_after(SETTLE_TIME).await
    }

    async fn settling_after(settle_time: Duration) -> Self {
        let (directory, hito, actor, library, music) =
            support::library_configured("rescan", |config| {
                config.media_tools.file_settle_time = settle_time;
            })
            .await;
        Self {
            directory,
            hito,
            actor,
            library,
            music,
        }
    }

    async fn with_tracks(titles: &[&str]) -> Self {
        let rescan = Self::new().await;
        for (offset, title) in titles.iter().enumerate() {
            write_track(&rescan.track(title), title, offset as i16);
        }
        rescan.settle().await;
        assert_eq!(rescan.scan_by_hand().await, scan(titles.len() as u64, 0));
        rescan
    }

    async fn reopen(&mut self, probe: Option<&str>) {
        let mut config = CoreConfig::new(
            self.path("hito.db"),
            self.music.clone(),
            HostDeviceId::new("rescan").unwrap(),
        );
        config.media_tools.parallelism = 2;
        config.media_tools.file_settle_time = SETTLE_TIME;
        if let Some(body) = probe {
            config.media_tools.ffprobe = media_tool::script(self.directory.path(), "ffprobe", body);
        }
        self.hito = hito_core::open(config).await.unwrap();
    }

    fn path(&self, name: &str) -> PathBuf {
        self.directory.path().join(name)
    }

    fn track(&self, name: &str) -> PathBuf {
        self.music.join(format!("{name}.wav"))
    }

    async fn settle(&self) {
        let mut files = Vec::new();
        collect(&self.music, &mut files);
        wait_until("every file to settle", || {
            files.iter().all(|file| {
                let metadata = std::fs::metadata(file).unwrap();
                let changed = UNIX_EPOCH
                    + Duration::new(metadata.ctime() as u64, metadata.ctime_nsec() as u32);
                SystemTime::now()
                    .duration_since(changed)
                    .is_ok_and(|age| age > SETTLED)
            })
        })
        .await;
    }

    async fn folder(&self) -> hito_core::MusicFolder {
        self.hito
            .storage
            .folders(&self.actor, &self.library)
            .await
            .unwrap()
            .remove(0)
    }

    async fn latest_state(&self) -> String {
        self.folder().await.latest_job.unwrap().state
    }

    async fn request_by_hand(&self) {
        self.hito
            .storage
            .enqueue_scan(&self.actor, &self.library)
            .await
            .unwrap();
    }

    async fn notice_change(&self) {
        let folder = self.folder().await.id;
        self.hito
            .storage
            .notice_folder_change(&folder)
            .await
            .unwrap();
    }

    async fn run(&self) -> Scan {
        let logs = CapturedLogs::default();
        assert!(
            self.hito
                .storage
                .run_next_job()
                .with_subscriber(logs.subscriber())
                .await
                .unwrap()
        );
        inspected(&logs)
    }

    async fn scan_by_hand(&self) -> Scan {
        self.request_by_hand().await;
        let scan = self.run().await;
        assert_eq!(self.latest_state().await, "complete");
        scan
    }

    async fn scan_after_change(&self) -> Scan {
        self.notice_change().await;
        let scan = self.run().await;
        assert_eq!(self.latest_state().await, "complete");
        scan
    }

    async fn available(&self) -> Vec<(String, String)> {
        let mut found: Vec<_> = self
            .hito
            .catalog
            .recordings(&self.actor, Search::default())
            .await
            .unwrap()
            .items
            .into_iter()
            .filter(|recording| recording.available)
            .map(|recording| (recording.title, recording.id))
            .collect();
        found.sort();
        found
    }

    async fn titles(&self) -> Vec<String> {
        self.available()
            .await
            .into_iter()
            .map(|(title, _)| title)
            .collect()
    }

    async fn database(&self) -> sqlx::SqliteConnection {
        sqlx::SqliteConnection::connect(&format!("sqlite:{}", self.path("hito.db").display()))
            .await
            .unwrap()
    }

    async fn alter(&self, statement: &str) {
        sqlx::query(statement)
            .execute(&mut self.database().await)
            .await
            .unwrap();
    }

    async fn ready_sources(&self) -> i64 {
        sqlx::query_scalar("SELECT count(*) FROM sources WHERE ready = 1")
            .fetch_one(&mut self.database().await)
            .await
            .unwrap()
    }
}

fn inspected(logs: &CapturedLogs) -> Scan {
    let text = logs.text();
    let event = text
        .lines()
        .filter_map(|line| serde_json::from_str::<serde_json::Value>(line).ok())
        .find(|event| event["fields"]["message"] == "Scan inspected")
        .unwrap_or_else(|| panic!("The scan must report what it inspected: {text}"));
    let field = |name: &str| event["fields"][name].as_u64().unwrap_or(0);
    Scan {
        read: field("files_read"),
        unchanged: field("files_unchanged"),
        skipped: field("files_skipped"),
    }
}

fn collect(directory: &Path, files: &mut Vec<PathBuf>) {
    for entry in std::fs::read_dir(directory).unwrap() {
        let entry = entry.unwrap();
        let kind = entry.file_type().unwrap();
        if kind.is_dir() {
            collect(&entry.path(), files);
        } else if kind.is_file() {
            files.push(entry.path());
        }
    }
}

async fn wait_until(what: &str, mut condition: impl FnMut() -> bool) {
    tokio::time::timeout(WAIT, async {
        while !condition() {
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    })
    .await
    .unwrap_or_else(|_| panic!("Timed out waiting for {what}"));
}

fn retag(path: &Path, title: &str) {
    let mut tag = Tag::new(TagType::Id3v2);
    tag.set_title(title.into());
    tag.save_to_path(path, Default::default()).unwrap();
}

fn write_track(path: &Path, title: &str, offset: i16) {
    support::write_wav(path, offset);
    retag(path, title);
}

fn keeping_size_and_modified_time(path: &Path, edit: impl FnOnce()) {
    let before = std::fs::metadata(path).unwrap();
    edit();
    std::fs::File::options()
        .write(true)
        .open(path)
        .unwrap()
        .set_modified(before.modified().unwrap())
        .unwrap();
    let after = std::fs::metadata(path).unwrap();
    assert_eq!(after.len(), before.len());
    assert_eq!(after.modified().unwrap(), before.modified().unwrap());
}

struct MappedFile {
    address: *mut libc::c_void,
    length: usize,
}

impl MappedFile {
    fn open(path: &Path) -> Self {
        let file = std::fs::File::options()
            .read(true)
            .write(true)
            .open(path)
            .unwrap();
        file.sync_all().unwrap();
        let length = file.metadata().unwrap().len() as usize;
        let address = unsafe {
            libc::mmap(
                std::ptr::null_mut(),
                length,
                libc::PROT_READ | libc::PROT_WRITE,
                libc::MAP_SHARED,
                file.as_raw_fd(),
                0,
            )
        };
        assert_ne!(address, libc::MAP_FAILED);
        Self { address, length }
    }

    fn replace(&mut self, old: &str, new: &str) {
        assert_eq!(old.len(), new.len());
        let bytes =
            unsafe { std::slice::from_raw_parts_mut(self.address.cast::<u8>(), self.length) };
        let start = bytes
            .windows(old.len())
            .position(|window| window == old.as_bytes())
            .unwrap();
        bytes[start..start + new.len()].copy_from_slice(new.as_bytes());
    }
}

impl Drop for MappedFile {
    fn drop(&mut self) {
        unsafe { libc::munmap(self.address, self.length) };
    }
}

async fn share_size_and_times(first: &Path, second: &Path) {
    let modified = SystemTime::now() - Duration::from_secs(100);
    let details = |path: &Path| {
        let file = std::fs::metadata(path).unwrap();
        let modified = (file.mtime(), file.mtime_nsec());
        (file.len(), modified, (file.ctime(), file.ctime_nsec()))
    };
    wait_until("both files to share one change time", || {
        for path in [first, second] {
            std::fs::File::options()
                .write(true)
                .open(path)
                .unwrap()
                .set_modified(modified)
                .unwrap();
        }
        details(first) == details(second)
    })
    .await;
}

#[tokio::test]
async fn a_scan_after_a_change_reads_only_the_file_that_was_added() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo", "Delta"]).await;
    assert_eq!(rescan.scan_after_change().await, scan(0, 3));
    write_track(&rescan.track("Gamma"), "Gamma", 9);
    assert_eq!(rescan.scan_after_change().await, scan(1, 3));
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo", "Delta", "Gamma"]);
    assert_eq!(
        rescan.folder().await.latest_job.unwrap().progress,
        4,
        "Progress must count every file the scan accounted for"
    );
}

#[tokio::test]
async fn a_scan_after_a_deletion_retires_only_the_deleted_file() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo", "Delta"]).await;
    std::fs::remove_file(rescan.track("Bravo")).unwrap();
    assert_eq!(rescan.scan_after_change().await, scan(0, 2));
    assert_eq!(rescan.titles().await, ["Alpha", "Delta"]);
}

#[tokio::test]
async fn the_folder_watcher_leads_to_a_scan_that_reads_only_the_new_file() {
    let mut rescan = Rescan::with_tracks(&["Alpha", "Bravo", "Delta"]).await;
    let mut config = CoreConfig::new(
        rescan.path("hito.db"),
        rescan.music.clone(),
        HostDeviceId::new("rescan").unwrap(),
    );
    config.media_tools.file_settle_time = SETTLE_TIME;
    config.folder_watching = FolderWatchSettings {
        debounce: Duration::from_millis(50),
        ..FolderWatchSettings::default()
    };
    rescan.hito = hito_core::open(config).await.unwrap();
    let (stop, stopped) = watch::channel(false);
    let (publish, mut status) = watch::channel(Default::default());
    let storage = rescan.hito.storage.clone();
    let watching = tokio::spawn(async move { storage.watch_folders(stopped, publish).await });
    tokio::time::timeout(WAIT, status.wait_for(|folders| !folders.is_empty()))
        .await
        .unwrap()
        .unwrap();
    write_track(&rescan.track("Gamma"), "Gamma", 9);
    tokio::time::timeout(WAIT, async {
        while rescan.latest_state().await != "queued" {
            tokio::time::sleep(Duration::from_millis(10)).await;
        }
    })
    .await
    .expect("The watcher must queue a scan");
    assert_eq!(rescan.run().await, scan(1, 3));
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo", "Delta", "Gamma"]);
    stop.send_replace(true);
    watching.await.unwrap();
}

#[tokio::test]
async fn a_scan_by_hand_reads_every_file_again() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    assert_eq!(rescan.scan_after_change().await, scan(0, 2));
    assert_eq!(rescan.scan_by_hand().await, scan(2, 0));
}

#[tokio::test]
async fn a_scan_by_hand_takes_over_a_waiting_automatic_scan() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    rescan.notice_change().await;
    rescan.request_by_hand().await;
    assert_eq!(rescan.run().await, scan(2, 0));
    assert_eq!(rescan.latest_state().await, "complete");
    assert!(!rescan.hito.storage.run_next_job().await.unwrap());
}

#[tokio::test]
async fn an_automatic_request_does_not_weaken_a_waiting_scan_by_hand() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    rescan.request_by_hand().await;
    rescan.notice_change().await;
    assert_eq!(rescan.run().await, scan(2, 0));
}

#[tokio::test]
async fn a_scan_by_hand_during_an_automatic_scan_still_reads_every_file() {
    let mut rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let (started, resume) = (rescan.path("started"), rescan.path("resume"));
    rescan
        .reopen(Some(&format!(
            "touch {}\nwhile [ ! -e {} ]; do sleep 0.01; done\nexec /usr/bin/ffprobe \"$@\"",
            media_tool::quote(&started),
            media_tool::quote(&resume),
        )))
        .await;
    write_track(&rescan.track("Gamma"), "Gamma", 9);
    rescan.notice_change().await;
    let storage = rescan.hito.storage.clone();
    let running = tokio::spawn(async move { storage.run_next_job().await });
    wait_until("the new file to be inspected", || started.exists()).await;
    rescan.request_by_hand().await;
    std::fs::write(&resume, b"").unwrap();
    assert!(running.await.unwrap().unwrap());
    assert_eq!(rescan.latest_state().await, "queued");
    assert_eq!(rescan.run().await, scan(3, 0));
    assert_eq!(rescan.latest_state().await, "complete");
}

#[tokio::test]
async fn a_retag_that_keeps_size_and_modified_time_is_found() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let before = rescan.available().await;
    let path = rescan.track("Alpha");
    keeping_size_and_modified_time(&path, || retag(&path, "Omega"));
    rescan.settle().await;
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    let after = rescan.available().await;
    assert_eq!(rescan.titles().await, ["Bravo", "Omega"]);
    assert_eq!(after[1].1, before[0].1, "A retag keeps the recording");
}

#[tokio::test]
async fn different_audio_of_the_same_size_and_modified_time_is_found() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let before = rescan.available().await;
    let path = rescan.track("Alpha");
    keeping_size_and_modified_time(&path, || write_track(&path, "Alpha", 77));
    rescan.settle().await;
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    let after = rescan.available().await;
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo"]);
    assert_ne!(after[0].1, before[0].1, "Other audio is another recording");
}

#[tokio::test]
async fn a_file_replaced_by_a_rename_is_found() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let path = rescan.track("Alpha");
    let replacement = rescan.path("replacement");
    keeping_size_and_modified_time(&path, || {
        write_track(&replacement, "Omega", 0);
        std::fs::rename(&replacement, &path).unwrap();
    });
    rescan.settle().await;
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    assert_eq!(rescan.titles().await, ["Bravo", "Omega"]);
}

#[tokio::test]
async fn a_restored_older_copy_is_found() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let path = rescan.track("Alpha");
    let original = std::fs::read(&path).unwrap();
    let modified = std::fs::metadata(&path).unwrap().modified().unwrap();
    retag(&path, "Omega");
    rescan.settle().await;
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    assert_eq!(rescan.titles().await, ["Bravo", "Omega"]);
    std::fs::write(&path, original).unwrap();
    std::fs::File::options()
        .write(true)
        .open(&path)
        .unwrap()
        .set_modified(modified)
        .unwrap();
    rescan.settle().await;
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo"]);
}

#[tokio::test]
async fn an_edit_through_another_hard_link_is_found_under_every_name() {
    let rescan = Rescan::new().await;
    write_track(&rescan.track("one"), "Alpha", 0);
    write_track(&rescan.track("other"), "Bravo", 1);
    let outside = rescan.path("outside.wav");
    std::fs::hard_link(rescan.track("one"), rescan.track("two")).unwrap();
    std::fs::hard_link(rescan.track("one"), &outside).unwrap();
    rescan.settle().await;
    assert_eq!(rescan.scan_by_hand().await, scan(3, 0));
    assert_eq!(rescan.scan_after_change().await, scan(0, 3));
    keeping_size_and_modified_time(&outside, || retag(&outside, "Omega"));
    rescan.settle().await;
    assert_eq!(rescan.scan_after_change().await, scan(2, 1));
    assert_eq!(rescan.titles().await, ["Bravo", "Omega"]);
    assert_eq!(rescan.ready_sources().await, 3);
}

#[tokio::test]
async fn albums_that_trade_places_are_read_again_even_with_equal_sizes_and_times() {
    let rescan = Rescan::new().await;
    let (first, second) = (rescan.music.join("first"), rescan.music.join("second"));
    for (album, title, offset) in [(&first, "Alpha", 0), (&second, "Bravo", 1)] {
        std::fs::create_dir(album).unwrap();
        write_track(&album.join("track.wav"), title, offset);
    }
    write_track(&rescan.track("Delta"), "Delta", 2);
    share_size_and_times(&first.join("track.wav"), &second.join("track.wav")).await;
    rescan.settle().await;
    assert_eq!(rescan.scan_by_hand().await, scan(3, 0));
    let spare = rescan.path("spare");
    std::fs::rename(&first, &spare).unwrap();
    std::fs::rename(&second, &first).unwrap();
    std::fs::rename(&spare, &second).unwrap();
    assert_eq!(rescan.scan_after_change().await, scan(2, 1));
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo", "Delta"]);
    assert_eq!(rescan.ready_sources().await, 3);
}

#[tokio::test]
async fn a_file_swapped_for_a_link_is_retired_and_never_followed() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let path = rescan.track("Alpha");
    let outside = rescan.path("outside.wav");
    std::fs::rename(&path, &outside).unwrap();
    std::os::unix::fs::symlink(&outside, &path).unwrap();
    assert_eq!(rescan.scan_after_change().await, scan(0, 1));
    assert_eq!(rescan.titles().await, ["Bravo"]);
}

#[tokio::test]
async fn a_file_moved_within_the_folder_stays_the_same_recording() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let before = rescan.available().await;
    let album = rescan.music.join("album");
    std::fs::create_dir(&album).unwrap();
    std::fs::rename(rescan.track("Alpha"), album.join("moved.wav")).unwrap();
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    assert_eq!(rescan.available().await, before);
    assert_eq!(rescan.ready_sources().await, 2);
}

#[tokio::test]
async fn a_file_written_moments_before_its_scan_is_read_again() {
    let rescan = Rescan::with_tracks(&["Alpha"]).await;
    let fresh = rescan.track("Bravo");
    tokio::time::timeout(WAIT, async {
        loop {
            write_track(&fresh, "Bravo", 1);
            let written = SystemTime::now();
            assert_eq!(rescan.scan_after_change().await, scan(1, 1));
            if written.elapsed().unwrap() < Duration::from_millis(1500) {
                break;
            }
        }
    })
    .await
    .expect("One scan must finish while the file is still fresh");
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    rescan.settle().await;
    rescan.scan_after_change().await;
    assert_eq!(rescan.scan_after_change().await, scan(0, 2));
}

#[tokio::test]
async fn a_second_write_through_a_memory_map_is_found() {
    let rescan = Rescan::settling_after(MediaTools::default().file_settle_time).await;
    let path = rescan.track("Alpha");
    write_track(&path, "Alpha", 0);
    let mut mapped = MappedFile::open(&path);
    mapped.replace("Alpha", "Bravo");
    rescan.settle().await;
    assert_eq!(rescan.scan_by_hand().await, scan(1, 0));
    assert_eq!(rescan.titles().await, ["Bravo"]);
    mapped.replace("Bravo", "Delta");
    assert_eq!(rescan.scan_after_change().await, scan(1, 0));
    assert_eq!(rescan.titles().await, ["Delta"]);
}

#[tokio::test]
async fn an_edit_during_a_scan_is_found_by_the_next_one() {
    let mut rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let (started, resume) = (rescan.path("started"), rescan.path("resume"));
    rescan
        .reopen(Some(&format!(
            "touch {}\nwhile [ ! -e {} ]; do sleep 0.01; done\nexec /usr/bin/ffprobe \"$@\"",
            media_tool::quote(&started),
            media_tool::quote(&resume),
        )))
        .await;
    write_track(&rescan.track("Gamma"), "Gamma", 9);
    rescan.notice_change().await;
    let storage = rescan.hito.storage.clone();
    let running = tokio::spawn(async move { storage.run_next_job().await });
    wait_until("the new file to be inspected", || started.exists()).await;
    let path = rescan.track("Alpha");
    keeping_size_and_modified_time(&path, || retag(&path, "Omega"));
    std::fs::write(&resume, b"").unwrap();
    assert!(running.await.unwrap().unwrap());
    assert_eq!(rescan.latest_state().await, "complete");
    rescan.settle().await;
    rescan.scan_after_change().await;
    assert_eq!(rescan.titles().await, ["Bravo", "Gamma", "Omega"]);
}

#[tokio::test]
async fn a_killed_scan_keeps_every_track_and_finishes_on_the_next_run() {
    let mut rescan = Rescan::with_tracks(&["Alpha", "Bravo", "Delta"]).await;
    let started = rescan.path("started");
    rescan
        .reopen(Some(&format!(
            "touch {}\nexec sleep 300",
            media_tool::quote(&started)
        )))
        .await;
    write_track(&rescan.track("Gamma"), "Gamma", 9);
    rescan.notice_change().await;
    rescan
        .hito
        .storage
        .run_next_job_until(wait_until("the new file to be inspected", || {
            started.exists()
        }))
        .await
        .unwrap();
    rescan.hito.storage.finish_indexing().await.unwrap();
    assert_eq!(rescan.latest_state().await, "queued");
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo", "Delta"]);
    rescan.reopen(None).await;
    assert_eq!(rescan.run().await, scan(1, 3));
    assert_eq!(rescan.latest_state().await, "complete");
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo", "Delta", "Gamma"]);
}

#[tokio::test]
async fn a_folder_that_vanishes_during_a_scan_comes_back_whole() {
    let mut rescan = Rescan::new().await;
    let albums: Vec<PathBuf> = (0..50)
        .map(|index| rescan.music.join(format!("album-{index}")))
        .collect();
    let add = |range: std::ops::Range<usize>| {
        for index in range {
            std::fs::create_dir(&albums[index]).unwrap();
            support::write_wav(&albums[index].join("track.wav"), index as i16);
        }
    };
    add(0..5);
    rescan.reopen(Some(INSTANT_PROBE)).await;
    rescan.settle().await;
    assert_eq!(rescan.scan_by_hand().await, scan(5, 0));
    let (started, resume) = (rescan.path("started"), rescan.path("resume"));
    rescan
        .reopen(Some(&format!(
            "touch {}\nwhile [ ! -e {} ]; do sleep 0.01; done\n{INSTANT_PROBE}",
            media_tool::quote(&started),
            media_tool::quote(&resume),
        )))
        .await;
    add(5..50);
    rescan.notice_change().await;
    let storage = rescan.hito.storage.clone();
    let running = tokio::spawn(async move { storage.run_next_job().await });
    wait_until("a new file to be inspected", || started.exists()).await;
    let away = rescan.path("away");
    std::fs::create_dir(&away).unwrap();
    for path in &albums {
        std::fs::rename(path, away.join(path.file_name().unwrap())).unwrap();
    }
    std::fs::write(&resume, b"").unwrap();
    assert!(running.await.unwrap().unwrap());
    assert_eq!(
        rescan.latest_state().await,
        "failed",
        "An unfinished walk must not decide which files are missing"
    );
    for path in &albums {
        std::fs::rename(away.join(path.file_name().unwrap()), path).unwrap();
    }
    rescan.scan_after_change().await;
    assert_eq!(rescan.ready_sources().await, 50);
}

#[tokio::test]
async fn a_large_unchanged_folder_loses_only_the_files_that_are_gone() {
    let mut rescan = Rescan::new().await;
    rescan.reopen(Some(INSTANT_PROBE)).await;
    for offset in 0..560 {
        support::write_wav(&rescan.track(&format!("track-{offset}")), offset);
    }
    rescan.settle().await;
    assert_eq!(rescan.scan_by_hand().await, scan(560, 0));
    assert_eq!(rescan.scan_after_change().await, scan(0, 560));
    assert_eq!(rescan.ready_sources().await, 560);
    std::fs::remove_file(rescan.track("track-7")).unwrap();
    assert_eq!(rescan.scan_after_change().await, scan(0, 559));
    assert_eq!(rescan.ready_sources().await, 559);
}

#[tokio::test]
async fn a_track_that_is_not_ready_is_read_again() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    rescan
        .alter("UPDATE sources SET ready = 0 WHERE id IN (SELECT source_id FROM local_files WHERE relative_path LIKE '%Alpha%')")
        .await;
    assert_eq!(rescan.titles().await, ["Bravo"]);
    assert_eq!(rescan.scan_after_change().await, scan(1, 1));
    assert_eq!(rescan.titles().await, ["Alpha", "Bravo"]);
}

#[tokio::test]
async fn files_inspected_by_an_older_release_are_read_again_once() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    rescan
        .alter("UPDATE source_metadata SET inspection_version = inspection_version - 1")
        .await;
    assert_eq!(rescan.scan_after_change().await, scan(2, 0));
    assert_eq!(rescan.scan_after_change().await, scan(0, 2));
}

#[tokio::test]
async fn the_first_scan_after_an_upgrade_reads_everything_once() {
    let rescan = Rescan::with_tracks(&["Alpha", "Bravo"]).await;
    let before = rescan.available().await;
    rescan
        .alter("UPDATE local_files SET file_stamp = NULL")
        .await;
    assert_eq!(rescan.scan_after_change().await, scan(2, 0));
    assert_eq!(rescan.scan_after_change().await, scan(0, 2));
    assert_eq!(rescan.available().await, before);
}
