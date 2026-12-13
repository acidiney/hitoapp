use super::identity::Identity;
use crate::Error;
use std::{
    sync::{Arc, Mutex},
    time::{Duration, Instant, SystemTime, UNIX_EPOCH},
};
use url::Url;

#[derive(Clone)]
pub(crate) struct Descriptor {
    pub(crate) id: String,
    pub(crate) length: u64,
    pub(crate) expires: Instant,
    url: Url,
    validator: Arc<Mutex<Option<String>>>,
}

impl Descriptor {
    pub(crate) fn same_representation(&self, other: &Self) -> bool {
        Arc::ptr_eq(&self.validator, &other.validator)
    }

    pub(crate) fn relocated(&self, location: &str) -> Result<Url, Error> {
        if location.len() > 8192
            || !location.is_ascii()
            || location.bytes().any(|byte| byte.is_ascii_control())
        {
            return Err(Error::InvalidMedia);
        }
        let identity = Identity::parse(&self.id)?;
        self.endpoint()?;
        let target = Self::new(
            identity.owner(),
            identity.format(),
            identity.length(),
            location,
        )
        .map_err(|_| Error::InvalidMedia)?;
        let current_media_id = relocation_media_id(&self.url, &identity)?;
        let target_media_id = relocation_media_id(&target.url, &identity)?;
        if target.id != self.id || current_media_id != target_media_id {
            return Err(Error::InvalidMedia);
        }
        Ok(target.url)
    }

    pub(super) fn new(owner: &str, format: &str, length: u64, value: &str) -> Result<Self, Error> {
        if value.len() > 8192
            || !value.is_ascii()
            || value.bytes().any(|byte| byte.is_ascii_control())
        {
            return Err(Error::InvalidResponse);
        }
        let url = Url::parse(value).map_err(|_| Error::InvalidResponse)?;
        let host = url.host_str().ok_or(Error::InvalidResponse)?;
        let prefix = host
            .strip_suffix(".googlevideo.com")
            .ok_or(Error::InvalidResponse)?;
        if url.scheme() != "https"
            || url.port_or_known_default() != Some(443)
            || !url.username().is_empty()
            || url.password().is_some()
            || url.fragment().is_some()
            || url.path() != "/videoplayback"
            || prefix.is_empty()
            || prefix.split('.').any(|label| {
                label.is_empty()
                    || label.len() > 63
                    || !label.as_bytes()[0].is_ascii_alphanumeric()
                    || !label.as_bytes()[label.len() - 1].is_ascii_alphanumeric()
                    || !label
                        .bytes()
                        .all(|byte| byte.is_ascii_alphanumeric() || byte == b'-')
            })
        {
            return Err(Error::InvalidResponse);
        }
        let mut expiry = None;
        let mut modified = None;
        for (key, value) in url.query_pairs() {
            match key.as_ref() {
                "expire" if expiry.is_none() => expiry = Some(decimal(&value)?),
                "lmt" if modified.is_none() => modified = Some(decimal(&value)?),
                "expire" | "lmt" => return Err(Error::InvalidResponse),
                _ => {}
            }
        }
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map_err(|_| Error::Unavailable)?
            .as_secs();
        let remaining = expiry
            .ok_or(Error::InvalidResponse)?
            .checked_sub(now)
            .and_then(|seconds| seconds.checked_sub(60))
            .filter(|seconds| *seconds > 0)
            .ok_or(Error::InvalidResponse)?;
        let identity = Identity::new(
            owner,
            format,
            length,
            modified.ok_or(Error::InvalidResponse)?,
        )?;
        Ok(Self {
            id: identity.encode(),
            length,
            expires: Instant::now() + Duration::from_secs(remaining.min(300)),
            url,
            validator: Arc::new(Mutex::new(None)),
        })
    }

    pub(crate) fn endpoint(&self) -> Result<&Url, Error> {
        if Instant::now() >= self.expires {
            return Err(Error::Unavailable);
        }
        Ok(&self.url)
    }

    pub(crate) fn verify_validator(&self, received: Option<&str>) -> Result<(), Error> {
        if received.is_some_and(|value| {
            value.len() > 128
                || value.starts_with("W/")
                || !value.starts_with('"')
                || !value.ends_with('"')
                || value.chars().any(char::is_control)
        }) {
            return Err(Error::InvalidMedia);
        }
        let mut pinned = self
            .validator
            .lock()
            .unwrap_or_else(|error| error.into_inner());
        match (&*pinned, received) {
            (Some(before), Some(after)) if before == after => Ok(()),
            (Some(_), _) => Err(Error::ValidatorChanged),
            (None, Some(after)) => {
                *pinned = Some(after.to_owned());
                Ok(())
            }
            (None, None) => Ok(()),
        }
    }
}

fn decimal(value: &str) -> Result<u64, Error> {
    if value.is_empty() || value.len() > 20 || !value.bytes().all(|byte| byte.is_ascii_digit()) {
        return Err(Error::InvalidResponse);
    }
    value.parse().map_err(|_| Error::InvalidResponse)
}

fn relocation_media_id(url: &Url, identity: &Identity) -> Result<String, Error> {
    let query = url.query().ok_or(Error::InvalidMedia)?;
    if !valid_percent_encoding(query) {
        return Err(Error::InvalidMedia);
    }
    let unique = |name| {
        let mut values = url
            .query_pairs()
            .filter(|(key, _)| key == name)
            .map(|(_, value)| value.into_owned());
        let value = values.next().ok_or(Error::InvalidMedia)?;
        if values.next().is_some() {
            return Err(Error::InvalidMedia);
        }
        Ok(value)
    };
    let media_id = unique("id")?;
    if media_id.is_empty() || !media_id.bytes().all(|byte| byte.is_ascii_graphic()) {
        return Err(Error::InvalidMedia);
    }
    if unique("itag")? != identity.format()
        || decimal(&unique("clen")?).ok() != Some(identity.length())
        || decimal(&unique("lmt")?).ok() != Some(identity.modified())
    {
        return Err(Error::InvalidMedia);
    }
    Ok(media_id)
}

fn valid_percent_encoding(value: &str) -> bool {
    let bytes = value.as_bytes();
    let mut index = 0;
    while index < bytes.len() {
        if bytes[index] == b'%' {
            if index + 2 >= bytes.len()
                || !bytes[index + 1].is_ascii_hexdigit()
                || !bytes[index + 2].is_ascii_hexdigit()
            {
                return false;
            }
            index += 3;
        } else {
            index += 1;
        }
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn relocation_accepts_another_googlevideo_edge_without_extending_expiry() {
        let expires = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap()
            .as_secs()
            + 600;
        let source = Descriptor::new(
            "HitoTone001",
            "140",
            4096,
            &format!("https://rr1.googlevideo.com/videoplayback?expire={expires}&id=opaque-media-id&itag=140&clen=4096&lmt=1730000000000000"),
        )
        .ok()
        .unwrap();
        let original_expiry = source.expires;
        let target = source
            .relocated(&format!("https://rr2.googlevideo.com/videoplayback?expire={expires}&id=opaque-media-id&itag=140&clen=4096&lmt=1730000000000000"))
            .ok()
            .unwrap();
        assert_eq!(target.host_str(), Some("rr2.googlevideo.com"));
        assert_eq!(source.expires, original_expiry);
    }
}
