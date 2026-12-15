package api

import (
	"testing"
	"time"

	"github.com/google/uuid"
)

func TestMergeNextUpKeepsOneCardPerSeries(t *testing.T) {
	local, remote := uuid.New(), uuid.New()
	now := time.Now()
	episode := func(server uuid.UUID, tmdb *int32, season, number int32, updated time.Time) sourcedHomeItem {
		return sourcedHomeItem{
			homeItemDTO: homeItemDTO{ID: uuid.New(), Kind: "episode", SeasonNumber: &season, EpisodeNumber: &number, UpdatedAt: updated, SeriesTMDBID: tmdb},
			Source:      cardSourceDTO{ServerID: server},
		}
	}
	tmdb := func(id int32) *int32 { return &id }

	// Episodes 1-3 watched on this server, episode 4 on the peer yesterday: the peer's episode 5 wins and the card
	// takes the most recent activity of the series.
	behind := episode(local, tmdb(1), 1, 4, now)
	ahead := episode(remote, tmdb(1), 1, 5, now.Add(-24*time.Hour))
	// The same episode on both servers: this server's card wins.
	sameLocal := episode(local, tmdb(2), 2, 1, now.Add(-time.Hour))
	sameRemote := episode(remote, tmdb(2), 2, 1, now)
	// Series without TMDB ID cannot be matched and stay as they are.
	unknownLocal := episode(local, nil, 1, 2, now)
	unknownRemote := episode(remote, nil, 1, 2, now)
	// The next episode is already started on the peer: no "next up" card for that series.
	resumedNext := episode(local, tmdb(3), 1, 2, now)
	resumed := episode(remote, tmdb(3), 1, 2, now)
	// An earlier episode is being rewatched: the "next up" card stays.
	laterNext := episode(local, tmdb(4), 3, 1, now)
	rewatch := episode(remote, tmdb(4), 1, 1, now)

	merged := mergeNextUp(
		[]sourcedHomeItem{behind, ahead, sameRemote, sameLocal, unknownLocal, unknownRemote, resumedNext, laterNext},
		[]sourcedHomeItem{resumed, rewatch},
		local,
	)
	byID := map[uuid.UUID]sourcedHomeItem{}
	for _, item := range merged {
		byID[item.ID] = item
	}
	if len(merged) != 5 {
		t.Fatalf("merged: %+v", merged)
	}
	if got, ok := byID[ahead.ID]; !ok || !got.UpdatedAt.Equal(now) {
		t.Fatalf("furthest episode: %+v", got)
	}
	if _, ok := byID[sameLocal.ID]; !ok {
		t.Fatal("tie should keep this server's card")
	}
	if _, ok := byID[unknownLocal.ID]; !ok {
		t.Fatal("series without TMDB ID dropped")
	}
	if _, ok := byID[unknownRemote.ID]; !ok {
		t.Fatal("series without TMDB ID dropped")
	}
	if _, ok := byID[resumedNext.ID]; ok {
		t.Fatal("next episode already started elsewhere")
	}
	if _, ok := byID[laterNext.ID]; !ok {
		t.Fatal("rewatching an earlier episode hid the next one")
	}
}
