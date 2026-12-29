-- What each person has in the application: role is what their provider or the configuration gave them when they last came, and given_role what
-- an admin gave them here
ALTER TABLE people ADD COLUMN role TEXT;
ALTER TABLE people ADD COLUMN given_role TEXT;
ALTER TABLE people ADD COLUMN given_by TEXT REFERENCES people (id);
ALTER TABLE people ADD COLUMN given_at BIGINT;
ALTER TABLE people ADD COLUMN first_seen BIGINT NOT NULL DEFAULT 0;
ALTER TABLE people ADD COLUMN last_seen BIGINT NOT NULL DEFAULT 0;

-- What scripts and agents bring in place of signing in. Only the hash is kept. Without a workspace, a key is for all those of its owner
CREATE TABLE api_keys
(
    id         TEXT   NOT NULL PRIMARY KEY,
    hash       TEXT   NOT NULL UNIQUE,
    owner      TEXT   NOT NULL REFERENCES people (id) ON DELETE CASCADE,
    name       TEXT   NOT NULL,
    role       TEXT   NOT NULL,
    workspace  TEXT REFERENCES workspaces (id) ON DELETE CASCADE,
    made_at    BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    used_at    BIGINT
);
CREATE INDEX api_keys_by_owner ON api_keys (owner);

-- 1 for those that the samples made, which everyone may open while the demo is on
ALTER TABLE workspaces ADD COLUMN is_demo BIGINT NOT NULL DEFAULT 0;
