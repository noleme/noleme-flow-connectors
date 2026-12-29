-- When a flow runs by itself. next_at is null if it is off, or always active
CREATE TABLE schedules
(
    flow    TEXT   NOT NULL PRIMARY KEY REFERENCES flows (id) ON DELETE CASCADE,
    timing  TEXT   NOT NULL,
    inputs  TEXT   NOT NULL,
    is_on   BIGINT NOT NULL,
    since   BIGINT NOT NULL,
    next_at BIGINT,
    skipped BIGINT NOT NULL
);
