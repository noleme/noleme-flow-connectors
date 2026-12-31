-- What programs call a flow with
ALTER TABLE endpoints ADD COLUMN verb TEXT NOT NULL DEFAULT 'POST';
