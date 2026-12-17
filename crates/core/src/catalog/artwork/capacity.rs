use crate::{Error, Result};
use sqlx::SqliteConnection;

pub(super) const RESERVATION_BYTES: i64 = 2 * 1024 * 1024;
const ACCOUNT_BYTES: i64 = 128 * 1024 * 1024;
const GLOBAL_BYTES: i64 = 256 * 1024 * 1024;

pub(super) struct Usage {
    account_bytes: i64,
    global_bytes: i64,
    account_pending: i64,
    global_pending: i64,
}

pub(super) async fn usage(
    connection: &mut SqliteConnection,
    account: &str,
    publishing_fetch: Option<&str>,
) -> Result<Usage> {
    let account_bytes: i64 = sqlx::query_scalar(
        "SELECT coalesce(sum(length(bytes)),0) FROM artwork_assets WHERE user_id = ?",
    )
    .bind(account)
    .fetch_one(&mut *connection)
    .await?;
    let global_bytes: i64 =
        sqlx::query_scalar("SELECT coalesce(sum(length(bytes)),0) FROM artwork_assets")
            .fetch_one(&mut *connection)
            .await?;
    let (account_pending, account_reserved): (i64, i64) = sqlx::query_as(
        "SELECT count(*),coalesce(sum(reservation_bytes),0) FROM artwork_fetches
         WHERE user_id = ? AND status IN ('queued','running') AND (? IS NULL OR id != ?)",
    )
    .bind(account)
    .bind(publishing_fetch)
    .bind(publishing_fetch)
    .fetch_one(&mut *connection)
    .await?;
    let (global_pending, global_reserved): (i64, i64) = sqlx::query_as(
        "SELECT count(*),coalesce(sum(reservation_bytes),0) FROM artwork_fetches
         WHERE status IN ('queued','running') AND (? IS NULL OR id != ? OR user_id != ?)",
    )
    .bind(publishing_fetch)
    .bind(publishing_fetch)
    .bind(account)
    .fetch_one(connection)
    .await?;
    Ok(Usage {
        account_bytes: account_bytes + account_reserved,
        global_bytes: global_bytes + global_reserved,
        account_pending,
        global_pending,
    })
}

pub(super) async fn admit_job(connection: &mut SqliteConnection, account: &str) -> Result<()> {
    let pending = usage(connection, account, None).await?;
    if pending.account_pending >= 16 || pending.global_pending >= 128 {
        return Err(Error::ArtworkAdmissionBusy);
    }
    admit_image(connection, account).await
}

pub(super) async fn admit_image(connection: &mut SqliteConnection, account: &str) -> Result<()> {
    release(connection, account, None, None, RESERVATION_BYTES).await?;
    admit(usage(connection, account, None).await?)
}

pub(super) async fn release(
    connection: &mut SqliteConnection,
    account: &str,
    publishing_fetch: Option<&str>,
    kept: Option<&str>,
    incoming: i64,
) -> Result<()> {
    let current = usage(connection, account, publishing_fetch).await?;
    let over = current.account_bytes + incoming - ACCOUNT_BYTES;
    if over > 0 {
        evict_oldest(connection, Some(account), account, kept, over).await?;
    }
    let current = usage(connection, account, publishing_fetch).await?;
    let over = current.global_bytes + incoming - GLOBAL_BYTES;
    if over > 0 {
        evict_oldest(connection, None, account, kept, over).await?;
    }
    Ok(())
}

async fn evict_oldest(
    connection: &mut SqliteConnection,
    owner: Option<&str>,
    account: &str,
    kept: Option<&str>,
    bytes: i64,
) -> Result<()> {
    let victims: Vec<(String, String, i64)> = sqlx::query_as(
        "SELECT user_id,content_hash,size FROM (
            SELECT user_id,content_hash,length(bytes) AS size,
                sum(length(bytes)) OVER (ORDER BY created_at,user_id,content_hash
                    ROWS UNBOUNDED PRECEDING) - length(bytes) AS freed_before
            FROM artwork_assets
            WHERE (? IS NULL OR user_id = ?) AND NOT (user_id = ? AND content_hash IS ?)
         ) WHERE freed_before < ?",
    )
    .bind(owner)
    .bind(owner)
    .bind(account)
    .bind(kept)
    .bind(bytes)
    .fetch_all(&mut *connection)
    .await?;
    for (user, hash, _) in &victims {
        for table in [
            "recording_artwork",
            "release_artwork",
            "playlist_artwork",
            "cover_art_lookups",
        ] {
            sqlx::query(&format!(
                "DELETE FROM {table} WHERE user_id = ? AND content_hash = ?"
            ))
            .bind(user)
            .bind(hash)
            .execute(&mut *connection)
            .await?;
        }
        sqlx::query("DELETE FROM artwork_assets WHERE user_id = ? AND content_hash = ?")
            .bind(user)
            .bind(hash)
            .execute(&mut *connection)
            .await?;
    }
    if !victims.is_empty() {
        tracing::info!(
            event = "artwork_released",
            scope = if owner.is_some() { "account" } else { "global" },
            assets = victims.len(),
            bytes = victims.iter().map(|(_, _, size)| size).sum::<i64>(),
            "Oldest artwork released to make room"
        );
    }
    Ok(())
}

fn admit(usage: Usage) -> Result<()> {
    if usage.account_bytes + RESERVATION_BYTES > ACCOUNT_BYTES
        || usage.global_bytes + RESERVATION_BYTES > GLOBAL_BYTES
    {
        return Err(Error::ArtworkStorageFull);
    }
    Ok(())
}

pub(super) fn publication(before: Usage, after: Usage) -> Result<()> {
    if !within(before.account_bytes, after.account_bytes, ACCOUNT_BYTES)
        || !within(before.global_bytes, after.global_bytes, GLOBAL_BYTES)
    {
        return Err(Error::ArtworkStorageFull);
    }
    Ok(())
}

fn within(before: i64, after: i64, limit: i64) -> bool {
    after <= limit || after <= before
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{CoreConfig, HostDeviceId, Services, open};

    const MIB: i64 = 1024 * 1024;
    const COVER: i64 = 2 * MIB;

    fn account(bytes: i64) -> Usage {
        Usage {
            account_bytes: bytes,
            global_bytes: bytes,
            account_pending: 0,
            global_pending: 0,
        }
    }

    #[test]
    fn many_small_covers_are_admitted_while_bytes_remain() {
        assert!(admit(account(80 * MIB)).is_ok());
    }

    #[test]
    fn a_full_byte_budget_refuses_when_nothing_can_be_released() {
        assert!(matches!(
            admit(account(127 * MIB)),
            Err(Error::ArtworkStorageFull)
        ));
    }

    struct Library {
        _directory: tempfile::TempDir,
        hito: Services,
    }

    async fn library() -> Library {
        let directory = tempfile::tempdir().unwrap();
        let music = directory.path().join("music");
        std::fs::create_dir(&music).unwrap();
        let hito = open(CoreConfig::new(
            directory.path().join("hito.db"),
            music,
            HostDeviceId::new("artwork-capacity-release").unwrap(),
        ))
        .await
        .unwrap();
        Library {
            _directory: directory,
            hito,
        }
    }

    fn hash(owner: &str, index: i64) -> String {
        format!("{owner:a>8}{index:056x}")
    }

    fn mbid(owner: &str, index: i64) -> String {
        format!("{:0>8}-0000-4000-8000-{index:012}", owner.len())
    }

    async fn fill(library: &Library, owner: &str, covers: i64, oldest: i64) {
        let pool = &library.hito.catalog.store.pool;
        sqlx::query("INSERT OR IGNORE INTO users(id,username,password_hash) VALUES (?,?,'x')")
            .bind(owner)
            .bind(owner)
            .execute(pool)
            .await
            .unwrap();
        for index in 0..covers {
            sqlx::query(
                "INSERT INTO artwork_assets(user_id,content_hash,content_type,width,height,bytes,created_at)
                 VALUES (?,?,'image/png',1,1,zeroblob(?),?)",
            )
            .bind(owner)
            .bind(hash(owner, index))
            .bind(COVER)
            .bind(oldest + index)
            .execute(pool)
            .await
            .unwrap();
            sqlx::query(
                "INSERT INTO cover_art_lookups(user_id,kind,mbid,state,content_hash) VALUES (?,'release',?,'ready',?)",
            )
            .bind(owner)
            .bind(mbid(owner, index))
            .bind(hash(owner, index))
            .execute(pool)
            .await
            .unwrap();
        }
    }

    async fn kept(library: &Library, owner: &str, index: i64) -> (bool, bool) {
        let pool = &library.hito.catalog.store.pool;
        let asset: bool = sqlx::query_scalar(
            "SELECT EXISTS(SELECT 1 FROM artwork_assets WHERE user_id = ? AND content_hash = ?)",
        )
        .bind(owner)
        .bind(hash(owner, index))
        .fetch_one(pool)
        .await
        .unwrap();
        let lookup: bool = sqlx::query_scalar(
            "SELECT EXISTS(SELECT 1 FROM cover_art_lookups WHERE user_id = ? AND mbid = ?)",
        )
        .bind(owner)
        .bind(mbid(owner, index))
        .fetch_one(pool)
        .await
        .unwrap();
        (asset, lookup)
    }

    #[tokio::test]
    async fn a_full_account_releases_its_oldest_cover_instead_of_refusing() {
        let library = library().await;
        let covers = ACCOUNT_BYTES / COVER;
        fill(&library, "owner", covers, 1_000).await;
        let mut connection = library.hito.catalog.store.pool.acquire().await.unwrap();
        admit_image(&mut connection, "owner").await.unwrap();
        assert_eq!(kept(&library, "owner", 0).await, (false, false));
        for index in 1..covers {
            assert_eq!(kept(&library, "owner", index).await, (true, true));
        }
    }

    #[tokio::test]
    async fn the_cover_being_published_is_never_released_for_itself() {
        let library = library().await;
        let covers = ACCOUNT_BYTES / COVER;
        fill(&library, "owner", covers + 1, 1_000).await;
        let mut connection = library.hito.catalog.store.pool.acquire().await.unwrap();
        let newest = hash("owner", 0);
        release(&mut connection, "owner", None, Some(&newest), 0)
            .await
            .unwrap();
        assert_eq!(kept(&library, "owner", 0).await, (true, true));
        assert_eq!(kept(&library, "owner", 1).await, (false, false));
        assert_eq!(kept(&library, "owner", 2).await, (true, true));
    }

    #[tokio::test]
    async fn a_full_server_releases_the_oldest_cover_of_any_account() {
        let library = library().await;
        let each = ACCOUNT_BYTES / COVER;
        fill(&library, "first", each, 1_000).await;
        fill(&library, "second", each - 1, 2_000).await;
        fill(&library, "third", 1, 3_000).await;
        let mut connection = library.hito.catalog.store.pool.acquire().await.unwrap();
        admit_image(&mut connection, "third").await.unwrap();
        assert_eq!(kept(&library, "first", 0).await, (false, false));
        assert_eq!(kept(&library, "first", 1).await, (true, true));
        assert_eq!(kept(&library, "second", 0).await, (true, true));
        assert_eq!(kept(&library, "third", 0).await, (true, true));
    }
}
