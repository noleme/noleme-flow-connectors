-- One script for SQLite and PostgreSQL: only TEXT and BIGINT, ids made by the application, times in milliseconds since 1970

CREATE TABLE flows
(
    id         TEXT   NOT NULL PRIMARY KEY,
    name       TEXT   NOT NULL UNIQUE,
    version    BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE flow_versions
(
    flow     TEXT   NOT NULL REFERENCES flows (id) ON DELETE CASCADE,
    version  BIGINT NOT NULL,
    yaml     TEXT   NOT NULL,
    saved_at BIGINT NOT NULL,
    PRIMARY KEY (flow, version)
);

-- An activation has the text that it runs: what is in the editor can run without being saved
CREATE TABLE activations
(
    id            TEXT   NOT NULL PRIMARY KEY,
    flow          TEXT   NOT NULL REFERENCES flows (id) ON DELETE CASCADE,
    yaml          TEXT   NOT NULL,
    inputs        TEXT   NOT NULL,
    origin        TEXT   NOT NULL,
    state         TEXT   NOT NULL,
    asked_at      BIGINT NOT NULL,
    started_at    BIGINT,
    stop_asked_at BIGINT,
    ended_at      BIGINT,
    outcome       TEXT
);

CREATE INDEX activations_by_flow ON activations (flow, asked_at);

-- What an activation tells as it goes, in order
CREATE TABLE activation_news
(
    activation TEXT   NOT NULL REFERENCES activations (id) ON DELETE CASCADE,
    seq        BIGINT NOT NULL,
    content    TEXT   NOT NULL,
    PRIMARY KEY (activation, seq)
);
