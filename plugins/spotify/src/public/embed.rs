use super::{
    model::{self, Artist},
    session,
    snapshot::{self, Snapshot},
};
use crate::error::Error;
use hito_plugin_sdk::{
    MAX_PLAYLIST_ITEMS, PlaylistAttribution, ProviderPlaylist, ProviderPlaylistEntry,
    ProviderPlaylistItem, ProviderRecording, ProviderRelease,
};
use serde::Deserialize;

#[derive(Deserialize)]
struct Bootstrap {
    props: Props,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Props {
    page_props: PageProps,
}

#[derive(Deserialize)]
struct PageProps {
    state: Option<State>,
    status: Option<u16>,
}

#[derive(Deserialize)]
struct State {
    data: Data,
}

#[derive(Deserialize)]
struct Data {
    entity: Entity,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Entity {
    #[serde(rename = "type")]
    kind: String,
    id: String,
    uri: String,
    name: String,
    subtitle: Option<String>,
    duration: Option<u64>,
    track_list: Option<Vec<AlbumTrack>>,
    artists: Option<Vec<Artist>>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct AlbumTrack {
    uri: Option<String>,
    title: Option<String>,
    subtitle: Option<String>,
    duration: Option<u64>,
    entity_type: Option<String>,
}

fn read_entity(bytes: &[u8]) -> Result<Entity, Error> {
    let html = std::str::from_utf8(bytes).map_err(|_| Error::InvalidResponse)?;
    let data = session::script_contents(html)?;
    let bootstrap: Bootstrap = serde_json::from_str(data).map_err(|_| Error::InvalidResponse)?;
    let page = bootstrap.props.page_props;
    let Some(state) = page.state else {
        return Err(if page.status == Some(404) {
            Error::NotPublic
        } else {
            Error::InvalidResponse
        });
    };
    Ok(state.data.entity)
}

fn normalize_artist_text(value: &str) -> String {
    value.replace('\u{00a0}', " ").trim().to_owned()
}

fn finish_snapshot(
    canonical_id: String,
    name: String,
    items: Vec<ProviderPlaylistEntry>,
    charged_bytes: usize,
) -> Result<Snapshot, Error> {
    let total = items.len();
    let digest = snapshot::digest(&canonical_id, &name, &items)?;
    let playlist = ProviderPlaylist {
        id: canonical_id,
        name,
        snapshot: digest,
        total_count: u32::try_from(total).map_err(|_| Error::InvalidResponse)?,
        attribution: PlaylistAttribution {
            label: "Spotify".into(),
        },
    };
    playlist.validate().map_err(|_| Error::InvalidResponse)?;
    Ok(Snapshot {
        playlist,
        items: items.into(),
        charged_bytes,
    })
}

fn charge(current: usize, added: usize) -> Result<usize, Error> {
    current
        .checked_add(added)
        .filter(|size| *size <= snapshot::MAX_NORMALIZED_BYTES)
        .ok_or(Error::InvalidResponse)
}

pub(super) fn read_album(bytes: &[u8], id: &str) -> Result<Snapshot, Error> {
    let entity = read_entity(bytes)?;
    if entity.kind != "album"
        || entity.id != id
        || entity.uri != format!("spotify:album:{id}")
        || !model::valid_name(&entity.name)
    {
        return Err(Error::InvalidResponse);
    }
    let track_list = entity.track_list.ok_or(Error::InvalidResponse)?;
    if track_list.len() > MAX_PLAYLIST_ITEMS {
        return Err(Error::InvalidResponse);
    }
    let album_artist = entity
        .subtitle
        .as_deref()
        .map(normalize_artist_text)
        .filter(|text| !text.is_empty());
    let canonical_id = format!("spotify:album:{id}");
    let mut charged_bytes = charge(
        canonical_id.len() + 64 + "Spotify".len() + 1024 + std::mem::size_of::<Snapshot>(),
        entity
            .name
            .len()
            .checked_add(track_list.len() * std::mem::size_of::<ProviderPlaylistEntry>())
            .ok_or(Error::InvalidResponse)?,
    )?;
    let mut items = Vec::with_capacity(track_list.len());
    for (index, track) in track_list.into_iter().enumerate() {
        let entry = match track.entity_type.as_deref() {
            Some(kind) if kind != "track" => ProviderPlaylistEntry {
                occurrence_id: None,
                item: ProviderPlaylistItem::Unknown {},
            },
            _ => {
                let track_id = track
                    .uri
                    .as_deref()
                    .and_then(|uri| uri.strip_prefix("spotify:track:"))
                    .filter(|track_id| model::valid_id(track_id))
                    .ok_or(Error::InvalidResponse)?;
                let title = track.title.ok_or(Error::InvalidResponse)?;
                let artist = track
                    .subtitle
                    .as_deref()
                    .map(normalize_artist_text)
                    .filter(|text| !text.is_empty())
                    .or_else(|| album_artist.clone())
                    .ok_or(Error::InvalidResponse)?;
                let duration_ms = track.duration.ok_or(Error::InvalidResponse)?;
                let recording = ProviderRecording {
                    isrc: None,
                    artist_urls: Vec::new(),
                    artists: Vec::new(),
                    id: track_id.to_owned(),
                    title,
                    artist,
                    duration_ms: Some(duration_ms),
                    release: Some(ProviderRelease {
                        id: id.to_owned(),
                        title: entity.name.clone(),
                        artist: album_artist.clone(),
                    }),
                    disc_number: None,
                    track_number: u32::try_from(index + 1).ok(),
                    revision: None,
                    attribution: None,
                };
                recording.validate().map_err(|_| Error::InvalidResponse)?;
                ProviderPlaylistEntry {
                    occurrence_id: None,
                    item: ProviderPlaylistItem::Recording {
                        recording: Box::new(recording),
                    },
                }
            }
        };
        let encoded = serde_json::to_vec(&entry).map_err(|_| Error::InvalidResponse)?;
        charged_bytes = charge(charged_bytes, encoded.len())?;
        items.push(entry);
    }
    finish_snapshot(canonical_id, entity.name, items, charged_bytes)
}

pub(super) fn read_track(bytes: &[u8], id: &str) -> Result<Snapshot, Error> {
    let entity = read_entity(bytes)?;
    if entity.kind != "track"
        || entity.id != id
        || entity.uri != format!("spotify:track:{id}")
        || !model::valid_name(&entity.name)
    {
        return Err(Error::InvalidResponse);
    }
    let artist_items = entity.artists.ok_or(Error::InvalidResponse)?;
    let duration_ms = entity.duration.ok_or(Error::InvalidResponse)?;
    let (artist, artists, artist_urls) = model::normalize_artists(artist_items, &entity.name)?;
    let mut recording = ProviderRecording {
        isrc: None,
        artist_urls,
        artists,
        id: id.to_owned(),
        title: entity.name.clone(),
        artist,
        duration_ms: Some(duration_ms),
        release: None,
        disc_number: None,
        track_number: None,
        revision: None,
        attribution: None,
    };
    if recording.validate().is_err() {
        recording.artists.clear();
    }
    recording.validate().map_err(|_| Error::InvalidResponse)?;
    let entry = ProviderPlaylistEntry {
        occurrence_id: None,
        item: ProviderPlaylistItem::Recording {
            recording: Box::new(recording),
        },
    };
    let canonical_id = format!("spotify:track:{id}");
    let encoded = serde_json::to_vec(&entry).map_err(|_| Error::InvalidResponse)?;
    let charged_bytes = charge(
        canonical_id.len()
            + 64
            + "Spotify".len()
            + 1024
            + std::mem::size_of::<Snapshot>()
            + entity.name.len()
            + std::mem::size_of::<ProviderPlaylistEntry>(),
        encoded.len(),
    )?;
    finish_snapshot(canonical_id, entity.name, vec![entry], charged_bytes)
}
