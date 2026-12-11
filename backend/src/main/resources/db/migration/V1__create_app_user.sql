CREATE TABLE app_user (
    id INTEGER PRIMARY KEY,
    username TEXT NOT NULL COLLATE NOCASE UNIQUE
        CHECK (
            length(username) BETWEEN 1 AND 64
            AND username NOT GLOB '*[^a-zA-Z0-9._-]*'
        ),
    password_hash TEXT NOT NULL
        CHECK (length(password_hash) = 60),
    created_at TEXT NOT NULL
        DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
) STRICT;
