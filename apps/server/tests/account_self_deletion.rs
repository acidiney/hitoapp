use axum::{
    Router,
    body::Body,
    http::{Request, StatusCode},
};
use hito_core::{CoreConfig, HostDeviceId, test_support::hang_guard::hang_guard};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use tower::ServiceExt;

const PASSWORD: &str = "owned self deletion test password";

async fn app() -> (tempfile::TempDir, Router) {
    let directory = tempfile::tempdir().unwrap();
    let services = hito_core::open(CoreConfig::new(
        directory.path().join("hito.db"),
        directory.path().join("music"),
        HostDeviceId::new("account-self-deletion-http").unwrap(),
    ))
    .await
    .unwrap();
    (directory, hito_server::router(services))
}

async fn send(
    app: &Router,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Value,
) -> (StatusCode, Value) {
    let mut request = Request::builder()
        .method(method)
        .uri(path)
        .header("content-type", "application/json")
        .header("x-hito-request", "1");
    if let Some(token) = token {
        request = request.header("authorization", format!("Bearer {token}"));
    }
    let response = app
        .clone()
        .oneshot(request.body(Body::from(body.to_string())).unwrap())
        .await
        .unwrap();
    let status = response.status();
    let bytes = response.into_body().collect().await.unwrap().to_bytes();
    (
        status,
        serde_json::from_slice(&bytes).unwrap_or(Value::Null),
    )
}

async fn token(app: &Router, username: &str) -> String {
    let (status, response) = send(
        app,
        "POST",
        "/api/v1/login",
        None,
        json!({"username":username,"password":PASSWORD}),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    response["token"].as_str().unwrap().to_owned()
}

async fn member_token(app: &Router) -> (String, String) {
    hang_guard("self deletion account fixture must be ready", async {
        let (status, setup) = send(
            app,
            "POST",
            "/api/v1/setup",
            None,
            json!({"username":"admin","password":PASSWORD}),
        )
        .await;
        assert_eq!(status, StatusCode::CREATED);
        let admin = setup["token"].as_str().unwrap();
        let (status, _) = send(
            app,
            "POST",
            "/api/v1/users",
            Some(admin),
            json!({"username":"member","password":PASSWORD}),
        )
        .await;
        assert_eq!(status, StatusCode::CREATED);
        (token(app, "member").await, admin.to_owned())
    })
    .await
}

#[tokio::test]
async fn bearer_self_deletion_checks_password_and_revokes_every_session() {
    let (_directory, app) = hang_guard("self deletion server fixture must start", app()).await;
    let (member, _) = member_token(&app).await;
    let second = token(&app, "member").await;

    let (status, _) = send(
        &app,
        "DELETE",
        "/api/v1/account",
        Some(&member),
        json!({"username":"member","current_password":"incorrect password"}),
    )
    .await;
    assert_eq!(status, StatusCode::UNPROCESSABLE_ENTITY);
    let (status, _) = send(
        &app,
        "DELETE",
        "/api/v1/account",
        Some(&member),
        json!({"username":"member"}),
    )
    .await;
    assert_eq!(status, StatusCode::UNPROCESSABLE_ENTITY);

    let (status, _) = send(
        &app,
        "DELETE",
        "/api/v1/account",
        Some(&member),
        json!({"username":"member","current_password":PASSWORD}),
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);
    let (status, _) = send(&app, "GET", "/api/v1/me", Some(&second), Value::Null).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn locked_session_cannot_delete_account() {
    let (_directory, app) = hang_guard("self deletion server fixture must start", app()).await;
    let (member, _) = member_token(&app).await;
    let (status, _) = send(
        &app,
        "PUT",
        "/api/v1/account/pin",
        Some(&member),
        json!({"password":PASSWORD,"pin":"4729","idle_minutes":0}),
    )
    .await;
    assert_eq!(status, StatusCode::OK);
    let (status, _) = send(
        &app,
        "POST",
        "/api/v1/account/lock",
        Some(&member),
        Value::Null,
    )
    .await;
    assert_eq!(status, StatusCode::OK);

    let (status, _) = send(
        &app,
        "DELETE",
        "/api/v1/account",
        Some(&member),
        json!({"username":"member","current_password":PASSWORD}),
    )
    .await;
    assert_eq!(status, StatusCode::LOCKED);
}

#[tokio::test]
async fn last_administrator_requires_confirmation_and_cannot_reopen_setup() {
    let (_directory, app) = hang_guard("self deletion server fixture must start", app()).await;
    let (status, setup) = hang_guard(
        "administrator account fixture must be ready",
        send(
            &app,
            "POST",
            "/api/v1/setup",
            None,
            json!({"username":"admin","password":PASSWORD}),
        ),
    )
    .await;
    assert_eq!(status, StatusCode::CREATED);
    let admin = setup["token"].as_str().unwrap();

    let (status, _) = send(
        &app,
        "DELETE",
        "/api/v1/account",
        Some(admin),
        json!({"username":"admin","current_password":PASSWORD}),
    )
    .await;
    assert_eq!(status, StatusCode::CONFLICT);

    let (status, _) = send(
        &app,
        "DELETE",
        "/api/v1/account",
        Some(admin),
        json!({
            "username":"admin",
            "current_password":PASSWORD,
            "confirm_admin_loss":true
        }),
    )
    .await;
    assert_eq!(status, StatusCode::NO_CONTENT);

    let (status, me) = send(&app, "GET", "/api/v1/me", Some(admin), Value::Null).await;
    assert_eq!(status, StatusCode::UNAUTHORIZED);
    assert!(me.get("id").is_none());
    assert!(me.get("username").is_none());

    let (status, setup) = send(&app, "GET", "/api/v1/setup", None, Value::Null).await;
    assert_eq!(status, StatusCode::OK);
    assert_eq!(setup["needs_setup"], false);

    let (status, _) = send(
        &app,
        "POST",
        "/api/v1/setup",
        None,
        json!({"username":"attacker","password":PASSWORD}),
    )
    .await;
    assert_eq!(status, StatusCode::CONFLICT);
}
