use hito_core::{
    AuthSession, CoreConfig, Credentials, DeleteOwnAccount, Error, HostDeviceId, Services, open,
};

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
    }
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
