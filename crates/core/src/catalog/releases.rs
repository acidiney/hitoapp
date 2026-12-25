use super::{
    Browse, Catalog, CatalogSort, CreditMember, Page, Recording, SourceAccess,
    credit_members::{self, CreditRow},
    push_plays_from_services, push_primary_artist, push_source_access,
    release_availability::WantedRecording,
};
use crate::{Actor, AlbumEditionChoice, Error, Result, metadata};
use serde::Serialize;
use sqlx::{QueryBuilder, Sqlite};
use utoipa::ToSchema;

#[derive(Serialize, sqlx::FromRow, ToSchema)]
pub struct Release {
    pub id: String,
    pub library_id: String,
    pub title: String,
    #[schema(required = true)]
    pub artist: Option<String>,
    #[schema(required = true)]
    pub artist_id: Option<String>,
    pub track_count: i64,
    pub duration_ms: i64,
    pub artwork_recording_id: Option<String>,
    #[schema(required = true)]
    pub inferred_artist: Option<AlbumArtistInference>,
    #[schema(required = true)]
    pub year: Option<i32>,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, serde::Deserialize, ToSchema)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum AlbumArtistInference {
    Named { name: String },
    Various,
}

impl sqlx::Type<Sqlite> for AlbumArtistInference {
    fn type_info() -> sqlx::sqlite::SqliteTypeInfo {
        <str as sqlx::Type<Sqlite>>::type_info()
    }

    fn compatible(ty: &sqlx::sqlite::SqliteTypeInfo) -> bool {
        <str as sqlx::Type<Sqlite>>::compatible(ty)
    }
}

impl<'r> sqlx::Decode<'r, Sqlite> for AlbumArtistInference {
    fn decode(
        value: sqlx::sqlite::SqliteValueRef<'r>,
    ) -> std::result::Result<Self, sqlx::error::BoxDynError> {
        let text = <&str as sqlx::Decode<Sqlite>>::decode(value)?;
        Ok(serde_json::from_str(text)?)
    }
}

#[derive(Serialize, sqlx::FromRow, ToSchema)]
pub struct ReleaseTrack {
    #[serde(flatten)]
    #[sqlx(flatten)]
    pub recording: Recording,
    pub entry_id: String,
    pub disc_number: Option<i64>,
    pub track_number: Option<i64>,
}

impl CreditRow for ReleaseTrack {
    fn credit_recording_id(&self) -> Option<&str> {
        self.recording.credit_recording_id()
    }

    fn set_credit_members(&mut self, members: Vec<CreditMember>) {
        self.recording.set_credit_members(members);
    }
}

#[derive(Serialize, sqlx::FromRow, ToSchema)]
pub struct AlbumCatalogAnchor {
    pub recording_id: String,
    pub association_id: String,
}

#[derive(Serialize, ToSchema)]
pub struct ReleaseDetail {
    pub release: Release,
    pub tracks: Page<ReleaseTrack>,
    #[schema(required = true)]
    pub catalog_anchor: Option<AlbumCatalogAnchor>,
    #[schema(required = true)]
    pub saved_edition: Option<AlbumEditionChoice>,
}

pub(super) const MAX_COMPARED_TRACKS: i64 = 1000;

const HAS_ENTRIES: &str = " AND (EXISTS (SELECT 1 FROM source_metadata m WHERE m.release_id = a.id)
    OR EXISTS (SELECT 1 FROM provider_release_appearances appearance WHERE appearance.release_id = a.id))";
const ENTRIES: &str = "), source_entries AS (
    SELECT m.release_id, s.recording_id, min(m.source_id) AS entry_id
    FROM selected a CROSS JOIN source_metadata m ON m.release_id = a.id JOIN sources s ON s.id = m.source_id
    GROUP BY m.release_id, s.recording_id, m.disc_number, m.track_number
), entries AS (
    SELECT e.release_id, e.recording_id, e.entry_id, m.title, m.artist, m.duration_ms, m.disc_number, m.track_number
    FROM source_entries e JOIN source_metadata m ON m.source_id = e.entry_id
    UNION ALL
    SELECT appearance.release_id, appearance.recording_id, appearance.entry_id,
        appearance.title, appearance.artist, appearance.duration_ms, appearance.disc_number, appearance.track_number
    FROM selected a
    CROSS JOIN provider_release_appearances appearance ON appearance.release_id = a.id
    WHERE NOT EXISTS (
        SELECT 1 FROM sources s CROSS JOIN source_metadata m ON m.source_id = s.id
        WHERE s.recording_id = appearance.recording_id AND m.release_id = appearance.release_id
            AND m.disc_number IS appearance.disc_number AND m.track_number IS appearance.track_number
    )
) ";
macro_rules! release_year {
    () => {
        "(SELECT min(CAST(substr(json_extract(o.tags, '$.date.value'), 1, 4) AS INTEGER))
    FROM source_metadata sm JOIN metadata_observations o ON o.id = sm.observation_id
    WHERE sm.release_id = a.id AND json_valid(o.tags)
        AND substr(json_extract(o.tags, '$.date.value'), 1, 4) GLOB '[12][0-9][0-9][0-9]')"
    };
}
const SUMMARY: &str = concat!(
    "SELECT a.id, a.library_id, a.title, a.artist, a.artist_id,
    count(*) AS track_count, sum(m.duration_ms) AS duration_ms,
    min(m.recording_id) AS artwork_recording_id,
    CASE WHEN a.artist IS NOT NULL OR count(NULLIF(trim(coalesce(m.artist,'')),'')) = 0 THEN NULL
        WHEN count(NULLIF(trim(coalesce(m.artist,'')),'')) = count(*)
            AND count(DISTINCT lower(NULLIF(trim(coalesce(m.artist,'')),''))) = 1
            THEN json_object('kind','named','name',min(NULLIF(trim(coalesce(m.artist,'')),'')))
        ELSE json_object('kind','various') END AS inferred_artist,
    ",
    release_year!(),
    " AS year
    FROM selected a JOIN entries m ON m.release_id = a.id"
);

impl Catalog {
    #[tracing::instrument(level = "debug", skip_all, err(Debug), fields(account_id = actor.id()))]
    pub async fn releases(&self, actor: &Actor, browse: Browse) -> Result<Page<Release>> {
        let (offset, limit) = browse.bounds();
        let mut count = QueryBuilder::new("SELECT count(*) FROM account_releases a");
        browse.filter(
            &mut count,
            actor,
            "a",
            "account_releases_fts",
            "{title artist}",
        )?;
        filter_artist(&mut count, actor, &browse);
        count.push(HAS_ENTRIES);
        let total = count
            .build_query_scalar()
            .fetch_one(&self.store.pool)
            .await?;
        let mut query = selected(actor, &browse, None)?;
        query.push(SUMMARY);
        query
            .push(" GROUP BY a.id ORDER BY ")
            .push(summary_order(browse.sort.unwrap_or_default())?);
        let items = query.build_query_as().fetch_all(&self.store.pool).await?;
        tracing::debug!(total, offset, limit, "Album page loaded");
        Ok(Page {
            items,
            total,
            offset,
            limit,
        })
    }

    #[tracing::instrument(level = "debug", skip_all, err(Debug), fields(account_id = actor.id(), release_id))]
    pub async fn release(&self, actor: &Actor, id: &str, browse: Browse) -> Result<ReleaseDetail> {
        let (offset, limit) = browse.bounds();
        self.release_page(actor, id, offset, limit).await
    }

    pub(crate) async fn release_for_comparison(
        &self,
        actor: &Actor,
        id: &str,
    ) -> Result<ReleaseDetail> {
        let detail = self.release_page(actor, id, 0, MAX_COMPARED_TRACKS).await?;
        if detail.tracks.total > MAX_COMPARED_TRACKS {
            return Err(Error::Invalid(
                "Albums with more than 1,000 tracks cannot be compared with a catalog edition"
                    .into(),
            ));
        }
        Ok(detail)
    }

    async fn release_page(
        &self,
        actor: &Actor,
        id: &str,
        offset: i64,
        limit: i64,
    ) -> Result<ReleaseDetail> {
        let mut summary = selected(actor, &Browse::default(), Some(id))?;
        summary.push(SUMMARY);
        summary.push(" GROUP BY a.id");
        let release: Release = summary
            .build_query_as()
            .fetch_optional(&self.store.pool)
            .await?
            .ok_or(Error::NotFound)?;
        tracing::Span::current().record("release_id", &release.id);
        let mut query = selected(actor, &Browse::default(), Some(&release.id))?;
        query
            .push("SELECT r.id, r.library_id, a.id AS release_id, ")
            .push(metadata::APPEARANCE_TITLE)
            .push(" AS title, m.title AS inherited_title, ")
            .push(metadata::APPEARANCE_ARTIST)
            .push(" AS artist, m.artist AS inherited_artist, a.title AS album, m.duration_ms, ");
        query.push("EXISTS (SELECT 1 FROM sources s INDEXED BY sources_metadata_owner WHERE s.recording_id = r.id AND ");
        push_source_access(&mut query, &self.host, actor.id(), SourceAccess::Playable);
        query.push(") AS available, ");
        push_primary_artist(&mut query, actor.id());
        query.push(" AS artist_id, ");
        push_plays_from_services(&mut query, actor.id());
        query
            .push(
                " AS plays_from_services, COALESCE(l.liked, 0) AS liked, m.entry_id, m.disc_number, m.track_number FROM entries m
            JOIN selected a ON a.id = m.release_id JOIN recordings r ON r.id = m.recording_id
            LEFT JOIN likes l ON l.recording_id = r.id AND l.user_id = ",
            )
            .push_bind(actor.id().to_owned());
        metadata::join_recording_fields(&mut query, actor);
        query
            .push(" ORDER BY COALESCE(m.disc_number, 1), m.track_number IS NULL, m.track_number, title COLLATE NOCASE, r.id, m.entry_id LIMIT ")
            .push_bind(limit)
            .push(" OFFSET ")
            .push_bind(offset);
        let mut connection = self.store.pool.acquire().await?;
        let mut items: Vec<ReleaseTrack> =
            query.build_query_as().fetch_all(&mut *connection).await?;
        credit_members::attach(&mut connection, actor.id(), &mut items).await?;
        let total = release.track_count;
        tracing::debug!(total, offset, limit, "Album detail loaded");
        Ok(ReleaseDetail {
            catalog_anchor: None,
            saved_edition: None,
            release,
            tracks: Page {
                items,
                total,
                offset,
                limit,
            },
        })
    }
}

pub(crate) async fn release_contains(
    connection: &mut sqlx::SqliteConnection,
    actor: &Actor,
    release: &str,
    recording: Option<&str>,
) -> Result<bool> {
    let mut query = selected(actor, &Browse::default(), Some(release))?;
    match recording {
        Some(recording) => query
            .push("SELECT 1 FROM entries m WHERE m.recording_id = ")
            .push_bind(recording.to_owned()),
        None => query.push("SELECT 1 FROM selected"),
    };
    query.push(" LIMIT 1");
    Ok(query
        .build_query_scalar::<i64>()
        .fetch_optional(connection)
        .await?
        .is_some())
}

fn track_only(sort: CatalogSort) -> Error {
    let name = if sort == CatalogSort::Album {
        "album"
    } else {
        "duration"
    };
    Error::Invalid(format!("Albums cannot be sorted by {name}"))
}

fn selection_order(sort: CatalogSort) -> Result<String> {
    Ok(match sort {
        CatalogSort::Title => "a.title COLLATE NOCASE, a.id".into(),
        CatalogSort::Recent => "a.rowid DESC, a.id".into(),
        CatalogSort::Artist => {
            "a.artist IS NULL, a.artist COLLATE NOCASE, a.title COLLATE NOCASE, a.id".into()
        }
        CatalogSort::Year => format!(
            "{year} IS NULL, {year} DESC, a.title COLLATE NOCASE, a.id",
            year = release_year!()
        ),
        CatalogSort::Album | CatalogSort::Duration => return Err(track_only(sort)),
    })
}

fn summary_order(sort: CatalogSort) -> Result<&'static str> {
    Ok(match sort {
        CatalogSort::Title => "a.title COLLATE NOCASE, a.id",
        CatalogSort::Recent => "a.added_rank DESC, a.id",
        CatalogSort::Artist => {
            "a.artist IS NULL, a.artist COLLATE NOCASE, a.title COLLATE NOCASE, a.id"
        }
        CatalogSort::Year => "year IS NULL, year DESC, a.title COLLATE NOCASE, a.id",
        CatalogSort::Album | CatalogSort::Duration => return Err(track_only(sort)),
    })
}

fn filter_artist(query: &mut QueryBuilder<'_, Sqlite>, actor: &Actor, browse: &Browse) {
    if let Some(artist) = &browse.artist {
        query
            .push(" AND a.id IN (SELECT release_id FROM account_artist_releases WHERE user_id = ")
            .push_bind(actor.id().to_owned())
            .push(" AND artist_id = ")
            .push_bind(artist.clone())
            .push(")");
    }
}

pub(crate) async fn releases_by_ids_on(
    connection: &mut sqlx::SqliteConnection,
    actor: &Actor,
    ids: &[String],
) -> Result<Vec<Release>> {
    let releases = releases_among_ids_on(connection, actor, ids).await?;
    if releases.len() != ids.len() {
        return Err(Error::NotFound);
    }
    Ok(releases)
}

pub(crate) async fn releases_among_ids_on(
    connection: &mut sqlx::SqliteConnection,
    actor: &Actor,
    ids: &[String],
) -> Result<Vec<Release>> {
    if ids.len() > 200 {
        return Err(Error::Invalid(
            "Select at most 200 releases per lookup".into(),
        ));
    }
    let requested = serde_json::to_string(ids)
        .map_err(|_| Error::Internal("Release selection could not be encoded".into()))?;
    let mut query = QueryBuilder::new("WITH selected AS (SELECT a.* FROM account_releases a");
    Browse::default().filter(
        &mut query,
        actor,
        "a",
        "account_releases_fts",
        "{title artist}",
    )?;
    query
        .push(" AND a.id IN (SELECT value FROM json_each(")
        .push_bind(requested)
        .push("))");
    query.push(HAS_ENTRIES).push(ENTRIES).push(SUMMARY);
    query.push(" GROUP BY a.id ORDER BY a.title COLLATE NOCASE,a.id");
    Ok(query.build_query_as().fetch_all(connection).await?)
}

pub(super) fn selected_among(
    actor: &Actor,
    wanted: &[WantedRecording<'_>],
) -> Result<QueryBuilder<'static, Sqlite>> {
    let wanted = serde_json::to_string(wanted)
        .map_err(|_| Error::Internal("Library albums could not be encoded".into()))?;
    let mut query = QueryBuilder::new(
        "WITH wanted AS (SELECT json_extract(value, '$.release_id') AS release_id, json_extract(value, '$.recording_id') AS recording_id FROM json_each(",
    );
    query.push_bind(wanted);
    query.push(")), selected AS (SELECT a.* FROM account_releases a");
    Browse::default().filter(
        &mut query,
        actor,
        "a",
        "account_releases_fts",
        "{title artist}",
    )?;
    query.push(" AND a.id IN (SELECT release_id FROM wanted)");
    query.push(HAS_ENTRIES);
    query.push(ENTRIES);
    Ok(query)
}

pub(crate) fn selected(
    actor: &Actor,
    browse: &Browse,
    id: Option<&str>,
) -> Result<QueryBuilder<'static, Sqlite>> {
    let mut query = QueryBuilder::new(
        "WITH selected AS (SELECT a.*, a.rowid AS added_rank FROM account_releases a",
    );
    browse.filter(
        &mut query,
        actor,
        "a",
        "account_releases_fts",
        "{title artist}",
    )?;
    filter_artist(&mut query, actor, browse);
    query.push(HAS_ENTRIES);
    if let Some(id) = id {
        query.push(" AND a.id = ").push_bind(id.to_owned());
    } else {
        let (offset, limit) = browse.bounds();
        query
            .push(" ORDER BY ")
            .push(selection_order(browse.sort.unwrap_or_default())?)
            .push(" LIMIT ")
            .push_bind(limit)
            .push(" OFFSET ")
            .push_bind(offset);
    }
    query.push(ENTRIES);
    Ok(query)
}
