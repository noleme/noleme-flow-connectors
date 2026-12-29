-- The flows that programs can call. asked are the inputs that a call can give, and inputs the values of the others
CREATE TABLE endpoints
(
    flow   TEXT   NOT NULL PRIMARY KEY REFERENCES flows (id) ON DELETE CASCADE,
    result TEXT   NOT NULL,
    format TEXT   NOT NULL,
    asked  TEXT   NOT NULL,
    inputs TEXT   NOT NULL,
    is_on  BIGINT NOT NULL,
    since  BIGINT NOT NULL
);
