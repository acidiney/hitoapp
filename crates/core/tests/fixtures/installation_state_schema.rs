use sqlx::SqliteConnection;

pub const TABLES: &[&str] = &["installation_state"];

pub const ADDED: &[(&str, &str)] = &[
    ("table", "installation_state"),
    ("trigger", "installation_state_users_configured"),
    ("trigger", "installation_state_libraries_configured"),
];

pub async fn reference(mut connection: SqliteConnection) -> SqliteConnection {
    let before = super::schema(&mut connection).await;
    sqlx::raw_sql(include_str!("../../migrations/0107_installation_state.sql"))
        .execute(&mut connection)
        .await
        .unwrap();
    let after = super::schema(&mut connection).await;
    assert_eq!(
        after
            .iter()
            .filter(|object| ADDED.contains(&(object.0.as_str(), object.1.as_str())))
            .count(),
        ADDED.len()
    );
    assert_eq!(
        after
            .into_iter()
            .filter(|object| !ADDED.contains(&(object.0.as_str(), object.1.as_str())))
            .collect::<Vec<_>>(),
        before
    );
    connection
}
