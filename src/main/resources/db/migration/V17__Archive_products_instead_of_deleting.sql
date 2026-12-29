-- Archived products stay in saved meals. Lists show only rows with to_delete = FALSE, so NULL must not hide a product.
UPDATE foods SET to_delete = FALSE WHERE to_delete IS NULL;
ALTER TABLE foods MODIFY to_delete BOOLEAN NOT NULL DEFAULT FALSE, ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;
