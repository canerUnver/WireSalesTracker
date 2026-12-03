-- A customer belongs to exactly one rep. owner_id already holds the creator for every existing row (NOT NULL since V2),
-- so no data changes. Re-assert the constraint and index the column that every rep query now filters on.
ALTER TABLE customer ALTER COLUMN owner_id SET NOT NULL;
CREATE INDEX idx_customer_owner ON customer (owner_id);
