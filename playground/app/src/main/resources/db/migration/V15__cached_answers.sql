-- How long an answer is sent again to the calls that give the same inputs. Null: each call runs the flow
ALTER TABLE endpoints ADD COLUMN cache_seconds BIGINT;
