use sqlx::{Connection, SqliteConnection, migrate::Migrator, sqlite::SqliteConnectOptions};
use std::borrow::Cow;

#[path = "fixtures/collection_artwork_schema.rs"]
mod schema;

async fn version_106() -> SqliteConnection {
    let mut connection = SqliteConnection::connect_with(
        &SqliteConnectOptions::new()
            .in_memory(true)
            .foreign_keys(true),
    )
    .await
    .unwrap();
    let all = sqlx::migrate!("./migrations");
    Migrator {
        migrations: Cow::Owned(
            all.iter()
                .filter(|migration| migration.version <= 106)
                .cloned()
                .collect(),
        ),
        ..Migrator::DEFAULT
    }
    .run(&mut connection)
    .await
    .unwrap();
    connection
}

#[tokio::test]
async fn migration_adds_only_setup_state_and_guard_triggers() {
    let connection = version_106().await;
    schema::installation_state_schema::reference(connection).await;
}

#[tokio::test]
async fn upgrading_blank_database_keeps_initial_setup_open() {
    let mut connection = version_106().await;
    sqlx::migrate!("./migrations")
        .run(&mut connection)
        .await
        .unwrap();
    let configured: i64 =
        sqlx::query_scalar("SELECT setup_completed FROM installation_state WHERE singleton = 1")
            .fetch_one(&mut connection)
            .await
            .unwrap();
    assert_eq!(configured, 0);
}

#[tokio::test]
async fn upgrading_database_with_accounts_keeps_setup_closed() {
    let mut connection = version_106().await;
    sqlx::query("INSERT INTO users(id, username, password_hash, admin) VALUES ('owner', 'owner', 'hash', 1)")
        .execute(&mut connection)
        .await
        .unwrap();
    sqlx::migrate!("./migrations")
        .run(&mut connection)
        .await
        .unwrap();
    let configured: i64 =
        sqlx::query_scalar("SELECT setup_completed FROM installation_state WHERE singleton = 1")
            .fetch_one(&mut connection)
            .await
            .unwrap();
    assert_eq!(configured, 1);
}

#[tokio::test]
async fn upgrading_database_with_a_library_and_no_accounts_keeps_setup_closed() {
    let mut connection = version_106().await;
    sqlx::query("INSERT INTO libraries(id, name) VALUES ('library', 'Music library')")
        .execute(&mut connection)
        .await
        .unwrap();
    sqlx::migrate!("./migrations")
        .run(&mut connection)
        .await
        .unwrap();
    let configured: i64 =
        sqlx::query_scalar("SELECT setup_completed FROM installation_state WHERE singleton = 1")
            .fetch_one(&mut connection)
            .await
            .unwrap();
    assert_eq!(configured, 1);
}

#[tokio::test]
async fn library_insertion_permanently_closes_setup() {
    let mut connection = version_106().await;
    sqlx::migrate!("./migrations")
        .run(&mut connection)
        .await
        .unwrap();
    sqlx::query("INSERT INTO libraries(id, name) VALUES ('library', 'Music library')")
        .execute(&mut connection)
        .await
        .unwrap();
    let configured: i64 =
        sqlx::query_scalar("SELECT setup_completed FROM installation_state WHERE singleton = 1")
            .fetch_one(&mut connection)
            .await
            .unwrap();
    assert_eq!(configured, 1);
}
