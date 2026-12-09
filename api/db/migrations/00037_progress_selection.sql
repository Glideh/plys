-- +goose Up
ALTER TABLE playback_progress ADD COLUMN selection jsonb;

-- +goose Down
ALTER TABLE playback_progress DROP COLUMN selection;
