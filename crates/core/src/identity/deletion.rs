use super::{AccountDeletion, Actor, DeleteAccount, DeleteOwnAccount, Identity, account_data};
use crate::artist_catalog::erasure;
use crate::{Error, Result};
use std::time::Instant;
use uuid::Uuid;

impl Identity {
    #[tracing::instrument(level = "info", skip_all, err(Debug), fields(operation = "account_self_delete", request_id = %Uuid::new_v4()))]
    pub async fn delete_own_account(
        &self,
        actor: &Actor,
        request: DeleteOwnAccount,
    ) -> Result<AccountDeletion> {
        actor.require_unlocked()?;
        actor.require_session()?;
        actor.check_session(&self.store).await?;
        let current_hash = self
            .confirm_password(actor, request.current_password)
            .await?;
        self.erase_account(
            actor,
            actor.id(),
            &request.username,
            Some(&current_hash),
            request.confirm_admin_loss,
        )
        .await
    }

    #[tracing::instrument(level = "info", skip_all, err(Debug), fields(operation = "account_delete", request_id = %Uuid::new_v4()))]
    pub async fn delete_account(
        &self,
        actor: &Actor,
        account: &str,
        request: DeleteAccount,
    ) -> Result<AccountDeletion> {
        actor.require_admin()?;
        if account == actor.id() {
            return Err(Error::Conflict(
                "Sign in as another administrator to delete this account".into(),
            ));
        }
        self.erase_account(actor, account, &request.username, None, false)
            .await
    }

    async fn erase_account(
        &self,
        actor: &Actor,
        account: &str,
        expected_username: &str,
        expected_password_hash: Option<&str>,
        confirm_admin_loss: bool,
    ) -> Result<AccountDeletion> {
        let started = Instant::now();
        let mut tx = self.store.pool.begin_with("BEGIN IMMEDIATE").await?;
        actor.check_session_on(&mut tx).await?;
        let target: Option<(String, bool, String)> =
            sqlx::query_as("SELECT username, admin, password_hash FROM users WHERE id = ?")
                .bind(account)
                .fetch_optional(&mut *tx)
                .await?;
        let (username, admin, password_hash) = match target {
            Some(target) => target,
            None if expected_password_hash.is_some() => return Err(Error::Unauthorized),
            None => return Err(Error::NotFound),
        };
        if username.trim() != expected_username.trim() {
            return Err(Error::Conflict(
                "This account changed. Reload Settings.".into(),
            ));
        }
        if expected_password_hash.is_some_and(|expected| expected != password_hash.as_str()) {
            return Err(Error::Conflict(
                "Your password was just changed elsewhere. Sign in again.".into(),
            ));
        }
        if admin {
            let others: i64 =
                sqlx::query_scalar("SELECT count(*) FROM users WHERE admin = 1 AND id <> ?")
                    .bind(account)
                    .fetch_one(&mut *tx)
                    .await?;
            if others == 0 && !confirm_admin_loss {
                return Err(Error::Conflict(
                    "Confirm deleting the last administrator to continue".into(),
                ));
            }
        }
        let sessions_revoked: i64 =
            sqlx::query_scalar("SELECT count(*) FROM sessions WHERE user_id = ?")
                .bind(account)
                .fetch_one(&mut *tx)
                .await?;
        let files_queued: i64 = sqlx::query_scalar("SELECT count(*) FROM download_files WHERE account_id = ? AND state IN ('staging','ready','deleting')")
            .bind(account)
            .fetch_one(&mut *tx)
            .await?;
        sqlx::query("PRAGMA defer_foreign_keys = ON")
            .execute(&mut *tx)
            .await?;
        let rows_removed =
            erasure::scoped(&mut tx, "account", account, &account_data::statements()).await?;
        tx.commit().await?;
        self.changes.sessions_changed(account);
        self.catalog_replication.forget_account(account).await;
        if let Err(error) = self.replicas.retire_pending().await {
            tracing::warn!(
                event = "replica_retirement_pending",
                error_code = error.code(),
                "Account replica file retirement will be retried"
            );
        }
        let deletion = AccountDeletion {
            sessions_revoked: sessions_revoked as u64,
            rows_removed,
            files_queued: files_queued as u64,
        };
        tracing::info!(
            outcome = "deleted",
            sessions_revoked = deletion.sessions_revoked,
            rows_removed = deletion.rows_removed,
            files_queued = deletion.files_queued,
            elapsed_ms = started.elapsed().as_millis() as u64,
            "Account deleted"
        );
        Ok(deletion)
    }
}
