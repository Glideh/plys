package playback

import (
	"context"
	"log/slog"
	"time"

	"github.com/google/uuid"
)

const (
	// Running sessions report their activity this often, so a crash loses little history.
	historyFlushInterval = 30 * time.Second
	historyTimeout       = 5 * time.Second
)

// Client platforms recorded with the playback history.
const (
	PlatformWeb       = "web"
	PlatformAndroidTV = "androidtv"
	PlatformFire      = "fire"
	PlatformAndroid   = "android"
	PlatformIOS       = "ios"
	PlatformVega      = "vega"
	PlatformOther     = "other"
)

// HistoryRecorder keeps the playback history; the manager reports every session to it.
type HistoryRecorder interface {
	// Begin records a session that just started and returns the history entry it is counted in.
	Begin(ctx context.Context, entry HistoryEntry) (uuid.UUID, error)
	// Add counts more activity of a session in its history entry.
	Add(ctx context.Context, id uuid.UUID, activity HistoryActivity) error
}

type HistoryEntry struct {
	UserID    uuid.UUID
	FileID    uuid.UUID
	ItemID    *uuid.UUID
	Title     string
	Platform  string
	StartedAt time.Time
	Details   SessionDetails
}

// HistoryActivity is what a session added since its previous report.
type HistoryActivity struct {
	Duration   time.Duration
	LastActive time.Time
	// SpeedSum adds up SpeedSamples measurements of FFmpeg's speed, taken while it was running.
	SpeedSum     float64
	SpeedSamples int
}

type sessionHistory struct {
	id           uuid.UUID
	recorded     time.Duration
	speedSum     float64
	speedSamples int
	flushedAt    time.Time
}

func (m *Manager) beginHistory(ctx context.Context, s *Session, req StartRequest) {
	if m.History == nil {
		return
	}
	platform := req.Platform
	if platform == "" {
		platform = PlatformOther
	}
	id, err := m.History.Begin(ctx, HistoryEntry{
		UserID: s.UserID, FileID: s.FileID, ItemID: req.ItemID, Title: req.Title, Platform: platform,
		StartedAt: s.startedAt, Details: s.details(),
	})
	if err != nil {
		slog.Warn("could not record the playback history", "session", s.ID, "err", err)
		return
	}
	s.mu.Lock()
	s.history = &sessionHistory{id: id, flushedAt: s.startedAt}
	s.mu.Unlock()
}

// sampleSpeed accumulates FFmpeg's speed for the history while it runs.
func (s *Session) sampleSpeed() {
	select {
	case <-s.done:
		return
	default:
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.history == nil || s.paused {
		return
	}
	if speed, ok := s.progress.speed(); ok {
		s.history.speedSum += speed
		s.history.speedSamples++
	}
}

// flushHistory reports the activity since the previous report; due skips sessions reported recently.
func (m *Manager) flushHistory(s *Session, now time.Time, due bool) {
	if m.History == nil {
		return
	}
	s.mu.Lock()
	h := s.history
	if h == nil || (due && now.Sub(h.flushedAt) < historyFlushInterval) {
		s.mu.Unlock()
		return
	}
	active := max(s.lastAccess.Sub(s.startedAt), 0)
	activity := HistoryActivity{
		Duration: active - h.recorded, LastActive: s.lastAccess, SpeedSum: h.speedSum, SpeedSamples: h.speedSamples,
	}
	h.recorded, h.speedSum, h.speedSamples, h.flushedAt = active, 0, 0, now
	id := h.id
	s.mu.Unlock()
	if activity.Duration <= 0 && activity.SpeedSamples == 0 {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), historyTimeout)
	defer cancel()
	if err := m.History.Add(ctx, id, activity); err != nil {
		slog.Warn("could not update the playback history", "session", s.ID, "err", err)
	}
}
