use std::{ffi::OsStr, path::PathBuf, process::ExitCode, time::Instant};
use tokio::io::AsyncReadExt;

const MAX_RECOVERY_INPUT: usize = 64 + 1 + 1024 + 1;

pub async fn run() -> Option<ExitCode> {
    let mut arguments = std::env::args_os().skip(1);
    let command = arguments.next()?;
    let started = Instant::now();
    let mut database = None;
    let mut expected = None;
    let recover_administrator = command == OsStr::new("recover-administrator");
    let valid = (command == OsStr::new("migrate") || recover_administrator) && {
        let mut valid = true;
        while let Some(flag) = arguments.next() {
            match flag.to_str() {
                Some("--database") if database.is_none() => {
                    database = arguments.next().map(PathBuf::from);
                    valid &= database.is_some();
                }
                Some("--expect-version") if expected.is_none() => {
                    expected = arguments
                        .next()
                        .and_then(|value| value.to_str()?.parse::<i64>().ok());
                    valid &= expected.is_some();
                }
                _ => {
                    valid = false;
                    break;
                }
            }
        }
        valid
    };
    if recover_administrator {
        let result = match (valid, database, expected) {
            (true, Some(database), Some(expected)) => match recovery_credentials().await {
                Ok(credentials) => match crate::shutdown_signal() {
                    Ok(shutdown) => {
                        let recovery = hito_core::recover_existing_administrator(
                            database,
                            expected,
                            credentials,
                        );
                        tokio::pin!(recovery);
                        tokio::select! {
                            result = &mut recovery => result,
                            _ = shutdown => recovery.await,
                        }
                    }
                    Err(_) => Err(hito_core::Error::Internal(
                        "Maintenance signals are unavailable".into(),
                    )),
                },
                Err(error) => Err(error),
            },
            _ => Err(hito_core::Error::Invalid(
                "Use recover-administrator --database PATH --expect-version VERSION".into(),
            )),
        };
        let elapsed = started.elapsed().as_millis() as u64;
        return Some(match result {
            Ok(()) => {
                println!(
                    "{{\"event\":\"administrator_recovery_finished\",\"outcome\":\"complete\",\"elapsed_ms\":{elapsed}}}"
                );
                ExitCode::SUCCESS
            }
            Err(error) => {
                eprintln!(
                    "{{\"event\":\"administrator_recovery_finished\",\"outcome\":\"failed\",\"error_code\":\"{}\",\"elapsed_ms\":{elapsed}}}",
                    error.code()
                );
                ExitCode::FAILURE
            }
        });
    }
    let result = match (valid, database, expected) {
        (true, Some(database), Some(expected)) => match crate::shutdown_signal() {
            Ok(shutdown) => {
                let migration = hito_core::migrate_existing(database, expected);
                tokio::pin!(migration);
                tokio::select! {
                    result = &mut migration => result,
                    _ = shutdown => migration.await,
                }
            }
            Err(_) => Err(hito_core::Error::Internal(
                "Maintenance signals are unavailable".into(),
            )),
        },
        _ => Err(hito_core::Error::Invalid(
            "Use migrate --database PATH --expect-version VERSION".into(),
        )),
    };
    let elapsed = started.elapsed().as_millis();
    Some(match result {
        Ok(outcome) => {
            println!(
                "{{\"event\":\"database_migration_finished\",\"outcome\":\"complete\",\"previous_version\":{},\"current_version\":{},\"applied_count\":{},\"elapsed_ms\":{elapsed}}}",
                outcome.previous_version, outcome.current_version, outcome.applied_count
            );
            ExitCode::SUCCESS
        }
        Err(error) => {
            eprintln!(
                "{{\"event\":\"database_migration_finished\",\"outcome\":\"failed\",\"error_code\":\"{}\",\"elapsed_ms\":{elapsed}}}",
                error.code()
            );
            ExitCode::FAILURE
        }
    })
}

async fn recovery_credentials() -> Result<hito_core::Credentials, hito_core::Error> {
    let mut input = Vec::new();
    tokio::io::stdin()
        .take((MAX_RECOVERY_INPUT + 1) as u64)
        .read_to_end(&mut input)
        .await
        .map_err(|_| {
            hito_core::Error::Invalid(
                "Read the administrator credentials from standard input".into(),
            )
        })?;
    if input.len() > MAX_RECOVERY_INPUT {
        return Err(hito_core::Error::Invalid(
            "The administrator credentials exceed the input limit".into(),
        ));
    }
    let input = String::from_utf8(input)
        .map_err(|_| hito_core::Error::Invalid("The credentials must be valid UTF-8".into()))?;
    let mut lines = input.split_terminator('\n');
    let username = lines.next().ok_or_else(|| {
        hito_core::Error::Invalid("Provide a username and password on standard input".into())
    })?;
    let password = lines.next().ok_or_else(|| {
        hito_core::Error::Invalid("Provide a username and password on standard input".into())
    })?;
    if lines.next().is_some() {
        return Err(hito_core::Error::Invalid(
            "Provide exactly two credential lines on standard input".into(),
        ));
    }
    let username = username.strip_suffix('\r').unwrap_or(username);
    let password = password.strip_suffix('\r').unwrap_or(password);
    if username.is_empty() || password.is_empty() {
        return Err(hito_core::Error::Invalid(
            "Provide a non-empty username and password".into(),
        ));
    }
    Ok(hito_core::Credentials {
        username: username.into(),
        password: password.into(),
    })
}
