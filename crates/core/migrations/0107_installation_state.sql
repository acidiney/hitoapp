CREATE TABLE installation_state (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    setup_completed INTEGER NOT NULL CHECK (setup_completed IN (0, 1))
);

INSERT INTO installation_state(singleton, setup_completed)
VALUES (
    1,
    EXISTS(SELECT 1 FROM users) OR EXISTS(SELECT 1 FROM libraries)
);

CREATE TRIGGER installation_state_users_configured
AFTER INSERT ON users
WHEN EXISTS(
    SELECT 1 FROM installation_state WHERE singleton = 1 AND setup_completed = 0
)
BEGIN
    UPDATE installation_state SET setup_completed = 1 WHERE singleton = 1;
END;

CREATE TRIGGER installation_state_libraries_configured
AFTER INSERT ON libraries
WHEN EXISTS(
    SELECT 1 FROM installation_state WHERE singleton = 1 AND setup_completed = 0
)
BEGIN
    UPDATE installation_state SET setup_completed = 1 WHERE singleton = 1;
END;
