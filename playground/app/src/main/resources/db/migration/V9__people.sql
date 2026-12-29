-- Those who signed in at least once, as their identity provider tells them. There is nobody without a login
CREATE TABLE people
(
    id      TEXT NOT NULL PRIMARY KEY,
    issuer  TEXT NOT NULL,
    subject TEXT NOT NULL,
    name    TEXT NOT NULL,
    email   TEXT,
    UNIQUE (issuer, subject)
);

-- What each of them may do in a workspace, besides what the application gives them
CREATE TABLE members
(
    workspace TEXT NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    person    TEXT NOT NULL REFERENCES people (id) ON DELETE CASCADE,
    role      TEXT NOT NULL,
    PRIMARY KEY (workspace, person)
);
CREATE INDEX members_by_person ON members (person);
