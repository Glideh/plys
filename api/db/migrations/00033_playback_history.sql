-- +goose Up
-- One row per user, file and platform: playback sessions that start again within a short gap (a seek, a track
-- change, a pause past the idle timeout) are merged into the row. duration_seconds adds up the time each session was
-- streamed; speed_sum / speed_samples average FFmpeg's measured speed. details holds the latest session's diagnostic.
CREATE TABLE playback_history (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id          uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    file_id          uuid REFERENCES media_files (id) ON DELETE SET NULL,
    item_id          uuid REFERENCES items (id) ON DELETE SET NULL,
    title            text NOT NULL,
    platform         text NOT NULL,
    started_at       timestamptz NOT NULL,
    last_active_at   timestamptz NOT NULL,
    duration_seconds double precision NOT NULL DEFAULT 0,
    speed_sum        double precision NOT NULL DEFAULT 0,
    speed_samples    integer NOT NULL DEFAULT 0,
    details          jsonb NOT NULL
);

CREATE INDEX playback_history_started_idx ON playback_history (started_at DESC, id);
CREATE INDEX playback_history_merge_idx ON playback_history (user_id, file_id, platform, last_active_at DESC);

-- +goose Down
DROP TABLE playback_history;
