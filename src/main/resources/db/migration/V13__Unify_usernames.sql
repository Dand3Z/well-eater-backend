-- One spelling of each name: lower case, no outer spaces. UsernameCollisionCheck stops the upgrade earlier
-- when two accounts would get the same name. The name is also stored with diary days and products.
UPDATE diet_days SET username = LOWER(TRIM(username));
UPDATE foods SET added_by = LOWER(TRIM(added_by));
UPDATE users SET username = LOWER(TRIM(username));
