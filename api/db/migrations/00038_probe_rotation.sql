-- +goose Up
-- The probe now records the display rotation of phone videos. MP4 and MOV files, the only ones carrying it, are
-- probed again by the next scan.
UPDATE media_files SET probed_at = NULL WHERE container LIKE 'mov,mp4%' AND probed_at IS NOT NULL;

-- +goose Down
SELECT 1;
