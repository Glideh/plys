package api

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"toto/api/internal/httpx"
	"toto/api/internal/playback"
	"toto/api/internal/store"
)

const (
	// A session starting again this soon after the previous one of the same user, file and platform is counted in
	// the same history entry: seeks, track changes and short breaks restart the session.
	playbackHistoryMergeGap = 30 * time.Minute
	defaultHistoryPageSize  = 50
	maxHistoryPageSize      = 200
)

// PlaybackHistory stores the playback history reported by the playback manager.
type PlaybackHistory struct {
	q *store.Queries
}

func NewPlaybackHistory(q *store.Queries) *PlaybackHistory {
	return &PlaybackHistory{q: q}
}

func (h *PlaybackHistory) Begin(ctx context.Context, entry playback.HistoryEntry) (uuid.UUID, error) {
	details, err := json.Marshal(entry.Details)
	if err != nil {
		return uuid.Nil, err
	}
	fileID := entry.FileID
	id, err := h.q.FindRecentPlaybackHistory(ctx, store.FindRecentPlaybackHistoryParams{
		UserID: entry.UserID, FileID: &fileID, Platform: entry.Platform, Since: entry.StartedAt.Add(-playbackHistoryMergeGap),
	})
	if err == nil {
		return id, h.q.ResumePlaybackHistory(ctx, store.ResumePlaybackHistoryParams{
			ID: id, ItemID: entry.ItemID, Title: entry.Title, StartedAt: entry.StartedAt, Details: details,
		})
	}
	if !errors.Is(err, pgx.ErrNoRows) {
		return uuid.Nil, err
	}
	return h.q.CreatePlaybackHistory(ctx, store.CreatePlaybackHistoryParams{
		UserID: entry.UserID, FileID: &fileID, ItemID: entry.ItemID, Title: entry.Title, Platform: entry.Platform,
		StartedAt: entry.StartedAt, Details: details,
	})
}

func (h *PlaybackHistory) Add(ctx context.Context, id uuid.UUID, activity playback.HistoryActivity) error {
	return h.q.AddPlaybackHistoryActivity(ctx, store.AddPlaybackHistoryActivityParams{
		ID: id, DurationSeconds: activity.Duration.Seconds(), LastActiveAt: activity.LastActive,
		SpeedSum: activity.SpeedSum, SpeedSamples: int32(activity.SpeedSamples),
	})
}

// playbackPlatform names the client from its User-Agent: browsers send their own, the Android clients
// "Plys-TV/<version>", "Plys-Fire/<version>" (Fire OS) or "Plys-Android/<version>", the iOS client
// "Plys-iOS/<version>", the Vega OS client "Plys-Vega/<version>". Fire OS apps up to 1.1.1 are named "Plys-TV" too.
func playbackPlatform(userAgent string) string {
	switch {
	case strings.HasPrefix(userAgent, "Plys-TV/"):
		return playback.PlatformAndroidTV
	case strings.HasPrefix(userAgent, "Plys-Fire/"):
		return playback.PlatformFire
	case strings.HasPrefix(userAgent, "Plys-Android/"):
		return playback.PlatformAndroid
	case strings.HasPrefix(userAgent, "Plys-iOS/"):
		return playback.PlatformIOS
	case strings.HasPrefix(userAgent, "Plys-Vega/"):
		return playback.PlatformVega
	case strings.HasPrefix(userAgent, "Mozilla/"):
		return playback.PlatformWeb
	}
	return playback.PlatformOther
}

type playbackHistoryMediaDTO struct {
	// ItemID is absent once the item was removed from the library.
	ItemID        *uuid.UUID `json:"itemId"`
	Title         string     `json:"title"`
	Kind          *string    `json:"kind,omitempty"`
	SeriesTitle   *string    `json:"seriesTitle,omitempty"`
	SeasonNumber  *int32     `json:"seasonNumber,omitempty"`
	EpisodeNumber *int32     `json:"episodeNumber,omitempty"`
}

type playbackHistoryDTO struct {
	ID              uuid.UUID               `json:"id"`
	User            playbackUserDTO         `json:"user"`
	Media           playbackHistoryMediaDTO `json:"media"`
	Platform        string                  `json:"platform"`
	StartedAt       time.Time               `json:"startedAt"`
	LastActiveAt    time.Time               `json:"lastActiveAt"`
	DurationSeconds float64                 `json:"durationSeconds"`
	// Speed is FFmpeg's average measured speed, absent when it was never measured.
	Speed *float64 `json:"speed,omitempty"`
	playback.SessionDetails
}

func (s *Server) listPlaybackHistory(w http.ResponseWriter, r *http.Request) {
	qs := r.URL.Query()
	limit, err := intParam(qs.Get("limit"), defaultHistoryPageSize, 1, maxHistoryPageSize)
	if err != nil {
		httpx.Error(w, http.StatusBadRequest, "validation", "limit "+err.Error())
		return
	}
	offset, err := intParam(qs.Get("offset"), 0, 0, 1<<30)
	if err != nil {
		httpx.Error(w, http.StatusBadRequest, "validation", "offset "+err.Error())
		return
	}
	total, err := s.q.CountPlaybackHistory(r.Context())
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	rows, err := s.q.ListPlaybackHistory(r.Context(), store.ListPlaybackHistoryParams{Off: int32(offset), Lim: int32(limit)})
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	items := make([]playbackHistoryDTO, 0, len(rows))
	for _, row := range rows {
		item := playbackHistoryDTO{
			ID:   row.ID,
			User: playbackUserDTO{ID: row.UserID, DisplayName: aliasOr(row.Alias, row.Username), AvatarUpdatedAt: row.AvatarUpdatedAt},
			Media: playbackHistoryMediaDTO{
				ItemID: row.ItemID, Title: row.Title, Kind: row.ItemKind, SeriesTitle: row.SeriesTitle,
				SeasonNumber: row.SeasonNumber, EpisodeNumber: row.EpisodeNumber,
			},
			Platform: row.Platform, StartedAt: row.StartedAt, LastActiveAt: row.LastActiveAt, DurationSeconds: row.DurationSeconds,
		}
		if row.SpeedSamples > 0 {
			speed := row.SpeedSum / float64(row.SpeedSamples)
			item.Speed = &speed
		}
		if err := json.Unmarshal(row.Details, &item.SessionDetails); err != nil {
			httpx.InternalError(w, r, err)
			return
		}
		if item.Reasons == nil {
			item.Reasons = []playback.Reason{}
		}
		items = append(items, item)
	}
	w.Header().Set("Cache-Control", "no-store")
	httpx.JSON(w, http.StatusOK, map[string]any{"items": items, "total": total, "offset": offset, "limit": limit})
}
