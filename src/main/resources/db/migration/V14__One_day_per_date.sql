-- One day per date for each user; replaces the ordinary index on the same columns. UpgradeCheck reports duplicates earlier.
ALTER TABLE diet_days ADD CONSTRAINT uq_username_diet_date__diet_days UNIQUE (username, diet_date), DROP INDEX idx_username_diet_date__diet_days;
