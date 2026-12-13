use hito_core::{
    CoreConfig, Credentials, DeleteOwnAccount, HostDeviceId, open,
    test_support::hang_guard::hang_guard,
};
use sqlx::{Connection, SqliteConnection, sqlite::SqliteConnectOptions};
use std::{path::Path, process::Stdio, time::Duration};
use tokio::{io::AsyncWriteExt, process::Command};

fn credentials(username: &str, password: &str) -> Credentials {
    Credentials {
        username: username.into(),
        password: password.into(),
    }
}

async fn run(database: &Path, version: i64, input: &[u8]) -> (bool, String, String) {
    let version = version.to_string();
    let mut child = Command::new(env!("CARGO_BIN_EXE_hito-server"))
        .args(["recover-administrator", "--database"])
        .arg(database)
        .args(["--expect-version", version.as_str()])
        .env("HITO_LOG_FORMAT", "json")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .kill_on_drop(true)
        .spawn()
        .expect("owned recovery process must start");
    child
        .stdin
        .take()
        .unwrap()
        .write_all(input)
        .await
        .expect("bounded recovery input must be accepted");
    let output = tokio::time::timeout(Duration::from_secs(20), child.wait_with_output())
        .await
        .expect("recovery process must finish within its deadline")
        .expect("recovery process must exit");
    (
        output.status.success(),
        String::from_utf8_lossy(&output.stdout).into_owned(),
        String::from_utf8_lossy(&output.stderr).into_owned(),
    )
}

async fn database(path: &Path) -> SqliteConnection {
    SqliteConnection::connect_with(
        &SqliteConnectOptions::new()
            .filename(path)
            .foreign_keys(true)
            .busy_timeout(Duration::from_secs(2)),
    )
    .await
    .unwrap()
}

#[tokio::test]
async fn recovery_adds_one_administrator_to_a_configured_member_only_server() {
    let directory = tempfile::tempdir().unwrap();
    let database_path = directory.path().join("hito.db");
    let services = hang_guard(
        "recovery integration fixture must open",
        open(CoreConfig::new(
            database_path.clone(),
            directory.path().join("music"),
            HostDeviceId::new("administrator-recovery").unwrap(),
        )),
    )
    .await
    .unwrap();
    let owner = services
        .identity
        .setup(credentials("previous-owner", "initial password for owner"))
        .await
        .unwrap();
    let actor = services.identity.authenticate(&owner.token).await.unwrap();
    services
        .identity
        .create_user(
            &actor,
            credentials("existing-member", "member password for recovery"),
        )
        .await
        .unwrap();
    drop(actor);
    drop(services);

    let mut connection = database(&database_path).await;
    sqlx::query("UPDATE users SET admin=0 WHERE username='previous-owner'")
        .execute(&mut connection)
        .await
        .unwrap();
    sqlx::query(
        "INSERT INTO library_members(library_id, user_id)
        SELECT libraries.id, users.id FROM libraries JOIN users ON users.username='existing-member'
        WHERE libraries.name='Music library'",
    )
    .execute(&mut connection)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO libraries(id, name, owner_id)
        SELECT 'private-existing-member', 'Personal providers', id FROM users WHERE username='existing-member'",
    )
    .execute(&mut connection)
    .await
    .unwrap();
    sqlx::query(
        "INSERT INTO library_members(library_id, user_id)
        SELECT 'private-existing-member', id FROM users WHERE username='existing-member'",
    )
    .execute(&mut connection)
    .await
    .unwrap();
    let version = sqlx::query_scalar::<_, i64>("SELECT max(version) FROM _sqlx_migrations")
        .fetch_one(&mut connection)
        .await
        .unwrap();
    let shared_before = sqlx::query_scalar::<_, i64>(
        "SELECT count(*) FROM library_members
        WHERE user_id=(SELECT id FROM users WHERE username='existing-member')
            AND library_id IN (SELECT id FROM libraries WHERE owner_id IS NULL)",
    )
    .fetch_one(&mut connection)
    .await
    .unwrap();
    let sessions_before = sqlx::query_scalar::<_, i64>("SELECT count(*) FROM sessions")
        .fetch_one(&mut connection)
        .await
        .unwrap();
    connection.close().await.unwrap();
    assert_eq!(shared_before, 1);

    let invalid = run(&database_path, version, b"new-owner\nshort\n").await;
    assert!(!invalid.0, "recovery validates the password policy");
    assert!(!invalid.1.contains("short"));
    assert!(!invalid.2.contains("short"));

    let collision = run(
        &database_path,
        version,
        b"existing-member\nrecovery collision password\n",
    )
    .await;
    assert!(!collision.0, "recovery refuses an existing member name");
    assert!(!collision.1.contains("recovery collision password"));
    assert!(!collision.2.contains("recovery collision password"));
    let extra_line = run(
        &database_path,
        version,
        b"recovered-owner\nrecovery extra line password\nextra\n",
    )
    .await;
    assert!(!extra_line.0, "recovery refuses extra credential input");
    assert!(!extra_line.1.contains("recovery extra line password"));
    assert!(!extra_line.2.contains("recovery extra line password"));
    let oversized = vec![b'x'; 1200];
    assert!(
        !run(&database_path, version, &oversized).await.0,
        "recovery bounds credential input"
    );

    let password = "fresh recovery password";
    let input = format!("recovered-owner\n{password}\n");
    let (success, stdout, stderr) = run(&database_path, version, input.as_bytes()).await;
    assert!(success, "{stderr}");
    let result: serde_json::Value = serde_json::from_str(stdout.trim()).unwrap();
    assert_eq!(result["event"], "administrator_recovery_finished");
    assert_eq!(result["outcome"], "complete");
    assert!(!stdout.contains("recovered-owner"));
    assert!(!stderr.contains("recovered-owner"));
    assert!(!stdout.contains(password));
    assert!(!stderr.contains(password));

    let mut connection = database(&database_path).await;
    let users: Vec<(String, bool)> =
        sqlx::query_as("SELECT username, admin FROM users ORDER BY username")
            .fetch_all(&mut connection)
            .await
            .unwrap();
    assert_eq!(
        users,
        vec![
            ("existing-member".into(), false),
            ("previous-owner".into(), false),
            ("recovered-owner".into(), true)
        ]
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>(
            "SELECT count(*) FROM library_members WHERE library_id=(SELECT id FROM libraries WHERE name='Music library')",
        )
        .fetch_one(&mut connection)
        .await
        .unwrap(),
        3,
        "recovery adds the administrator to the existing shared library"
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM libraries")
            .fetch_one(&mut connection)
            .await
            .unwrap(),
        2,
        "recovery does not create another library"
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>(
            "SELECT count(*) FROM library_members WHERE library_id='private-existing-member' AND user_id=(SELECT id FROM users WHERE username='existing-member')",
        )
        .fetch_one(&mut connection)
        .await
        .unwrap(),
        1,
        "the other account keeps its private library"
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>(
            "SELECT count(*) FROM library_members WHERE library_id='private-existing-member' AND user_id=(SELECT id FROM users WHERE username='recovered-owner')",
        )
        .fetch_one(&mut connection)
        .await
        .unwrap(),
        0,
        "recovery does not grant another account's private library"
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM sessions")
            .fetch_one(&mut connection)
            .await
            .unwrap(),
        sessions_before,
        "recovery creates no session for the new administrator"
    );
    assert_eq!(
        sqlx::query_scalar::<_, i64>(
            "SELECT count(*) FROM installation_state WHERE singleton=1 AND setup_completed=1"
        )
        .fetch_one(&mut connection)
        .await
        .unwrap(),
        1,
        "recovery keeps public setup closed"
    );
    connection.close().await.unwrap();

    let services = hang_guard(
        "recovered administrator must be able to sign in",
        open(CoreConfig::new(
            database_path.clone(),
            directory.path().join("music"),
            HostDeviceId::new("administrator-recovery-login").unwrap(),
        )),
    )
    .await
    .unwrap();
    let session = services
        .identity
        .login(credentials("recovered-owner", password))
        .await
        .unwrap();
    assert!(
        session.user.admin,
        "the full untruncated password authenticates"
    );
    drop(services);

    let (success, _, _) = run(
        &database_path,
        version,
        b"another-owner\nanother recovery password\n",
    )
    .await;
    assert!(
        !success,
        "recovery refuses when an administrator already exists"
    );
}

#[tokio::test]
async fn recovery_refuses_an_unknown_database_and_wrong_schema_version() {
    let directory = tempfile::tempdir().unwrap();
    let unknown = directory.path().join("unknown.db");
    let mut connection = SqliteConnection::connect_with(
        &SqliteConnectOptions::new()
            .filename(&unknown)
            .create_if_missing(true),
    )
    .await
    .unwrap();
    sqlx::query("CREATE TABLE arbitrary(value TEXT)")
        .execute(&mut connection)
        .await
        .unwrap();
    connection.close().await.unwrap();
    let (success, _, _) = run(&unknown, 1, b"owner\nfresh recovery password\n").await;
    assert!(!success, "recovery refuses an unknown database");

    let database_path = directory.path().join("hito.db");
    let services = hang_guard(
        "recovery version fixture must open",
        open(CoreConfig::new(
            database_path.clone(),
            directory.path().join("music"),
            HostDeviceId::new("administrator-recovery-version").unwrap(),
        )),
    )
    .await
    .unwrap();
    drop(services);
    let mut connection = database(&database_path).await;
    let current_version = sqlx::query_scalar::<_, i64>("SELECT max(version) FROM _sqlx_migrations")
        .fetch_one(&mut connection)
        .await
        .unwrap();
    connection.close().await.unwrap();
    assert!(
        !run(
            &database_path,
            current_version,
            b"new-owner\na fresh recovery password\n",
        )
        .await
        .0,
        "recovery leaves first-run setup available on an untouched installation"
    );
    let (success, _, _) = run(&database_path, 1, b"owner\nfresh recovery password\n").await;
    assert!(!success, "recovery requires the exact migration version");
}

#[tokio::test]
async fn recovery_restores_management_after_the_last_administrator_deletes_their_account() {
    let directory = tempfile::tempdir().unwrap();
    let database_path = directory.path().join("hito.db");
    let services = hang_guard(
        "last administrator deletion fixture must open",
        open(CoreConfig::new(
            database_path.clone(),
            directory.path().join("music"),
            HostDeviceId::new("administrator-recovery-after-deletion").unwrap(),
        )),
    )
    .await
    .unwrap();
    let owner = services
        .identity
        .setup(credentials("previous-owner", "initial password for owner"))
        .await
        .unwrap();
    let actor = services.identity.authenticate(&owner.token).await.unwrap();
    services
        .identity
        .delete_own_account(
            &actor,
            DeleteOwnAccount {
                username: "previous-owner".into(),
                current_password: "initial password for owner".into(),
                confirm_admin_loss: true,
            },
        )
        .await
        .unwrap();
    drop(actor);
    assert!(!services.identity.needs_setup().await.unwrap());
    drop(services);

    let mut connection = database(&database_path).await;
    let version = sqlx::query_scalar::<_, i64>("SELECT max(version) FROM _sqlx_migrations")
        .fetch_one(&mut connection)
        .await
        .unwrap();
    let users = sqlx::query_scalar::<_, i64>("SELECT count(*) FROM users")
        .fetch_one(&mut connection)
        .await
        .unwrap();
    let libraries = sqlx::query_scalar::<_, i64>("SELECT count(*) FROM libraries")
        .fetch_one(&mut connection)
        .await
        .unwrap();
    connection.close().await.unwrap();
    assert_eq!(users, 0);
    assert_eq!(libraries, 1);

    let (first, second) = tokio::join!(
        run(
            &database_path,
            version,
            b"recovered-owner\nfreshly restored management password\n",
        ),
        run(
            &database_path,
            version,
            b"racing-owner\nfreshly restored racing password\n",
        )
    );
    assert_ne!(
        first.0, second.0,
        "exactly one concurrent recovery succeeds"
    );
    for (success, stdout, stderr) in [&first, &second] {
        assert!(!stdout.contains("freshly restored management password"));
        assert!(!stdout.contains("freshly restored racing password"));
        assert!(!stderr.contains("freshly restored management password"));
        assert!(!stderr.contains("freshly restored racing password"));
        if *success {
            let result: serde_json::Value = serde_json::from_str(stdout.trim()).unwrap();
            assert_eq!(result["event"], "administrator_recovery_finished");
            assert_eq!(result["outcome"], "complete");
        }
    }
    let mut connection = database(&database_path).await;
    assert_eq!(
        sqlx::query_scalar::<_, i64>("SELECT count(*) FROM users WHERE admin=1")
            .fetch_one(&mut connection)
            .await
            .unwrap(),
        1,
        "racing recovery attempts create only one administrator"
    );
    connection.close().await.unwrap();

    let services = hang_guard(
        "recovered installation must remain closed to anonymous setup",
        open(CoreConfig::new(
            database_path,
            directory.path().join("music"),
            HostDeviceId::new("administrator-recovery-after-deletion-check").unwrap(),
        )),
    )
    .await
    .unwrap();
    assert!(!services.identity.needs_setup().await.unwrap());
    assert!(
        services
            .identity
            .setup(credentials("intruder", "an intruder password here"))
            .await
            .is_err(),
        "anonymous first-run setup stays closed after recovery"
    );
}
