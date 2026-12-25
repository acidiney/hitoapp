use std::{
    fs::{File, Metadata},
    time::{Duration, SystemTime},
};

#[cfg(unix)]
pub(super) fn settled(
    file: &File,
    metadata: &Metadata,
    observed: SystemTime,
    settle_time: Duration,
) -> Option<String> {
    use std::{os::unix::fs::MetadataExt, time::UNIX_EPOCH};
    let changed = UNIX_EPOCH
        + Duration::new(
            u64::try_from(metadata.ctime()).ok()?,
            u32::try_from(metadata.ctime_nsec()).ok()?,
        );
    let settled = observed
        .duration_since(changed)
        .is_ok_and(|age| age > settle_time);
    (settled && records_every_change(file)).then(|| {
        format!(
            "{}:{}.{:09}:{}.{:09}:{}",
            metadata.size(),
            metadata.mtime(),
            metadata.mtime_nsec(),
            metadata.ctime(),
            metadata.ctime_nsec(),
            metadata.ino()
        )
    })
}

#[cfg(not(unix))]
pub(super) fn settled(
    _file: &File,
    _metadata: &Metadata,
    _observed: SystemTime,
    _settle_time: Duration,
) -> Option<String> {
    None
}

#[cfg(any(target_os = "linux", target_os = "macos"))]
fn volume(file: &File) -> Option<libc::statfs> {
    use std::os::fd::AsRawFd;
    let mut volume = std::mem::MaybeUninit::<libc::statfs>::uninit();
    if unsafe { libc::fstatfs(file.as_raw_fd(), volume.as_mut_ptr()) } != 0 {
        return None;
    }
    Some(unsafe { volume.assume_init() })
}

#[cfg(target_os = "linux")]
fn records_every_change(file: &File) -> bool {
    volume(file).is_some_and(|volume| keeps_change_times(volume.f_type as u32))
}

#[cfg(target_os = "linux")]
fn keeps_change_times(volume: u32) -> bool {
    const EXT: u32 = 0xef53;
    const XFS: u32 = 0x5846_5342;
    const BTRFS: u32 = 0x9123_683e;
    const ZFS: u32 = 0x2fc1_2fc1;
    const F2FS: u32 = 0xf2f5_2010;
    const OVERLAY: u32 = 0x794c_7630;
    matches!(volume, EXT | XFS | BTRFS | ZFS | F2FS | OVERLAY)
}

#[cfg(target_os = "macos")]
fn records_every_change(file: &File) -> bool {
    volume(file).is_some_and(|volume| {
        let kind = volume.f_fstypename.map(|byte| byte as u8);
        kind.starts_with(b"apfs\0") || kind.starts_with(b"hfs\0")
    })
}

#[cfg(all(unix, not(any(target_os = "linux", target_os = "macos"))))]
fn records_every_change(_file: &File) -> bool {
    false
}

#[cfg(all(test, any(target_os = "linux", target_os = "macos")))]
mod tests {
    use super::*;
    use crate::context::DEFAULT_FILE_SETTLE_TIME;
    use std::{os::unix::fs::MetadataExt, time::UNIX_EPOCH};

    #[test]
    fn a_stamp_is_kept_only_once_the_change_is_a_minute_old() {
        let file = tempfile::tempfile().unwrap();
        let metadata = file.metadata().unwrap();
        let changed =
            UNIX_EPOCH + Duration::new(metadata.ctime() as u64, metadata.ctime_nsec() as u32);
        let stamp = |seconds| {
            let observed = changed + Duration::from_secs(seconds);
            settled(&file, &metadata, observed, DEFAULT_FILE_SETTLE_TIME)
        };
        assert_eq!(stamp(0), None);
        assert_eq!(stamp(60), None);
        assert!(stamp(61).is_some());
        assert_eq!(stamp(61), stamp(3600));
    }

    #[test]
    fn a_clock_set_back_never_vouches_for_a_file() {
        let file = tempfile::tempfile().unwrap();
        let metadata = file.metadata().unwrap();
        let earlier = SystemTime::now() - Duration::from_secs(3600);
        assert_eq!(
            settled(&file, &metadata, earlier, DEFAULT_FILE_SETTLE_TIME),
            None
        );
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn volumes_without_dependable_change_times_are_always_read() {
        const FAT: u32 = 0x4d44;
        const EXFAT: u32 = 0x2011_bab0;
        const FUSE: u32 = 0x6573_5546;
        const NFS: u32 = 0x6969;
        const CIFS: u32 = 0xff53_4d42;
        const SMB2: u32 = 0xfe53_4d42;
        const NINE_P: u32 = 0x0102_1997;
        const TMPFS: u32 = 0x0102_1994;
        for volume in [FAT, EXFAT, FUSE, NFS, CIFS, SMB2, NINE_P, TMPFS, 0] {
            assert!(!keeps_change_times(volume), "{volume:#x}");
        }
    }
}
