use super::{Credentials, credentials};
use crate::{Error, Result, metadata};
use sqlx::{Connection, SqliteConnection};
use uuid::Uuid;

#[tracing::instrument(
    level = "info",
    skip_all,
    err(Debug),
    fields(operation = "administrator_recovery")
)]
pub(crate) async fn recover_administrator_on(
    connection: &mut SqliteConnection,
    credentials: Credentials,
) -> Result<()> {
    let username = credentials::validate(&credentials)?;
    let password_hash = credentials::hash(credentials.password).await?;
    let user_id = Uuid::new_v4().to_string();
    let mut transaction = connection.begin_with("BEGIN IMMEDIATE").await?;
    let configured: Option<bool> =
        sqlx::query_scalar("SELECT setup_completed FROM installation_state WHERE singleton = 1")
            .fetch_optional(&mut *transaction)
            .await?;
    if configured != Some(true) {
        return Err(Error::Conflict(
            "The Hito installation is not configured for administrator recovery".into(),
        ));
    }
    let has_administrator: bool =
        sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM users WHERE admin = 1)")
            .fetch_one(&mut *transaction)
            .await?;
    if has_administrator {
        return Err(Error::Conflict("An administrator already exists".into()));
    }
    let username_exists: bool =
        sqlx::query_scalar("SELECT EXISTS(SELECT 1 FROM users WHERE username = ? COLLATE NOCASE)")
            .bind(&username)
            .fetch_one(&mut *transaction)
            .await?;
    if username_exists {
        return Err(Error::Conflict("That username is already in use".into()));
    }
    sqlx::query("INSERT INTO users(id, username, password_hash, admin) VALUES (?, ?, ?, 1)")
        .bind(&user_id)
        .bind(&username)
        .bind(password_hash)
        .execute(&mut *transaction)
        .await?;
    let shared_libraries: Vec<String> =
        sqlx::query_scalar("SELECT id FROM libraries WHERE owner_id IS NULL ORDER BY id")
            .fetch_all(&mut *transaction)
            .await?;
    for library_id in shared_libraries {
        let inserted =
            sqlx::query("INSERT OR IGNORE INTO library_members(library_id, user_id) VALUES (?, ?)")
                .bind(&library_id)
                .bind(&user_id)
                .execute(&mut *transaction)
                .await?
                .rows_affected();
        if inserted == 1 {
            metadata::provision(&mut transaction, &user_id, &library_id).await?;
        }
    }
    transaction.commit().await?;
    tracing::info!(outcome = "recovered", "Administrator recovery completed");
    Ok(())
}
