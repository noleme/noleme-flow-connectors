-- What each run measured of itself, in JSON. It stays after the run is deleted, until it is too old
CREATE TABLE measures
(
    activation TEXT   NOT NULL PRIMARY KEY,
    flow       TEXT   NOT NULL REFERENCES flows (id) ON DELETE CASCADE,
    at         BIGINT NOT NULL,
    content    TEXT   NOT NULL
);

CREATE INDEX measures_by_flow ON measures (flow, at);
CREATE INDEX measures_by_time ON measures (at);
