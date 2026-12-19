use hito_core::{
    AuthSession, CoreConfig, Credentials, DeleteOwnAccount, Error, HostDeviceId, Services, open,
    test_support::hang_guard::hang_guard,
};
use sqlx::{Connection, SqliteConnection, sqlite::SqliteConnectOptions};

const PASSWORD: &str = "owned account password";

fn credentials(username: &str) -> Credentials {
    Credentials {
        username: username.into(),
        password: PASSWORD.into(),
    }
}

struct World {
    _directory: tempfile::TempDir,
    hito: Services,
    owner: AuthSession,
    member: AuthSession,
}

async fn world() -> World {
    let directory = tempfile::tempdir().unwrap();
    let hito = open(CoreConfig::new(
        directory.path().join("hito.db"),
        directory.path().join("music"),
        HostDeviceId::new("account-self-deletion").unwrap(),
    ))
    .await
    .unwrap();
    let owner = hito.identity.setup(credentials("owner")).await.unwrap();
    let actor = hito.identity.authenticate(&owner.token).await.unwrap();
    hito.identity
        .create_user(&actor, credentials("member"))
        .await
        .unwrap();
    let member = hito.identity.login(credentials("member")).await.unwrap();
    World {
        _directory: directory,
        hito,
        owner,
        member,
    }
}

fn request(username: &str, password: &str) -> DeleteOwnAccount {
    DeleteOwnAccount {
        username: username.into(),
        current_password: password.into(),
        confirm_admin_loss: false,
    }
}

#[test]
fn administrator_deletion_confirmation_is_optional_in_legacy_requests() {
    let legacy: DeleteOwnAccount = serde_json::from_value(serde_json::json!({
        "username": "owner",
        "current_password": PASSWORD
    }))
    .unwrap();
    assert_eq!(legacy.username, "owner");
}

#[tokio::test]
async fn administrator_can_confirm_deleting_their_account() {
    let world = world().await;
    let actor = world
        .hito
        .identity
        .authenticate(&world.owner.token)
        .await
        .unwrap();
    let shared = world.hito.catalog.libraries(&actor).await.unwrap();
    let member = world
        .hito
        .identity
        .authenticate(&world.member.token)
        .await
        .unwrap();
    world
        .hito
        .identity
        .set_library_access(&actor, &shared[0].id, member.user().id.as_str(), true)
        .await
        .unwrap();
    let confirmed = serde_json::from_value(serde_json::json!({
        "username": "owner",
        "current_password": PASSWORD,
        "confirm_admin_loss": true
    }))
    .unwrap();

    world
        .hito
        .identity
        .delete_own_account(&actor, confirmed)
        .await
        .unwrap();

    assert!(matches!(
        world.hito.identity.authenticate(&world.owner.token).await,
        Err(Error::Unauthorized)
    ));
    assert!(!world.hito.identity.needs_setup().await.unwrap());
    let member = world
        .hito
        .identity
        .authenticate(&world.member.token)
        .await
        .unwrap();
    assert!(!member.user().admin);
    assert_eq!(
        world.hito.catalog.libraries(&member).await.unwrap().len(),
        1
    );
}

#[tokio::test]
async fn deleting_the_only_administrator_does_not_reopen_setup_after_restart() {
    let directory = tempfile::tempdir().unwrap();
    let database = directory.path().join("hito.db");
    let hito = hang_guard(
        "sole administrator deletion fixture must start",
        open(CoreConfig::new(
            database.clone(),
            directory.path().join("music"),
            HostDeviceId::new("account-self-deletion-empty").unwrap(),
        )),
    )
    .await
    .unwrap();
    let owner = hito.identity.setup(credentials("owner")).await.unwrap();
    let actor = hito.identity.authenticate(&owner.token).await.unwrap();
    let confirmed: DeleteOwnAccount = serde_json::from_value(serde_json::json!({
        "username": "owner",
        "current_password": PASSWORD,
        "confirm_admin_loss": true
    }))
    .unwrap();

    hito.identity
        .delete_own_account(&actor, confirmed)
        .await
        .unwrap();
    drop(actor);
    drop(owner);
    drop(hito);

    let mut connection = SqliteConnection::connect_with(
        &SqliteConnectOptions::new()
            .filename(&database)
            .create_if_missing(false)
            .foreign_keys(true),
    )
    .await
    .unwrap();
    sqlx::query("DELETE FROM libraries")
        .execute(&mut connection)
        .await
        .unwrap();
    connection.close().await.unwrap();

    let restarted = hang_guard(
        "restarted sole administrator deletion fixture must open",
        open(CoreConfig::new(
            database.clone(),
            directory.path().join("music"),
            HostDeviceId::new("account-self-deletion-empty").unwrap(),
        )),
    )
    .await
    .unwrap();
    let mut connection = SqliteConnection::connect_with(
        &SqliteConnectOptions::new()
            .filename(&database)
            .create_if_missing(false)
            .read_only(true),
    )
    .await
    .unwrap();
    let (users, libraries, setup_completed): (i64, i64, i64) = sqlx::query_as(
        "SELECT (SELECT count(*) FROM users), (SELECT count(*) FROM libraries), setup_completed
         FROM installation_state WHERE singleton = 1",
    )
    .fetch_one(&mut connection)
    .await
    .unwrap();
    assert_eq!((users, libraries, setup_completed), (0, 0, 1));
    assert!(!restarted.identity.needs_setup().await.unwrap());
    assert!(matches!(
        restarted.identity.setup(credentials("attacker")).await,
        Err(Error::Conflict(_))
    ));
}

#[tokio::test]
async fn member_can_delete_only_the_authenticated_account_after_confirmation() {
    let world = world().await;
    let actor = world
        .hito
        .identity
        .authenticate(&world.member.token)
        .await
        .unwrap();

    world
        .hito
        .identity
        .delete_own_account(&actor, request("member", PASSWORD))
        .await
        .unwrap();

    assert!(matches!(
        world.hito.identity.authenticate(&world.member.token).await,
        Err(Error::Unauthorized)
    ));
    let owner = world
        .hito
        .identity
        .authenticate(&world.owner.token)
        .await
        .unwrap();
    assert_eq!(world.hito.identity.users(&owner).await.unwrap().len(), 1);
}

#[tokio::test]
async fn wrong_password_does_not_delete_or_revoke_sessions() {
    let world = world().await;
    let actor = world
        .hito
        .identity
        .authenticate(&world.member.token)
        .await
        .unwrap();

    assert!(matches!(
        world
            .hito
            .identity
            .delete_own_account(&actor, request("member", "incorrect password"))
            .await,
        Err(Error::WrongPassword)
    ));
    assert!(
        world
            .hito
            .identity
            .authenticate(&world.member.token)
            .await
            .is_ok()
    );
}

#[tokio::test]
async fn repeated_wrong_passwords_trigger_account_lockout() {
    let world = world().await;
    let actor = world
        .hito
        .identity
        .authenticate(&world.member.token)
        .await
        .unwrap();

    for _ in 0..5 {
        assert!(matches!(
            world
                .hito
                .identity
                .delete_own_account(&actor, request("member", "incorrect password"))
                .await,
            Err(Error::WrongPassword)
        ));
    }
    assert!(matches!(
        world
            .hito
            .identity
            .delete_own_account(&actor, request("member", PASSWORD))
            .await,
        Err(Error::RateLimited(_))
    ));
    assert!(
        world
            .hito
            .identity
            .authenticate(&world.member.token)
            .await
            .is_ok()
    );
}

#[tokio::test]
async fn username_must_match_authenticated_account() {
    let world = world().await;
    let actor = world
        .hito
        .identity
        .authenticate(&world.member.token)
        .await
        .unwrap();

    assert!(matches!(
        world
            .hito
            .identity
            .delete_own_account(&actor, request("owner", PASSWORD))
            .await,
        Err(Error::Conflict(_))
    ));
    assert!(
        world
            .hito
            .identity
            .authenticate(&world.member.token)
            .await
            .is_ok()
    );
}

#[tokio::test]
async fn last_administrator_cannot_delete_their_account() {
    let world = world().await;
    let actor = world
        .hito
        .identity
        .authenticate(&world.owner.token)
        .await
        .unwrap();

    assert!(matches!(
        world
            .hito
            .identity
            .delete_own_account(&actor, request("owner", PASSWORD))
            .await,
        Err(Error::Conflict(_))
    ));
    assert!(
        world
            .hito
            .identity
            .authenticate(&world.owner.token)
            .await
            .is_ok()
    );
}
