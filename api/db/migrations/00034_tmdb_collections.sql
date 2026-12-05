-- +goose Up
-- The TMDB collection (a saga such as "Alien") a movie belongs to, as TMDB reports it. Unrelated to collection_id,
-- which only holds the groupings an administrator made.
ALTER TABLE items ADD COLUMN tmdb_collection_id integer;
CREATE INDEX items_tmdb_collection_idx ON items (tmdb_collection_id) WHERE tmdb_collection_id IS NOT NULL;

-- +goose Down
DROP INDEX items_tmdb_collection_idx;
ALTER TABLE items DROP COLUMN tmdb_collection_id;
