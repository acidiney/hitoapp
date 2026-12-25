use super::{Browse, Catalog, CatalogSort, Page, Recording, Release, Search};
use crate::artist_catalog::identity::exclude_represented;
use crate::{Actor, Error, Result};
use serde::Serialize;
use sqlx::{QueryBuilder, Sqlite};
use utoipa::ToSchema;

#[derive(Serialize, sqlx::FromRow, ToSchema)]
pub struct Artist {
    pub id: String,
    pub library_id: String,
    pub name: String,
    pub release_count: i64,
    pub recording_count: i64,
    #[serde(default, skip_serializing_if = "is_zero")]
    pub featured_recording_count: i64,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub member_only: bool,
    pub artwork_recording_id: Option<String>,
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub provider_photo: bool,
}

fn is_zero(value: &i64) -> bool {
    *value == 0
}

#[derive(Serialize, ToSchema)]
pub struct ArtistDetail {
    pub artist: Artist,
    pub releases: Page<Release>,
    pub recordings: Page<Recording>,
    pub featured_recordings: Page<Recording>,
}

const HAS_CREDITS: &str = " AND (EXISTS (SELECT 1 FROM account_artist_releases ar WHERE ar.user_id = c.user_id AND ar.artist_id = c.id) OR EXISTS (SELECT 1 FROM account_recording_credits rc WHERE rc.user_id = c.user_id AND rc.artist_id = c.id) OR EXISTS (SELECT 1 FROM account_recording_credit_members m WHERE m.user_id = c.user_id AND m.artist_id = c.id))";

const SUMMARY_HEAD: &str = "), associations AS (
    SELECT c.user_id, c.id AS artist_id, appearance.release_id FROM selected c
    CROSS JOIN account_artist_releases appearance ON appearance.user_id = c.user_id AND appearance.artist_id = c.id
), counts AS (
    SELECT c.user_id, c.id, c.library_id, c.name, c.added_rank, count(DISTINCT ar.release_id) AS release_count, min(ar.release_id) AS cover_release
    FROM selected c LEFT JOIN associations ar ON ar.user_id = c.user_id AND ar.artist_id = c.id GROUP BY c.id
) SELECT c.id, c.library_id, c.name, c.release_count,
    (SELECT count(DISTINCT recording_id) FROM (
        SELECT rc.recording_id FROM account_recording_credits rc WHERE rc.user_id = c.user_id AND rc.artist_id = c.id
        UNION ALL SELECT m.recording_id FROM account_recording_credit_members m WHERE m.user_id = c.user_id AND m.artist_id = c.id AND m.role = 'main')) AS recording_count,
    (SELECT count(*) FROM account_recording_credit_members m WHERE m.user_id = c.user_id AND m.artist_id = c.id AND m.role = 'featured') AS featured_recording_count,
    (c.release_count = 0 AND NOT EXISTS (SELECT 1 FROM account_recording_credits rc WHERE rc.user_id = c.user_id AND rc.artist_id = c.id)) AS member_only,
    COALESCE((SELECT s.recording_id FROM source_metadata m JOIN sources s ON s.id = m.source_id
     WHERE m.release_id = c.cover_release ORDER BY m.source_id LIMIT 1),
    (SELECT appearance.recording_id FROM provider_release_appearances appearance
     WHERE appearance.release_id = c.cover_release ORDER BY appearance.recording_id LIMIT 1),
    (SELECT rc.recording_id FROM account_recording_credits rc WHERE rc.user_id = c.user_id AND rc.artist_id = c.id ORDER BY rc.recording_id LIMIT 1),
    (SELECT m.recording_id FROM account_recording_credit_members m WHERE m.user_id = c.user_id AND m.artist_id = c.id ORDER BY m.recording_id LIMIT 1)) AS artwork_recording_id,
    ";

const SUMMARY_TAIL: &str = " AS provider_photo
    FROM counts c ORDER BY ";

impl Catalog {
    #[tracing::instrument(level = "debug", skip_all, err(Debug), fields(account_id = actor.id()))]
    pub async fn artists(&self, actor: &Actor, browse: Browse) -> Result<Page<Artist>> {
        let (offset, limit) = browse.bounds();
        let mut count = QueryBuilder::new("SELECT count(*) FROM account_artists c");
        browse.filter(&mut count, actor, "c", "account_artists_fts", "name")?;
        count.push(HAS_CREDITS);
        exclude_represented(&mut count, actor, "c");
        let total = count
            .build_query_scalar()
            .fetch_one(&self.store.pool)
            .await?;
        let items = self.listed(actor, &browse).await?;
        tracing::debug!(total, offset, limit, "Artist page loaded");
        Ok(Page {
            items,
            total,
            offset,
            limit,
        })
    }

    #[tracing::instrument(level = "debug", skip_all, err(Debug), fields(account_id = actor.id()))]
    pub async fn first_artists(&self, actor: &Actor, limit: i64) -> Result<Vec<Artist>> {
        let browse = Browse {
            limit: Some(limit),
            ..Browse::default()
        };
        let items = self.listed(actor, &browse).await?;
        tracing::debug!(limit, loaded = items.len(), "First artists loaded");
        Ok(items)
    }

    async fn listed(&self, actor: &Actor, browse: &Browse) -> Result<Vec<Artist>> {
        let photos = self.provider_photos_possible(actor).await?;
        let mut query = selected(actor, browse, None, photos)?;
        Ok(query.build_query_as().fetch_all(&self.store.pool).await?)
    }

    async fn provider_photos_possible(&self, actor: &Actor) -> Result<bool> {
        let mut connection = self.store.pool.acquire().await?;
        super::artwork::credited_artist_photos_possible(&mut connection, actor.id()).await
    }

    #[tracing::instrument(level = "debug", skip_all, err(Debug), fields(account_id = actor.id(), artist_id))]
    pub async fn artist(&self, actor: &Actor, id: &str, browse: Browse) -> Result<ArtistDetail> {
        let photos = self.provider_photos_possible(actor).await?;
        let mut query = selected(actor, &Browse::default(), Some(id), photos)?;
        let artist: Artist = query
            .build_query_as()
            .fetch_optional(&self.store.pool)
            .await?
            .ok_or(Error::NotFound)?;
        tracing::Span::current().record("artist_id", &artist.id);
        let recordings = self
            .recordings(
                actor,
                Search {
                    artist: Some(artist.id.clone()),
                    library: browse.library.clone(),
                    offset: browse.recording_offset,
                    limit: Some(browse.bounds().1),
                    ..Search::default()
                },
            )
            .await?;
        let featured_recordings = self
            .recordings(
                actor,
                Search {
                    featured_artist: Some(artist.id.clone()),
                    library: browse.library.clone(),
                    offset: browse.featured_offset,
                    limit: Some(browse.bounds().1),
                    ..Search::default()
                },
            )
            .await?;
        let releases = self
            .releases(
                actor,
                Browse {
                    artist: Some(artist.id.clone()),
                    ..browse
                },
            )
            .await?;
        tracing::debug!(
            releases = releases.items.len(),
            recordings = recordings.items.len(),
            "Artist detail loaded"
        );
        Ok(ArtistDetail {
            artist,
            releases,
            recordings,
            featured_recordings,
        })
    }
}

fn selected(
    actor: &Actor,
    browse: &Browse,
    id: Option<&str>,
    photos: bool,
) -> Result<QueryBuilder<'static, Sqlite>> {
    let sort = browse.sort.unwrap_or_default();
    if sort == CatalogSort::Year {
        return Err(Error::Invalid("Artists cannot be sorted by year".into()));
    }
    if matches!(sort, CatalogSort::Album | CatalogSort::Duration) {
        return Err(Error::Invalid(
            "Artists cannot be sorted by album or duration".into(),
        ));
    }
    let mut query = QueryBuilder::new(
        "WITH selected AS (SELECT c.*, c.rowid AS added_rank FROM account_artists c",
    );
    browse.filter(&mut query, actor, "c", "account_artists_fts", "name")?;
    query.push(HAS_CREDITS);
    if let Some(id) = id {
        query.push(" AND c.id = ").push_bind(id.to_owned());
    } else {
        exclude_represented(&mut query, actor, "c");
        let (offset, limit) = browse.bounds();
        query
            .push(" ORDER BY ")
            .push(match sort {
                CatalogSort::Recent => "c.rowid DESC, c.id",
                _ => "c.name COLLATE NOCASE, c.id",
            })
            .push(" LIMIT ")
            .push_bind(limit)
            .push(" OFFSET ")
            .push_bind(offset);
    }
    query.push(SUMMARY_HEAD);
    if photos {
        query.push(super::artwork::credited_artist_photo_exists("c"));
    } else {
        query.push("0");
    }
    query.push(SUMMARY_TAIL);
    query.push(match sort {
        CatalogSort::Recent => "c.added_rank DESC, c.id",
        _ => "c.name COLLATE NOCASE, c.id",
    });
    Ok(query)
}
