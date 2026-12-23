-- +goose Up
-- The playback history no longer keeps the legacy videoAccel field of its details, replaced by videoPipeline.
UPDATE playback_history SET details = details - 'videoAccel' WHERE details ? 'videoAccel';

-- +goose Down
SELECT 1;
