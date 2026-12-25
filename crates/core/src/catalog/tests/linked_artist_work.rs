use crate::test_support::{support, work_meter::WorkMeter};
use crate::{Actor, Browse, Catalog};
use sqlx::SqlitePool;

const PAGE: i64 = 20;
const TRACKS: i64 = 10;
const FIXED_WORK: u64 = 20_000;

async fn link(pool: &SqlitePool, actor: &Actor, library: &str, artists: i64, tracks: i64) {
    let mut connection = pool.acquire().await.unwrap();
    sqlx::raw_sql("PRAGMA foreign_keys=OFF; DROP TRIGGER recording_artist_association_scope;")
        .execute(&mut *connection)
        .await
        .unwrap();
    for statement in [
        "INSERT INTO account_artist_identity_groups(id,user_id,provider_kind,provider_artist_id)
         SELECT 'group',?1,'builtin_musicbrainz','mbid' WHERE ?4>0",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3-1)
         INSERT INTO account_artists(user_id,id,library_id,name)
         SELECT ?1,'artist-'||i,?2,printf('Artist %06d',i) FROM n WHERE ?4>0",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO recordings(id,library_id,title,artist,metadata_observation_id)
         SELECT 'track-'||i,?2,'Title','Seed','seen-'||i FROM n",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO account_recording_credits(user_id,recording_id,artist_id)
         SELECT ?1,'track-'||i,'artist-'||(i/?4) FROM n",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO sources(id,recording_id,provider,provider_id)
         SELECT 'source-'||i,'track-'||i,'local','source-'||i FROM n",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO source_metadata(source_id,release_id,title,artist,duration_ms)
         SELECT 'source-'||i,'album-'||(i/10),'Title','Seed',1000 FROM n",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO account_source_credits(user_id,source_id,recording_id,release_id,artist_id)
         SELECT ?1,'source-'||i,'track-'||i,'album-'||(i/10),'artist-'||(i/?4) FROM n",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO recording_artist_associations(id,user_id,library_id,recording_id,artist_id,observation_id,role,provider_kind,provider_artist_id,evidence)
         SELECT 'link-'||i,?1,?2,'track-'||i,'artist-'||(i/?4),'seen-'||i,'recording_artist','builtin_musicbrainz','mbid','user_confirmed' FROM n",
        "WITH RECURSIVE n(i) AS (VALUES(0) UNION ALL SELECT i+1 FROM n WHERE i<?3*?4-1)
         INSERT INTO recording_artist_identity_choices(user_id,recording_id,revision,association_id,group_id,artist_id,observation_id,selection_order)
         SELECT ?1,'track-'||i,1,'link-'||i,'group','artist-'||(i/?4),'seen-'||i,1 FROM n",
    ] {
        sqlx::query(statement)
            .bind(actor.id())
            .bind(library)
            .bind(artists)
            .bind(tracks)
            .execute(&mut *connection)
            .await
            .unwrap();
    }
}

async fn unlink_every_other_artist(pool: &SqlitePool) {
    sqlx::query(
        "UPDATE recording_artist_identity_choices SET retired=1
         WHERE CAST(substr(artist_id,8) AS INTEGER)%2=1",
    )
    .execute(pool)
    .await
    .unwrap();
}

async fn first(catalog: &Catalog, actor: &Actor) -> (i64, Vec<String>) {
    let page = catalog
        .artists(
            actor,
            Browse {
                limit: Some(PAGE),
                ..Default::default()
            },
        )
        .await
        .unwrap();
    (
        page.total,
        page.items.into_iter().map(|artist| artist.name).collect(),
    )
}

async fn listing_work_for_one_linked_artist(tracks: i64) -> u64 {
    let (_directory, hito, actor, library, _music) = support::library("linked-artist-work").await;
    let pool = hito.catalog.store.pool.clone();
    link(&pool, &actor, &library, 1, tracks).await;
    let meter = WorkMeter::install(&pool).await;
    let ((total, names), work) = meter.measure(first(&hito.catalog, &actor)).await;
    meter.remove(&pool).await;
    assert_eq!((total, names.len()), (0, 0));
    work
}

#[tokio::test]
async fn listing_a_linked_artist_takes_one_pass_over_its_tracks() {
    let small = listing_work_for_one_linked_artist(200).await;
    let large = listing_work_for_one_linked_artist(2_000).await;
    eprintln!("Linked artist listing VM_steps tracks_200={small} tracks_2000={large}");
    let budget = small * 11 + FIXED_WORK;
    assert!(
        large < budget,
        "Ten times the tracks took {large} VM steps after {small}; budget {budget}"
    );
}

async fn first_artists_work(artists: i64) -> u64 {
    let (_directory, hito, actor, library, _music) = support::library("first-artists-work").await;
    let pool = hito.catalog.store.pool.clone();
    link(&pool, &actor, &library, artists, TRACKS).await;
    unlink_every_other_artist(&pool).await;
    let meter = WorkMeter::install(&pool).await;
    let (found, work) = meter
        .measure(hito.catalog.first_artists(&actor, PAGE))
        .await;
    meter.remove(&pool).await;
    let names: Vec<_> = found
        .unwrap()
        .into_iter()
        .map(|artist| artist.name)
        .collect();
    let expected: Vec<_> = (0..PAGE)
        .map(|index| format!("Artist {:06}", index * 2 + 1))
        .collect();
    assert_eq!(names, expected);
    assert_eq!(first(&hito.catalog, &actor).await, (artists / 2, expected));
    work
}

#[tokio::test]
async fn the_first_artists_are_read_without_walking_the_library() {
    let small = first_artists_work(60).await;
    let large = first_artists_work(1_200).await;
    eprintln!("First artists VM_steps artists_60={small} artists_1200={large}");
    let budget = small + FIXED_WORK;
    assert!(
        large < budget,
        "Twenty artists took {large} VM steps among 1200 after {small} among 60; budget {budget}"
    );
}
