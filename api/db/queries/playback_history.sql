-- name: FindRecentPlaybackHistory :one
SELECT id FROM playback_history
WHERE user_id = @user_id AND file_id = @file_id AND platform = @platform AND last_active_at >= @since
ORDER BY last_active_at DESC
LIMIT 1;

-- name: CreatePlaybackHistory :one
INSERT INTO playback_history (user_id, file_id, item_id, title, platform, started_at, last_active_at, details)
VALUES (@user_id, @file_id, @item_id, @title, @platform, @started_at, @started_at, @details)
RETURNING id;

-- name: ResumePlaybackHistory :exec
UPDATE playback_history
SET item_id = @item_id, title = @title, last_active_at = greatest(last_active_at, @started_at), details = @details
WHERE id = @id;

-- name: AddPlaybackHistoryActivity :exec
UPDATE playback_history
SET duration_seconds = duration_seconds + @duration_seconds::float8,
    last_active_at   = greatest(last_active_at, @last_active_at),
    speed_sum        = speed_sum + @speed_sum::float8,
    speed_samples    = speed_samples + @speed_samples::int
WHERE id = @id;

-- name: CountPlaybackHistory :one
SELECT count(*) FROM playback_history;

-- name: ListPlaybackHistory :many
SELECT h.id, h.user_id, h.item_id, h.platform, h.started_at, h.last_active_at, h.duration_seconds,
       h.speed_sum, h.speed_samples, h.details,
       coalesce(i.title, h.title)::text AS title, i.kind AS item_kind, i.season_number, i.episode_number,
       series.title AS series_title,
       u.username, u.alias, u.avatar_updated_at
FROM playback_history h
JOIN users u ON u.id = h.user_id
LEFT JOIN items i ON i.id = h.item_id
LEFT JOIN items season ON season.id = i.parent_id AND i.kind = 'episode'
LEFT JOIN items series ON series.id = season.parent_id
ORDER BY h.started_at DESC, h.id
LIMIT @lim OFFSET @off;
