-- The time that a run is for, with its zone: what its variables are made from, whenever it starts. NULL for the former ones
ALTER TABLE activations ADD COLUMN moment TEXT;
