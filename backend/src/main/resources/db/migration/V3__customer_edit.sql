-- Customer edit/rename: audit fields and optimistic locking.
ALTER TABLE customer ADD COLUMN updated_at timestamptz;
ALTER TABLE customer ADD COLUMN updated_by uuid REFERENCES app_user (id);
ALTER TABLE customer ADD COLUMN version integer NOT NULL DEFAULT 0;
UPDATE customer SET updated_at = created_at;
ALTER TABLE customer ALTER COLUMN updated_at SET NOT NULL;
