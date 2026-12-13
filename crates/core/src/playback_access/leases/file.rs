use super::{Entry, owner::BodyControl};
use crate::{AudioFile, Error, Result};
use bytes::Bytes;
use std::{fs::File, sync::Arc, time::SystemTime};

pub(super) struct RetainedFile {
    file: File,
    stamp: Stamp,
    profile: super::super::conversion::ProfileCache,
    pub length: u64,
    pub content_type: &'static str,
}

#[derive(PartialEq)]
struct Stamp {
    size: u64,
    modified: SystemTime,
    identity: (u64, u64),
    #[cfg(unix)]
    changed: (i64, i64),
    #[cfg(windows)]
    created: u64,
}

impl Stamp {
    fn read(file: &File) -> Result<Self> {
        let metadata = file.metadata().map_err(|_| changed())?;
        if !metadata.is_file() {
            return Err(Error::NotFound);
        }
        let identity = {
            use cap_fs_ext::MetadataExt;
            let handle = cap_std::fs::Metadata::from_file(file).map_err(|_| changed())?;
            (handle.dev(), handle.ino())
        };
        Ok(Self {
            size: metadata.len(),
            modified: metadata.modified().map_err(|_| changed())?,
            identity,
            #[cfg(unix)]
            changed: {
                use std::os::unix::fs::MetadataExt;
                (metadata.ctime(), metadata.ctime_nsec())
            },
            #[cfg(windows)]
            created: {
                use std::os::windows::fs::MetadataExt;
                metadata.creation_time()
            },
        })
    }
}

impl RetainedFile {
    pub fn new(audio: AudioFile) -> Result<Self> {
        let stamp = Stamp::read(&audio.file)?;
        if stamp.size != audio.length {
            return Err(changed());
        }
        Ok(Self {
            file: audio.file,
            stamp,
            profile: super::super::conversion::ProfileCache::default(),
            length: audio.length,
            content_type: audio.content_type,
        })
    }

    pub async fn reopen(&self, grant: &crate::PlaybackSource) -> Result<AudioFile> {
        let audio = grant.open_file().await?;
        let stamp = Stamp::read(&audio.file)?;
        if stamp != self.stamp || audio.length != self.length {
            return Err(changed());
        }
        Ok(audio)
    }

    pub fn check(&self) -> Result<()> {
        let current = Stamp::read(&self.file)?;
        if current != self.stamp {
            return Err(changed());
        }
        Ok(())
    }

    pub fn profile(&self) -> &super::super::conversion::ProfileCache {
        &self.profile
    }

    pub async fn read(
        self: &Arc<Self>,
        entry: Arc<Entry>,
        control: Arc<BodyControl>,
        offset: u64,
        count: usize,
    ) -> Result<Bytes> {
        let file = self.clone();
        // The lease owner awaits this worker even after its caller or lease is retired.
        tokio::task::spawn_blocking(move || {
            entry.alive()?;
            control.check()?;
            if let Err(error) = file.check() {
                entry.stop();
                return Err(error);
            }
            let mut buffer = vec![0; count.min(65536)];
            #[cfg(unix)]
            let read = {
                use std::os::unix::fs::FileExt;
                file.file.read_at(&mut buffer, offset)
            };
            #[cfg(windows)]
            let read = {
                use std::os::windows::fs::FileExt;
                file.file.seek_read(&mut buffer, offset)
            };
            #[cfg(not(any(unix, windows)))]
            let read: std::io::Result<usize> =
                Err(std::io::Error::other("Unsupported file platform"));
            #[cfg(test)]
            if let Ok(count) = &read {
                entry
                    .bytes_read
                    .fetch_add(*count as u64, std::sync::atomic::Ordering::Relaxed);
            }
            #[cfg(test)]
            if let Some(pause) = entry.read_pause.get() {
                pause.pause()?;
            }
            if let Err(error) = file.check() {
                entry.stop();
                return Err(error);
            }
            entry.alive()?;
            control.check()?;
            let read = read.map_err(|_| Error::Upstream("Audio file could not be read"))?;
            buffer.truncate(read);
            Ok(Bytes::from(buffer))
        })
        .await
        .map_err(|_| Error::Internal("Playback file worker stopped".into()))?
    }
}

fn changed() -> Error {
    Error::Conflict("Audio file changed during playback".into())
}
