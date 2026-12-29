-- Where the flows are. The text has the connections that they share, as that of a flow has its own. Those of the default one are for all
CREATE TABLE workspaces
(
    id          TEXT   NOT NULL PRIMARY KEY,
    name        TEXT   NOT NULL,
    description TEXT   NOT NULL,
    version     BIGINT NOT NULL,
    yaml        TEXT   NOT NULL
);

INSERT INTO workspaces (id, name, description, version, yaml) VALUES ('default', 'Default', 'Its connections are for the flows of all workspaces', 1, '');

-- SQLite can only add a reference that may be null. The application always gives one
ALTER TABLE flows ADD COLUMN workspace TEXT REFERENCES workspaces (id);
UPDATE flows SET workspace = 'default';
CREATE INDEX flows_by_workspace ON flows (workspace);
