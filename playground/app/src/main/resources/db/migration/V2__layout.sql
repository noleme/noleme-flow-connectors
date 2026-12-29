-- Where the steps are in the graph, in JSON. It isn't in a version: moving a step doesn't change a flow, and the last move wins
ALTER TABLE flows ADD COLUMN layout TEXT NOT NULL DEFAULT '{}';
