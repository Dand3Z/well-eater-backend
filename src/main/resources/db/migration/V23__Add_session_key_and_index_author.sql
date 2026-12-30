-- Tokens work only with the present key of the account. Accounts created earlier have none, like their tokens.
ALTER TABLE users ADD COLUMN session_key VARCHAR(36);
-- For "My products" and for removing the name of a deleted account without reading the whole catalogue.
CREATE INDEX idx_added_by__foods ON foods (added_by);
