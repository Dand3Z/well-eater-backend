-- Version 1.0 could save a product without a unit; meals now copy it, so it must exist. Grams were always the default.
UPDATE foods SET unit = 'G' WHERE unit IS NULL;
ALTER TABLE foods MODIFY unit VARCHAR(15) NOT NULL DEFAULT 'G';
