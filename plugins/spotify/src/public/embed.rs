use super::{
    ResourceKind, model, session,
    snapshot::{self, Snapshot},
};
use crate::error::Error;
use hito_plugin_sdk::{
    MAX_PLAYLIST_ITEMS, PlaylistAttribution, ProviderPlaylist, ProviderPlaylistEntry,
    ProviderPlaylistItem, ProviderRecording, ProviderRelease,
};
use serde::{
    Deserialize, Deserializer,
    de::{self, SeqAccess, Visitor},
};
use std::{collections::HashMap, fmt, marker::PhantomData};

const MAX_TRACK_ARTISTS: usize = 32;

#[derive(Deserialize)]
struct Bootstrap<E> {
    props: Props<E>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Props<E> {
    page_props: PageProps<E>,
}

#[derive(Deserialize)]
struct PageProps<E> {
    state: Option<State<E>>,
    status: Option<u16>,
}

#[derive(Deserialize)]
struct State<E> {
    data: Data<E>,
}

#[derive(Deserialize)]
struct Data<E> {
    entity: E,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct AlbumEntity {
    #[serde(rename = "type")]
    kind: String,
    id: String,
    uri: String,
    name: String,
    subtitle: Option<String>,
    #[serde(deserialize_with = "deserialize_bounded_tracks")]
    track_list: Vec<AlbumTrack>,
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

#[derive(Deserialize)]
struct TrackEntity {
    #[serde(rename = "type")]
    kind: String,
    id: String,
    uri: String,
    name: String,
    duration: u64,
    #[serde(deserialize_with = "deserialize_bounded_artists")]
    artists: Vec<TrackArtist>,
}

#[derive(Deserialize)]
struct TrackArtist {
    uri: Option<serde_json::Value>,
    name: String,
}

fn deserialize_bounded_vec<'de, D, T>(deserializer: D, limit: usize) -> Result<Vec<T>, D::Error>
where
    D: Deserializer<'de>,
    T: Deserialize<'de>,
{
    struct BoundedVisitor<T> {
        limit: usize,
        _marker: PhantomData<T>,
    }

    impl<'de, T> Visitor<'de> for BoundedVisitor<T>
    where
        T: Deserialize<'de>,
    {
        type Value = Vec<T>;

        fn expecting(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
            write!(formatter, "a sequence of at most {} elements", self.limit)
        }

        fn visit_seq<A>(self, mut seq: A) -> Result<Self::Value, A::Error>
        where
            A: SeqAccess<'de>,
        {
            let mut items = Vec::with_capacity(seq.size_hint().unwrap_or(0).min(self.limit));
            while let Some(item) = seq.next_element::<T>()? {
                if items.len() >= self.limit {
                    return Err(de::Error::custom("collection exceeds maximum allowed size"));
                }
                items.push(item);
            }
            Ok(items)
        }
    }

    deserializer.deserialize_seq(BoundedVisitor {
        limit,
        _marker: PhantomData,
    })
}

fn deserialize_bounded_tracks<'de, D>(deserializer: D) -> Result<Vec<AlbumTrack>, D::Error>
where
    D: Deserializer<'de>,
{
    deserialize_bounded_vec(deserializer, MAX_PLAYLIST_ITEMS)
}

fn deserialize_bounded_artists<'de, D>(deserializer: D) -> Result<Vec<TrackArtist>, D::Error>
where
    D: Deserializer<'de>,
{
    deserialize_bounded_vec(deserializer, MAX_TRACK_ARTISTS)
}

fn read_entity<E: for<'de> Deserialize<'de>>(bytes: &[u8], kind: ResourceKind) -> Result<E, Error> {
    let html = std::str::from_utf8(bytes).map_err(|_| Error::InvalidResponse)?;
    let data = session::script_contents(html)?;
    let bootstrap: Bootstrap<E> = serde_json::from_str(data).map_err(|_| Error::InvalidResponse)?;
    let page = bootstrap.props.page_props;
    let Some(state) = page.state else {
        return Err(if page.status == Some(404) {
            match kind {
                ResourceKind::Album => Error::AlbumNotPublic,
                ResourceKind::Track => Error::TrackNotPublic,
                ResourceKind::Playlist => Error::NotPublic,
            }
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

pub(super) fn read_album(bytes: &[u8], id: &str) -> Result<Snapshot, Error> {
    let entity: AlbumEntity = read_entity(bytes, ResourceKind::Album)?;
    if entity.kind != "album"
        || entity.id != id
        || entity.uri != format!("spotify:album:{id}")
        || !model::valid_name(&entity.name)
    {
        return Err(Error::InvalidResponse);
    }
    let album_artist = entity
        .subtitle
        .as_deref()
        .map(normalize_artist_text)
        .filter(|text| !text.is_empty());
    let mut track_counts: HashMap<&str, usize> = HashMap::new();
    for track in &entity.track_list {
        if !matches!(track.entity_type.as_deref(), Some(kind) if kind != "track")
            && let Some(track_id) = track
                .uri
                .as_deref()
                .and_then(|uri| uri.strip_prefix("spotify:track:"))
                .filter(|track_id| model::valid_id(track_id))
        {
            *track_counts.entry(track_id).or_default() += 1;
        }
    }
    let canonical_id = format!("spotify:album:{id}");
    let mut charged_bytes =
        snapshot::base_bytes(&canonical_id, &entity.name, entity.track_list.len())?;
    let mut items = Vec::with_capacity(entity.track_list.len());
    let mut seen_recordings: HashMap<String, ProviderRecording> = HashMap::new();
    let mut track_position = 0u32;
    for track in &entity.track_list {
        let entry = match track.entity_type.as_deref() {
            Some(kind) if kind != "track" => ProviderPlaylistEntry {
                occurrence_id: None,
                item: ProviderPlaylistItem::Unknown {},
            },
            _ => {
                track_position = track_position
                    .checked_add(1)
                    .ok_or(Error::InvalidResponse)?;
                let track_id = track
                    .uri
                    .as_deref()
                    .and_then(|uri| uri.strip_prefix("spotify:track:"))
                    .filter(|track_id| model::valid_id(track_id))
                    .ok_or(Error::InvalidResponse)?;
                let repeated = track_counts.get(track_id).copied().unwrap_or(0) > 1;
                let title = track.title.clone().ok_or(Error::InvalidResponse)?;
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
                    track_number: (!repeated).then_some(track_position),
                    revision: None,
                    attribution: None,
                };
                recording.validate().map_err(|_| Error::InvalidResponse)?;
                if let Some(previous) = seen_recordings.get(&recording.id) {
                    if previous != &recording {
                        return Err(Error::InvalidResponse);
                    }
                } else {
                    seen_recordings.insert(recording.id.clone(), recording.clone());
                }
                ProviderPlaylistEntry {
                    occurrence_id: None,
                    item: ProviderPlaylistItem::Recording {
                        recording: Box::new(recording),
                    },
                }
            }
        };
        charged_bytes = snapshot::charge(charged_bytes, snapshot::encoded_len(&entry)?)?;
        items.push(entry);
    }
    finish_snapshot(canonical_id, entity.name, items, charged_bytes)
}

pub(super) fn read_track(bytes: &[u8], id: &str) -> Result<Snapshot, Error> {
    let entity: TrackEntity = read_entity(bytes, ResourceKind::Track)?;
    if entity.kind != "track"
        || entity.id != id
        || entity.uri != format!("spotify:track:{id}")
        || !model::valid_name(&entity.name)
    {
        return Err(Error::InvalidResponse);
    }
    let (artist, artists, artist_urls) = model::normalize_artists(
        entity
            .artists
            .iter()
            .map(|artist| (artist.name.as_str(), artist.uri.as_ref())),
        &entity.name,
    )?;
    let mut recording = ProviderRecording {
        isrc: None,
        artist_urls,
        artists,
        id: id.to_owned(),
        title: entity.name.clone(),
        artist,
        duration_ms: Some(entity.duration),
        release: None,
        disc_number: None,
        track_number: None,
        revision: None,
        attribution: None,
    };
    if recording.validate().is_err() {
        recording.artists.clear();
        if recording.validate().is_err() {
            recording.artist_urls.clear();
        }
    }
    recording.validate().map_err(|_| Error::InvalidResponse)?;
    let entry = ProviderPlaylistEntry {
        occurrence_id: None,
        item: ProviderPlaylistItem::Recording {
            recording: Box::new(recording),
        },
    };
    let canonical_id = format!("spotify:track:{id}");
    let charged_bytes = snapshot::charge(
        snapshot::base_bytes(&canonical_id, &entity.name, 1)?,
        snapshot::encoded_len(&entry)?,
    )?;
    finish_snapshot(canonical_id, entity.name, vec![entry], charged_bytes)
}
