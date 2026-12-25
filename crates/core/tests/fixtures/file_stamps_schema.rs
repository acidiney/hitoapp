use sqlx::SqliteConnection;

pub const REPLACED: &[(&str, &str)] = &[("table", "local_files")];

pub fn with_stamp(ddl: &str) -> String {
    ddl.replacen(
        "audio_digest TEXT,",
        "audio_digest TEXT, file_stamp TEXT,",
        1,
    )
}

pub async fn reference(mut connection: SqliteConnection) -> SqliteConnection {
    let before = super::schema(&mut connection).await;
    sqlx::raw_sql(include_str!("../../migrations/0108_file_stamps.sql"))
        .execute(&mut connection)
        .await
        .unwrap();
    let after = super::schema(&mut connection).await;
    assert_eq!(
        before.len(),
        after.len(),
        "0108 must add no schema object and remove none"
    );
    let changed: Vec<_> = before
        .iter()
        .filter(|object| !after.contains(object))
        .map(|object| (object.0.as_str(), object.1.as_str()))
        .collect();
    assert_eq!(
        changed, REPLACED,
        "0108 must change only the local files table"
    );
    connection
}
