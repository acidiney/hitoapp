use hito_core::test_support::provider_audio as audio_fixture;
use hito_core::test_support::support;

use audio_fixture::AudioLibrary;
use hito_core::{
    Action, DownloadRequest, PlaylistDownloadEntryState, PlaylistDownloadQuery,
    PlaylistDownloadStatus,
};
use sqlx::{Connection, SqliteConnection, sqlite::SqliteConnectOptions};
use std::future::pending;
use uuid::Uuid;

const LAST_IN_SCAN_ORDER: Uuid = Uuid::from_u128(0xffffffff_ffff_4fff_bfff_ffffffffffff);

struct MarkedPlaylist {
    library: AudioLibrary,
    connection: SqliteConnection,
    playlist: Uuid,
    retention: String,
}

impl MarkedPlaylist {
    async fn start(entries: i64) -> Self {
        let library = AudioLibrary::start().await;
        let playlist = Uuid::new_v4();
        support::synchronize(
            &library.hito,
            &library.actor,
            vec![Action::PlaylistCreate {
                playlist_id: playlist,
                name: "Owned large playlist".into(),
            }],
        )
        .await;
        let options = SqliteConnectOptions::new()
            .filename(library.directory.path().join("hito.db"))
            .foreign_keys(true);
        let mut connection = SqliteConnection::connect_with(&options).await.unwrap();
        sqlx::query(
            "WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<?)
            INSERT INTO playlist_entries(playlist_id,id,recording_id,position)
            SELECT ?,printf('10000000-0000-4000-8000-%012x',n.i),?,n.i FROM n",
        )
        .bind(entries)
        .bind(playlist.to_string())
        .bind(&library.source.recording_id)
        .execute(&mut connection)
        .await
        .unwrap();
        let retention = library
            .hito
            .downloads
            .create_playlist(
                &library.actor,
                &playlist.to_string(),
                DownloadRequest {
                    request_id: Uuid::new_v4(),
                },
            )
            .await
            .unwrap()
            .retention_id;
        Self {
            library,
            connection,
            playlist,
            retention,
        }
    }

    async fn step(&mut self) -> bool {
        sqlx::query("UPDATE download_playlist_work SET next_attempt_at=0")
            .execute(&mut self.connection)
            .await
            .unwrap();
        sqlx::query("UPDATE download_playlist_changes SET next_dispatch_at=0")
            .execute(&mut self.connection)
            .await
            .unwrap();
        self.library
            .hito
            .downloads
            .run_next_playlist_reconciliation_until(pending())
            .await
            .unwrap()
    }

    async fn status(&self, query: PlaylistDownloadQuery) -> PlaylistDownloadStatus {
        self.library
            .hito
            .downloads
            .playlist_status(&self.library.actor, &self.playlist.to_string(), query)
            .await
            .unwrap()
    }

    async fn reconciled(&self) -> bool {
        let status = self.status(Default::default()).await;
        status.desired_revision == status.reconciled_revision
    }

    async fn reconcile_within(&mut self, steps: usize) {
        for _ in 0..steps {
            self.step().await;
            if self.reconciled().await {
                return;
            }
        }
        panic!("the playlist membership must reconcile within {steps} steps");
    }

    async fn insert(&self, entry: Uuid) {
        self.apply(vec![Action::EntryInsert {
            playlist_id: self.playlist,
            entry_id: entry,
            recording_id: Uuid::parse_str(&self.library.source.recording_id).unwrap(),
            position: 1_000_000,
        }])
        .await;
    }

    async fn apply(&self, actions: Vec<Action>) {
        support::synchronize(&self.library.hito, &self.library.actor, actions).await;
    }

    async fn entry_state(&self, entry: Uuid) -> PlaylistDownloadEntryState {
        let revision = self.status(Default::default()).await.desired_revision;
        let before = Uuid::from_u128(entry.as_u128() - 1);
        let page = self
            .status(PlaylistDownloadQuery {
                cursor: Some(format!("{}:{revision}:{before}", self.retention)),
                limit: Some(1),
            })
            .await;
        let found = page.entries.items.into_iter().next().unwrap();
        assert_eq!(found.entry_id, entry.to_string());
        found.status
    }

    async fn count(&mut self, sql: &str) -> i64 {
        sqlx::query_scalar(sql)
            .fetch_one(&mut self.connection)
            .await
            .unwrap()
    }

    async fn members(&mut self) -> i64 {
        self.count("SELECT count(*) FROM download_playlist_members")
            .await
    }
}

fn grown(entry: u128) -> Uuid {
    Uuid::from_u128(0x10000000_0000_4000_8000_000000000000 + entry)
}

#[tokio::test]
async fn a_large_playlist_is_reconciled_in_a_few_steps_without_calling_its_provider() {
    let mut marked = MarkedPlaylist::start(641).await;
    let before = marked.library.server.requests("v1/sources").await.len();
    marked.reconcile_within(8).await;
    assert_eq!(marked.members().await, 641);
    assert!(marked.library.server.requests("v1/audio").await.is_empty());
    assert_eq!(
        marked.library.server.requests("v1/sources").await.len(),
        before
    );
}

#[tokio::test]
async fn a_song_added_during_a_scan_is_considered_in_a_few_steps() {
    let mut marked = MarkedPlaylist::start(2_500).await;
    marked.step().await;
    assert!(!marked.reconciled().await);
    marked.insert(LAST_IN_SCAN_ORDER).await;
    assert_eq!(
        marked.entry_state(LAST_IN_SCAN_ORDER).await,
        PlaylistDownloadEntryState::Pending
    );
    for _ in 0..12 {
        marked.step().await;
        if marked.entry_state(LAST_IN_SCAN_ORDER).await == PlaylistDownloadEntryState::Queued {
            marked.reconcile_within(8).await;
            assert_eq!(marked.members().await, 2_501);
            return;
        }
    }
    panic!("a song added during a scan must be considered within 12 steps");
}

#[tokio::test]
async fn songs_that_leave_during_a_scan_are_pruned_and_removal_cancels_the_transfer() {
    let mut marked = MarkedPlaylist::start(1_100).await;
    marked.step().await;
    marked
        .apply(
            (1..=40)
                .map(|entry| Action::EntryRemove {
                    playlist_id: marked.playlist,
                    entry_id: grown(entry),
                })
                .collect(),
        )
        .await;
    marked.reconcile_within(12).await;
    assert_eq!(marked.members().await, 1_060);
    assert_eq!(
        marked
            .count(
                "SELECT count(*) FROM download_playlist_members member
                JOIN playlist_entries entry ON entry.id=member.entry_id AND entry.deleted=1",
            )
            .await,
        0
    );
    for _ in 0..5 {
        marked.step().await;
    }
    assert_eq!(
        marked.entry_state(grown(41)).await,
        PlaylistDownloadEntryState::Queued
    );

    marked
        .library
        .hito
        .downloads
        .remove(&marked.library.actor, &marked.retention)
        .await
        .unwrap();
    for _ in 0..60 {
        if !marked.step().await {
            break;
        }
    }
    assert_eq!(marked.members().await, 0);
    assert!(
        !marked
            .library
            .hito
            .downloads
            .run_next_job_until(pending())
            .await
            .unwrap()
    );
    assert!(marked.library.server.requests("v1/audio").await.is_empty());
}

#[tokio::test]
async fn every_replaced_recording_is_retired_when_many_change_at_once() {
    let mut marked = MarkedPlaylist::start(100).await;
    marked.reconcile_within(8).await;
    for _ in 0..5 {
        marked.step().await;
    }
    assert_eq!(
        marked.entry_state(grown(1)).await,
        PlaylistDownloadEntryState::Queued
    );
    let playlist = marked.playlist.to_string();
    let recording = marked.library.source.recording_id.clone();
    sqlx::query("WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<80)
        INSERT INTO recordings(id,library_id,title,artist,provenance)
        SELECT printf('20000000-0000-4000-8000-%012x',n.i),library_id,'Owned replaced recording',artist,'provider_response'
        FROM n CROSS JOIN recordings WHERE recordings.id=?")
        .bind(&recording).execute(&mut marked.connection).await.unwrap();
    sqlx::query("WITH RECURSIVE n(i) AS (VALUES(1) UNION ALL SELECT i+1 FROM n WHERE i<80)
        INSERT INTO download_intents(id,account_id,recording_id,library_id,access_grant_id,host_device,state,
            provider_source_id,binding_id,binding_revision,remote_source_id,installation_id,installation_revision,
            service_id,service_revision,credential_digest,audio_generation,error)
        SELECT 'replaced-' || n.i,i.account_id,printf('20000000-0000-4000-8000-%012x',n.i),
            i.library_id,i.access_grant_id,i.host_device,'failed',i.provider_source_id,i.binding_id,i.binding_revision,
            i.remote_source_id,i.installation_id,i.installation_revision,i.service_id,i.service_revision,
            i.credential_digest,i.audio_generation,'transfer_failed'
        FROM n CROSS JOIN download_intents i WHERE i.recording_id=? AND i.state='queued'")
        .bind(&recording).execute(&mut marked.connection).await.unwrap();
    let replaced = "SELECT count(*) FROM download_intents WHERE id LIKE 'replaced-%'";
    assert_eq!(marked.count(replaced).await, 80);
    sqlx::query(
        "UPDATE playlist_entries SET recording_id=replace(id,'10000000-','20000000-')
        WHERE playlist_id=? AND position<=80",
    )
    .bind(&playlist)
    .execute(&mut marked.connection)
    .await
    .unwrap();
    marked.insert(LAST_IN_SCAN_ORDER).await;
    marked.reconcile_within(8).await;
    let current = format!("{replaced} AND state='failed'");
    assert_eq!(marked.count(&current).await, 80);

    sqlx::query("UPDATE playlist_entries SET recording_id=? WHERE playlist_id=?")
        .bind(&recording)
        .bind(&playlist)
        .execute(&mut marked.connection)
        .await
        .unwrap();
    marked.insert(grown(101)).await;
    marked.reconcile_within(12).await;
    assert_eq!(marked.count(&current).await, 0);
    assert_eq!(marked.members().await, 102);
    assert_eq!(
        marked
            .count(
                "SELECT count(*) FROM download_playlist_members member
                JOIN playlist_entries entry ON entry.id=member.entry_id
                WHERE entry.recording_id IS NOT member.recording_id",
            )
            .await,
        0
    );
}
