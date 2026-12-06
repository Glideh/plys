-- +goose Up
-- Track rules learnt from the user's choices, shared by every device:
-- {"audio": {"<original language>": "original" | "<language>"}, "subtitles": {"<audio language>": "off" | "<language>"}}.
ALTER TABLE users ADD COLUMN track_preferences jsonb NOT NULL DEFAULT '{}';

-- +goose Down
ALTER TABLE users DROP COLUMN track_preferences;
