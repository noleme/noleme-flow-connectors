-- What the admins of the application change in the page, in place of the configuration. value is JSON
CREATE TABLE app_settings
(
    name  TEXT NOT NULL PRIMARY KEY,
    value TEXT NOT NULL
);
