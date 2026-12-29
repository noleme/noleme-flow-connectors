-- What the runs kept, by its name in the run, in JSON. It refers to nothing: another place can have it. Runs that are older than this have theirs in their outcome
CREATE TABLE kept_values
(
    activation TEXT NOT NULL,
    name       TEXT NOT NULL,
    content    TEXT NOT NULL,
    PRIMARY KEY (activation, name)
);
