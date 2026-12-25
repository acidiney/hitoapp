use crate::test_support::{support, work_meter::WorkMeter};
use crate::{
    Action, Actor, Browse, CatalogSort, Credentials, RecordingAvailability, Search, Services,
};
use serde_json::{Value, json};
use sqlx::SqlitePool;
use std::collections::HashSet;
use uuid::Uuid;

const FIXED_WORK: u64 = 20_000;
const WORK_PER_ADDED_TRACK: u64 = 40;

struct Tracks<'a> {
    library: &'a str,
    prefix: &'a str,
    plugin: bool,
    first: i64,
    count: i64,
    artists: i64,
}

async fn seed(pool: &SqlitePool, tracks: &[Tracks<'_>]) {
    let mut connection = pool.acquire().await.unwrap();
    sqlx::raw_sql("PRAGMA foreign_keys=OFF")
        .execute(&mut *connection)
        .await
        .unwrap();
    for part in tracks {
        sqlx::raw_sql("CREATE TEMP TABLE seed(i INTEGER, library TEXT, prefix TEXT, plugin INTEGER, artists INTEGER)")
            .execute(&mut *connection)
            .await
            .unwrap();
        sqlx::query(
            "WITH RECURSIVE n(i) AS (VALUES(?1) UNION ALL SELECT i+1 FROM n WHERE i<?1+?2-1)
             INSERT INTO seed SELECT i,?3,?4,?5,?6 FROM n",
        )
        .bind(part.first)
        .bind(part.count)
        .bind(part.library)
        .bind(part.prefix)
        .bind(part.plugin)
        .bind(part.artists)
        .execute(&mut *connection)
        .await
        .unwrap();
        sqlx::raw_sql(include_str!("artist_page_fixture.sql"))
            .execute(&mut *connection)
            .await
            .unwrap();
    }
    sqlx::raw_sql("PRAGMA foreign_keys=ON")
        .execute(&mut *connection)
        .await
        .unwrap();
}

async fn connect_plugin(pool: &SqlitePool, account: &str, installation: &str) -> String {
    let mut tx = pool.begin().await.unwrap();
    sqlx::query(
        "INSERT INTO plugin_services(id,name,base_url) VALUES(?1,?1,'http://'||?1||'.invalid')",
    )
    .bind(installation)
    .execute(&mut *tx)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO plugin_installations(id,user_id,service_id,manifest) VALUES(?1,?2,?1,?3)",
    )
    .bind(installation)
    .bind(account)
    .bind(json!({"capabilities": ["sources"]}).to_string())
    .execute(&mut *tx)
    .await
    .unwrap();
    let library = crate::identity::personal_library(&mut tx, account)
        .await
        .unwrap();
    tx.commit().await.unwrap();
    library
}

async fn provision(pool: &SqlitePool, account: &str, library: &str) {
    let mut tx = pool.begin().await.unwrap();
    crate::metadata::provision(&mut tx, account, library)
        .await
        .unwrap();
    tx.commit().await.unwrap();
}

async fn artist_named(pool: &SqlitePool, account: &str, name: &str) -> String {
    sqlx::query_scalar("SELECT id FROM account_artists WHERE user_id=? AND name=?")
        .bind(account)
        .bind(name)
        .fetch_one(pool)
        .await
        .unwrap()
}

async fn page_work(tracks: i64) -> Vec<(&'static str, u64)> {
    let (_directory, hito, actor, library, _music) = support::library("artist-page-work").await;
    let pool = hito.catalog.store.pool.clone();
    let personal = connect_plugin(&pool, actor.id(), "Served").await;
    let part = |library, prefix, plugin, first| Tracks {
        library,
        prefix,
        plugin,
        first,
        count: tracks,
        artists: tracks / 20,
    };
    seed(
        &pool,
        &[
            part(&library, "Local", false, 0),
            part(&personal, "Served", true, tracks),
        ],
    )
    .await;
    provision(&pool, actor.id(), &library).await;
    provision(&pool, actor.id(), &personal).await;
    let meter = WorkMeter::install(&pool).await;
    let mut work = Vec::new();
    for (kind, name) in [("files", "Local 1"), ("plugin", "Served 1")] {
        let artist = artist_named(&pool, actor.id(), name).await;
        let (page, steps) = meter
            .measure(hito.catalog.artist(&actor, &artist, Browse::default()))
            .await;
        let page = page.expect("an artist page must finish before the emergency work limit");
        assert_eq!(page.recordings.total, 22, "{name}");
        assert_eq!(page.featured_recordings.total, 1, "{name}");
        assert_eq!(page.releases.total, 4, "{name}");
        work.push((kind, steps));
    }
    meter.remove(&pool).await;
    work
}

#[tokio::test]
async fn an_artist_page_does_not_check_every_track_against_every_credit() {
    const SMALL: i64 = 200;
    const LARGE: i64 = 2000;
    let small = page_work(SMALL).await;
    let large = page_work(LARGE).await;
    eprintln!("Artist page VM_steps small={small:?} large={large:?}");
    let budget = FIXED_WORK + 2 * (LARGE - SMALL) as u64 * WORK_PER_ADDED_TRACK;
    for ((kind, small), (_, large)) in small.into_iter().zip(large) {
        assert!(
            large < small + budget,
            "An artist page from {kind} used {large} VM steps beside {LARGE} tracks in each library after {small} beside {SMALL}; budget {budget}"
        );
    }
}

struct World {
    hito: Services,
    accounts: Vec<(&'static str, Actor)>,
    libraries: [String; 2],
    _directory: tempfile::TempDir,
}

fn recording(index: i64) -> String {
    format!("a0000000-0000-4000-8000-{index:012x}")
}

fn uuid(id: &str) -> Uuid {
    Uuid::parse_str(id).unwrap()
}

async fn sign_up(hito: &Services, owner: &Actor, username: &str) -> Actor {
    let credentials = || Credentials {
        username: username.into(),
        password: "artist page account password".into(),
    };
    hito.identity
        .create_user(owner, credentials())
        .await
        .unwrap();
    let session = hito.identity.login(credentials()).await.unwrap();
    hito.identity.authenticate(&session.token).await.unwrap()
}

async fn group(pool: &SqlitePool, account: &Actor, hidden: i64, shown: i64) {
    sqlx::query(
        "INSERT INTO recording_group_members(user_id,recording_id,canonical_id,proof) VALUES(?,?,?,'isrc')",
    )
    .bind(account.id())
    .bind(recording(hidden))
    .bind(recording(shown))
    .execute(pool)
    .await
    .unwrap();
}

async fn world() -> World {
    let (directory, hito, owner, main, _music) = support::library("artist-page-rows").await;
    let pool = hito.catalog.store.pool.clone();
    let both = sign_up(&hito, &owner, "both-libraries").await;
    let one = sign_up(&hito, &owner, "one-library").await;
    let extra = "extra-library".to_owned();
    sqlx::query("INSERT INTO libraries(id,name) VALUES(?,'Extra')")
        .bind(&extra)
        .execute(&pool)
        .await
        .unwrap();
    let served = connect_plugin(&pool, owner.id(), "Served").await;
    let streamed = connect_plugin(&pool, one.id(), "Streamed").await;
    let part = |library, prefix, plugin, first, count| Tracks {
        library,
        prefix,
        plugin,
        first,
        count,
        artists: 3,
    };
    seed(
        &pool,
        &[
            part(&main, "Local", false, 0, 60),
            part(&extra, "Extra", false, 200, 40),
            part(&served, "Served", true, 400, 40),
            part(&streamed, "Streamed", true, 600, 20),
        ],
    )
    .await;
    provision(&pool, owner.id(), &main).await;
    provision(&pool, owner.id(), &served).await;
    provision(&pool, one.id(), &streamed).await;
    for (library, account) in [
        (&extra, &owner),
        (&main, &both),
        (&extra, &both),
        (&extra, &one),
    ] {
        hito.identity
            .set_library_access(&owner, library, account.id(), true)
            .await
            .unwrap();
    }
    for account in [&owner, &both] {
        support::synchronize(
            &hito,
            account,
            vec![
                Action::RecordingArtistSet {
                    recording_id: uuid(&recording(6)),
                    artist: "Moved".into(),
                },
                Action::RecordingArtistSet {
                    recording_id: uuid(&recording(8)),
                    artist: "Local 2".into(),
                },
                Action::RecordingTitleSet {
                    recording_id: uuid(&recording(9)),
                    title: "Song renamed".into(),
                },
                Action::LikeSet {
                    recording_id: uuid(&recording(6)),
                    liked: true,
                },
                Action::LikeSet {
                    recording_id: uuid(&recording(10)),
                    liked: true,
                },
                Action::LikeSet {
                    recording_id: uuid(&recording(212)),
                    liked: true,
                },
            ],
        )
        .await;
        group(&pool, account, 200, 0).await;
        group(&pool, account, 212, 12).await;
        group(&pool, account, 21, 1).await;
    }
    group(&pool, &owner, 400, 0).await;
    group(&pool, &one, 201, 1).await;
    group(&pool, &one, 600, 202).await;
    World {
        hito,
        accounts: vec![("owner", owner), ("both", both), ("one", one)],
        libraries: [main, extra],
        _directory: directory,
    }
}

async fn pairs(pool: &SqlitePool, sql: &'static str, account: &str) -> Vec<(String, String)> {
    sqlx::query_as(sql)
        .bind(account)
        .fetch_all(pool)
        .await
        .unwrap()
}

struct Credits {
    main: Vec<(String, String)>,
    featured: Vec<(String, String)>,
    groups: Vec<(String, String)>,
    releases: Vec<(String, String)>,
}

impl Credits {
    async fn read(pool: &SqlitePool, account: &str) -> Self {
        Self {
            main: pairs(pool, "SELECT artist_id,recording_id FROM account_recording_credits WHERE user_id=?1 UNION SELECT artist_id,recording_id FROM account_recording_credit_members WHERE user_id=?1 AND role='main'", account).await,
            featured: pairs(pool, "SELECT artist_id,recording_id FROM account_recording_credit_members WHERE user_id=? AND role='featured'", account).await,
            groups: pairs(pool, "SELECT recording_id,canonical_id FROM recording_group_members WHERE user_id=?", account).await,
            releases: pairs(pool, "SELECT artist_id,release_id FROM account_artist_releases WHERE user_id=?", account).await,
        }
    }

    fn recordings(&self, artist: &str, main: bool) -> HashSet<&str> {
        let credited = if main { &self.main } else { &self.featured };
        let own: HashSet<&str> = matching(credited, artist);
        self.groups
            .iter()
            .filter(|(hidden, _)| own.contains(hidden.as_str()))
            .map(|(_, shown)| shown.as_str())
            .chain(own.iter().copied())
            .collect()
    }
}

fn matching<'a>(rows: &'a [(String, String)], artist: &str) -> HashSet<&'a str> {
    rows.iter()
        .filter(|(credited, _)| credited == artist)
        .map(|(_, row)| row.as_str())
        .collect()
}

fn kept(rows: &[Value], ids: &HashSet<&str>) -> Vec<Value> {
    rows.iter()
        .filter(|row| ids.contains(row["id"].as_str().unwrap()))
        .cloned()
        .collect()
}

fn page_of(rows: Vec<Value>, offset: Option<i64>, limit: Option<i64>) -> Value {
    let total = rows.len();
    let items: Vec<Value> = rows
        .into_iter()
        .skip(offset.unwrap_or(0) as usize)
        .take(limit.unwrap_or(200) as usize)
        .collect();
    json!({"items": items, "total": total})
}

fn listed<T: serde::Serialize>(page: crate::Page<T>) -> Value {
    json!({"items": page.items, "total": page.total})
}

fn searches(libraries: &[String; 2]) -> Vec<Search> {
    let whole = || Search {
        limit: Some(200),
        ..Search::default()
    };
    let mut searches: Vec<Search> = [
        CatalogSort::Title,
        CatalogSort::Recent,
        CatalogSort::Artist,
        CatalogSort::Album,
        CatalogSort::Duration,
    ]
    .into_iter()
    .map(|sort| Search {
        sort: Some(sort),
        ..whole()
    })
    .collect();
    searches.extend(libraries.iter().map(|library| Search {
        library: Some(library.clone()),
        ..whole()
    }));
    searches.extend(
        [
            RecordingAvailability::AvailableOrService,
            RecordingAvailability::NoSource,
        ]
        .map(|availability| Search {
            availability: Some(availability),
            ..whole()
        }),
    );
    searches.push(Search {
        q: Some("song".into()),
        ..whole()
    });
    searches.push(Search {
        liked: Some(true),
        ..whole()
    });
    searches.push(Search {
        q: Some("song".into()),
        liked: Some(true),
        sort: Some(CatalogSort::Recent),
        library: Some(libraries[0].clone()),
        availability: Some(RecordingAvailability::AvailableOrService),
        ..whole()
    });
    searches.push(Search {
        offset: Some(3),
        limit: Some(4),
        ..Search::default()
    });
    searches
}

fn browses(libraries: &[String; 2]) -> Vec<Browse> {
    let whole = |sort| Browse {
        sort: Some(sort),
        limit: Some(200),
        ..Browse::default()
    };
    vec![
        whole(CatalogSort::Title),
        whole(CatalogSort::Recent),
        whole(CatalogSort::Artist),
        whole(CatalogSort::Year),
        Browse {
            library: Some(libraries[1].clone()),
            ..whole(CatalogSort::Title)
        },
        Browse {
            q: Some("album 1".into()),
            ..whole(CatalogSort::Title)
        },
        Browse {
            offset: Some(1),
            limit: Some(2),
            ..Browse::default()
        },
    ]
}

#[tokio::test]
async fn an_artist_filter_keeps_exactly_the_credited_rows_in_the_same_order() {
    let world = world().await;
    let catalog = &world.hito.catalog;
    for (name, account) in &world.accounts {
        let credits = Credits::read(&catalog.store.pool, account.id()).await;
        let artists: Vec<String> =
            sqlx::query_scalar("SELECT id FROM account_artists WHERE user_id=? ORDER BY name")
                .bind(account.id())
                .fetch_all(&catalog.store.pool)
                .await
                .unwrap();
        for (case, search) in searches(&world.libraries).into_iter().enumerate() {
            let whole = Search {
                offset: None,
                limit: Some(200),
                ..search.clone()
            };
            let whole = catalog.recordings(account, whole).await.unwrap();
            assert_eq!(whole.total as usize, whole.items.len());
            let rows: Vec<Value> = whole.items.iter().map(|row| json!(row)).collect();
            let mut found = 0;
            for artist in &artists {
                for main in [true, false] {
                    let filtered = Search {
                        artist: main.then(|| artist.clone()),
                        featured_artist: (!main).then(|| artist.clone()),
                        ..search.clone()
                    };
                    let filtered = catalog.recordings(account, filtered).await.unwrap();
                    found += filtered.total;
                    assert_eq!(
                        listed(filtered),
                        page_of(
                            kept(&rows, &credits.recordings(artist, main)),
                            search.offset,
                            search.limit
                        ),
                        "{name} search {case} artist {artist} main {main}"
                    );
                }
            }
            assert_eq!(found > 0, !rows.is_empty(), "{name} search {case}");
        }
        for (case, _) in browses(&world.libraries).iter().enumerate() {
            let browse = || browses(&world.libraries).swap_remove(case);
            let whole = Browse {
                offset: None,
                limit: Some(200),
                ..browse()
            };
            let whole = catalog.releases(account, whole).await.unwrap();
            let rows: Vec<Value> = whole.items.iter().map(|row| json!(row)).collect();
            assert!(!rows.is_empty(), "{name} browse {case}");
            for artist in &artists {
                let filtered = Browse {
                    artist: Some(artist.clone()),
                    ..browse()
                };
                let filtered = catalog.releases(account, filtered).await.unwrap();
                assert_eq!(
                    listed(filtered),
                    page_of(
                        kept(&rows, &matching(&credits.releases, artist)),
                        browse().offset,
                        browse().limit
                    ),
                    "{name} browse {case} artist {artist}"
                );
            }
        }
    }
}

async fn page_of_artist(
    world: &World,
    account: usize,
    name: &str,
) -> (Vec<String>, Vec<String>, i64) {
    let actor = &world.accounts[account].1;
    let catalog = &world.hito.catalog;
    let artist = artist_named(&catalog.store.pool, actor.id(), name).await;
    let page = catalog
        .artist(actor, &artist, Browse::default())
        .await
        .unwrap();
    let ids =
        |page: crate::Page<crate::Recording>| page.items.into_iter().map(|row| row.id).collect();
    (
        ids(page.recordings),
        ids(page.featured_recordings),
        page.releases.total,
    )
}

#[tokio::test]
async fn an_artist_page_follows_groups_corrections_guests_and_library_access() {
    const OWNER: usize = 0;
    const ONE: usize = 2;
    let world = world().await;
    let (moved, _, _) = page_of_artist(&world, OWNER, "Moved").await;
    assert_eq!(moved, [recording(6)]);
    let (local, _, _) = page_of_artist(&world, OWNER, "Local 0").await;
    assert!(!local.contains(&recording(6)) && !local.contains(&recording(8)));
    let (corrected, _, _) = page_of_artist(&world, OWNER, "Local 2").await;
    assert!(corrected.contains(&recording(8)));

    let (guest, featured, albums) = page_of_artist(&world, OWNER, "Local guest").await;
    assert_eq!((guest.len(), featured, albums), (0, vec![recording(14)], 0));

    let (served, _, albums) = page_of_artist(&world, OWNER, "Served 2").await;
    assert!(served.contains(&recording(0)) && !served.contains(&recording(400)));
    assert!(albums > 0, "albums known only from a plugin are listed");

    let (extra, _, _) = page_of_artist(&world, OWNER, "Extra 1").await;
    assert!(extra.contains(&recording(0)) && !extra.contains(&recording(200)));
    assert!(extra.contains(&recording(212)) && extra.contains(&recording(12)));
    let (extra, _, _) = page_of_artist(&world, ONE, "Extra 1").await;
    assert!(extra.contains(&recording(200)) && extra.contains(&recording(201)));
    assert!(!extra.contains(&recording(0)) && !extra.contains(&recording(1)));
    let (streamed, _, _) = page_of_artist(&world, ONE, "Streamed 0").await;
    assert!(streamed.contains(&recording(202)) && !streamed.contains(&recording(600)));
}
