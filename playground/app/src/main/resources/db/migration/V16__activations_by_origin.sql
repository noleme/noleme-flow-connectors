-- What the oldest runs of each flow and origin are looked for in
CREATE INDEX activations_by_origin ON activations (flow, origin, asked_at);
