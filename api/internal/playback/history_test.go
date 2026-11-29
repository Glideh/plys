package playback

import (
	"context"
	"testing"
	"time"

	"github.com/google/uuid"
)

type fakeHistory struct {
	activity []HistoryActivity
}

func (f *fakeHistory) Begin(context.Context, HistoryEntry) (uuid.UUID, error) { return uuid.New(), nil }

func (f *fakeHistory) Add(_ context.Context, _ uuid.UUID, activity HistoryActivity) error {
	f.activity = append(f.activity, activity)
	return nil
}

func TestHistoryActivity(t *testing.T) {
	recorder := &fakeHistory{}
	m := &Manager{History: recorder}
	start := time.Unix(1000, 0)
	s := &Session{ID: "s", done: make(chan struct{}), progress: newProgress(), startedAt: start, lastAccess: start}
	m.beginHistory(context.Background(), s, StartRequest{})

	now := start.Add(4 * time.Second)
	s.progress.now = func() time.Time { return now }
	// Two measurements at 0.5x and 1.5x average to 1x; a paused FFmpeg is not measured.
	s.progress.samples = []progressSample{{at: now.Add(-2 * time.Second), out: 0}, {at: now, out: time.Second}}
	s.sampleSpeed()
	s.progress.samples = []progressSample{{at: now.Add(-2 * time.Second), out: 0}, {at: now, out: 3 * time.Second}}
	s.sampleSpeed()
	s.paused = true
	s.sampleSpeed()
	s.paused = false

	s.lastAccess = start.Add(10 * time.Second)
	m.flushHistory(s, start.Add(10*time.Second), true)
	if len(recorder.activity) != 0 {
		t.Fatalf("activity reported before the flush interval: %v", recorder.activity)
	}
	m.flushHistory(s, start.Add(historyFlushInterval), true)
	if len(recorder.activity) != 1 {
		t.Fatalf("activity not reported: %v", recorder.activity)
	}
	got := recorder.activity[0]
	if got.Duration != 10*time.Second || got.SpeedSamples != 2 || got.SpeedSum != 2 || !got.LastActive.Equal(s.lastAccess) {
		t.Errorf("first report = %+v", got)
	}

	// Only what the session added since is reported, and nothing when it added nothing.
	s.lastAccess = start.Add(25 * time.Second)
	m.flushHistory(s, start.Add(time.Hour), false)
	m.flushHistory(s, start.Add(time.Hour), false)
	if len(recorder.activity) != 2 || recorder.activity[1].Duration != 15*time.Second || recorder.activity[1].SpeedSamples != 0 {
		t.Errorf("later reports = %+v", recorder.activity)
	}
}
