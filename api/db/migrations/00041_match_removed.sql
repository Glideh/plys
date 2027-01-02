-- +goose Up
-- Set when an administrator removes the identification of a title: scans must not identify it again on their own.
ALTER TABLE items ADD COLUMN match_removed boolean NOT NULL DEFAULT false;

-- +goose Down
ALTER TABLE items DROP COLUMN match_removed;
