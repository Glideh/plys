package api

import (
	"context"
	"net/http"
	"reflect"
	"testing"

	"github.com/google/uuid"
)

func (e testEnv) get(t *testing.T, token, path string) map[string]any {
	t.Helper()
	r := do(t, e.h, http.MethodGet, path, token, nil)
	if r.status != http.StatusOK {
		t.Fatalf("GET %s: %d %v", path, r.status, r.body)
	}
	return r.body
}

func (e testEnv) putProgress(t *testing.T, token, id string, position, duration float64) response {
	t.Helper()
	return do(t, e.h, http.MethodPut, "/api/v1/items/"+id+"/progress", token, map[string]any{"positionSeconds": position, "durationSeconds": duration})
}

func railTitles(body map[string]any) []string {
	var out []string
	for _, it := range body["items"].([]any) {
		out = append(out, it.(map[string]any)["title"].(string))
	}
	return out
}

func TestProgressContinueAndNextUp(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	writeFiles(t, e.root, "series/Show.S01E01.mkv", "series/Show.S01E02.mkv", "series/Show.S02E01.mkv", "films/Alien.1979.mkv")
	series := e.createScannedLibrary(t, admin, "Séries", "series", "series", nil)
	films := e.createScannedLibrary(t, admin, "Films", "movies", "films", nil)

	show := e.get(t, admin, "/api/v1/libraries/"+series+"/items")["items"].([]any)[0].(map[string]any)
	showID := show["id"].(string)
	var episodes []string
	for _, season := range e.get(t, admin, "/api/v1/items/"+showID)["children"].([]any) {
		for _, ep := range e.get(t, admin, "/api/v1/items/"+season.(map[string]any)["id"].(string))["children"].([]any) {
			episodes = append(episodes, ep.(map[string]any)["id"].(string))
		}
	}
	if len(episodes) != 3 {
		t.Fatalf("expected 3 episodes, got %v", episodes)
	}
	e1, e2, e3 := episodes[0], episodes[1], episodes[2]

	if got := railTitles(e.get(t, admin, "/api/v1/me/continue-watching")); len(got) != 0 {
		t.Fatalf("nothing started yet, got %v", got)
	}
	if target := e.get(t, admin, "/api/v1/items/"+showID)["playTarget"].(map[string]any); target["id"] != e1 || target["resume"] != false {
		t.Errorf("an unwatched series starts at its first episode: %v", target)
	}

	// Started: resumable and listed.
	if r := e.putProgress(t, admin, e1, 100, 7200); r.status != http.StatusOK || r.body["watched"] != false {
		t.Fatalf("progress: %d %v", r.status, r.body)
	}
	cont := e.get(t, admin, "/api/v1/me/continue-watching")["items"].([]any)
	if len(cont) != 1 || cont[0].(map[string]any)["id"] != e1 || cont[0].(map[string]any)["showTitle"] != "Show" || cont[0].(map[string]any)["positionSeconds"].(float64) != 100 {
		t.Fatalf("continue watching: %v", cont)
	}
	if d := e.get(t, admin, "/api/v1/items/"+e1); d["positionSeconds"].(float64) != 100 || d["watched"] != false {
		t.Errorf("episode detail must give the resume point: %v", d)
	}
	if target := e.get(t, admin, "/api/v1/items/"+showID)["playTarget"].(map[string]any); target["id"] != e1 || target["resume"] != true {
		t.Errorf("a started episode is resumed from the series: %v", target)
	}

	// Under the threshold a short sample is not offered for resuming.
	e.putProgress(t, admin, e2, 10, 7200)
	if got := e.get(t, admin, "/api/v1/me/continue-watching")["items"].([]any); len(got) != 1 {
		t.Errorf("10 s is not worth resuming: %v", got)
	}

	// Finished: leaves "continue", the next episode becomes "next up".
	if r := e.putProgress(t, admin, e1, 6600, 7200); r.body["watched"] != true {
		t.Fatalf("90%% must mark as watched: %v", r.body)
	}
	if got := e.get(t, admin, "/api/v1/me/continue-watching")["items"].([]any); len(got) != 0 {
		t.Errorf("a watched episode must leave continue watching: %v", got)
	}
	next := e.get(t, admin, "/api/v1/me/next-up")["items"].([]any)
	if len(next) != 1 || next[0].(map[string]any)["id"] != e2 {
		t.Fatalf("next up must be episode 2: %v", next)
	}
	if d := e.get(t, admin, "/api/v1/items/"+e1); d["watched"] != true || d["positionSeconds"].(float64) != 0 || d["next"].(map[string]any)["id"] != e2 {
		t.Errorf("watched episode detail: %v", d)
	}
	if target := e.get(t, admin, "/api/v1/items/"+showID)["playTarget"].(map[string]any); target["id"] != e2 || target["resume"] != false {
		t.Errorf("the series continues with episode 2: %v", target)
	}
	card := e.get(t, admin, "/api/v1/libraries/"+series+"/items")["items"].([]any)[0].(map[string]any)
	if card["unwatchedCount"].(float64) != 2 || card["watched"] != false {
		t.Errorf("series card: %v", card)
	}

	// Started again: shown in "continue" only.
	e.putProgress(t, admin, e2, 600, 7200)
	if got := e.get(t, admin, "/api/v1/me/next-up")["items"].([]any); len(got) != 0 {
		t.Errorf("an episode in progress is not duplicated in next up: %v", got)
	}

	// Another user starts from scratch.
	if r := do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "alice", "password": "password123"}); r.status != http.StatusCreated {
		t.Fatalf("create user: %d %v", r.status, r.body)
	}
	alice := do(t, e.h, http.MethodPost, "/api/v1/auth/login", "", map[string]any{"username": "alice", "password": "password123", "tokenDelivery": "body"}).body["accessToken"].(string)
	if got := e.get(t, alice, "/api/v1/me/continue-watching")["items"].([]any); len(got) != 0 {
		t.Errorf("progress is per user: %v", got)
	}
	if d := e.get(t, alice, "/api/v1/items/"+e1); d["watched"] != false {
		t.Errorf("watched state is per user: %v", d)
	}

	// Marking a series watched covers all its episodes; unmarking resets them.
	if r := do(t, e.h, http.MethodPost, "/api/v1/items/"+showID+"/watched", admin, nil); r.status != http.StatusNoContent {
		t.Fatalf("mark watched: %d", r.status)
	}
	if d := e.get(t, admin, "/api/v1/items/"+showID); d["watched"] != true || d["playTarget"].(map[string]any)["rewatch"] != true {
		t.Errorf("a watched series is offered again from the start: %v", d)
	}
	if e.get(t, admin, "/api/v1/libraries/"+series+"/items")["items"].([]any)[0].(map[string]any)["watched"] != true {
		t.Error("series card must be watched")
	}
	if got := e.get(t, admin, "/api/v1/me/continue-watching")["items"].([]any); len(got) != 0 {
		t.Errorf("marking watched clears the resume points: %v", got)
	}
	if r := do(t, e.h, http.MethodDelete, "/api/v1/items/"+showID+"/watched", admin, nil); r.status != http.StatusNoContent {
		t.Fatalf("mark unwatched: %d", r.status)
	}
	if d := e.get(t, admin, "/api/v1/items/"+e3); d["watched"] != false {
		t.Errorf("unmarked episode: %v", d)
	}

	// Movies carry their own state.
	alien := e.get(t, admin, "/api/v1/libraries/"+films+"/items")["items"].([]any)[0].(map[string]any)["id"].(string)
	e.putProgress(t, admin, alien, 7000, 7200)
	if e.get(t, admin, "/api/v1/libraries/"+films+"/items")["items"].([]any)[0].(map[string]any)["watched"] != true {
		t.Error("movie card must be watched")
	}

	// Validation.
	for name, r := range map[string]response{
		"series":   e.putProgress(t, admin, showID, 10, 100),
		"negative": e.putProgress(t, admin, e1, -5, 100),
		"unknown":  e.putProgress(t, admin, "00000000-0000-0000-0000-000000000000", 1, 100),
	} {
		if r.status != http.StatusBadRequest && r.status != http.StatusNotFound {
			t.Errorf("%s: expected 400 or 404, got %d", name, r.status)
		}
	}
	if r := do(t, e.h, http.MethodPut, "/api/v1/items/"+e1+"/progress", "", map[string]any{"positionSeconds": 1}); r.status != http.StatusUnauthorized {
		t.Errorf("progress needs authentication: %d", r.status)
	}
}

func TestProgressRespectsLibraryAccess(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	writeFiles(t, e.root, "private/Bambi.1942.mkv")
	lib := e.createScannedLibrary(t, admin, "Private", "movies", "private", map[string]any{"restricted": true})
	item := e.get(t, admin, "/api/v1/libraries/"+lib+"/items")["items"].([]any)[0].(map[string]any)["id"].(string)

	if r := do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "bob", "password": "password123"}); r.status != http.StatusCreated {
		t.Fatalf("create user: %d", r.status)
	}
	bob := do(t, e.h, http.MethodPost, "/api/v1/auth/login", "", map[string]any{"username": "bob", "password": "password123", "tokenDelivery": "body"}).body["accessToken"].(string)
	if r := e.putProgress(t, bob, item, 100, 7200); r.status != http.StatusNotFound {
		t.Errorf("a restricted item must look missing: %d", r.status)
	}
	e.putProgress(t, admin, item, 100, 7200)
	if got := e.get(t, bob, "/api/v1/me/continue-watching")["items"].([]any); len(got) != 0 {
		t.Errorf("bob must not see it: %v", got)
	}
}

func TestProgressSelection(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	writeFiles(t, e.root, "movies/Alien.1979.mkv", "movies/Bambi.1942.mkv")
	lib := e.createScannedLibrary(t, admin, "Films", "movies", "movies", nil)
	items := e.get(t, admin, "/api/v1/libraries/"+lib+"/items")["items"].([]any)
	id := items[0].(map[string]any)["id"].(string)
	otherID := items[1].(map[string]any)["id"].(string)
	versionOf := func(id string) string {
		return e.get(t, admin, "/api/v1/items/"+id)["versions"].([]any)[0].(map[string]any)["id"].(string)
	}
	version, otherVersion := versionOf(id), versionOf(otherID)
	externalID := uuid.New().String()
	otherExternalID := uuid.New().String()
	if _, err := e.srv.Pool.Exec(context.Background(),
		`INSERT INTO external_subtitles (id, file_id, provider, provider_file_id, language, vtt)
		 VALUES ($1, $2, 'opensubtitles', 'fixture', 'fr', 'WEBVTT'),
		        ($3, $4, 'opensubtitles', 'fixture', 'fr', 'WEBVTT')`, externalID, version, otherExternalID, otherVersion); err != nil {
		t.Fatal(err)
	}
	put := func(selection map[string]any, position float64) response {
		return do(t, e.h, http.MethodPut, "/api/v1/items/"+id+"/progress", admin, map[string]any{
			"positionSeconds": position, "durationSeconds": 7200, "selection": selection,
		})
	}
	for _, selection := range []map[string]any{
		{"versionId": version, "audioIndex": float64(2), "subtitleIndex": float64(3), "externalSubtitleId": nil},
		{"versionId": version, "audioIndex": float64(2), "subtitleIndex": nil, "externalSubtitleId": nil},
		{"versionId": version, "audioIndex": float64(2), "subtitleIndex": nil, "externalSubtitleId": externalID},
	} {
		if r := put(selection, 120); r.status != http.StatusOK {
			t.Fatalf("save selection: %d %v", r.status, r.body)
		}
		if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; !reflect.DeepEqual(got, selection) {
			t.Fatalf("resume selection: got %v, want %v", got, selection)
		}
	}
	put(map[string]any{"versionId": version, "audioIndex": float64(2), "subtitleIndex": nil, "externalSubtitleId": nil}, 29)
	if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; got != nil {
		t.Fatalf("a non-resumable sample exposes a selection: %v", got)
	}
	put(map[string]any{"versionId": version, "audioIndex": float64(2), "subtitleIndex": nil, "externalSubtitleId": nil}, 30)
	if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; got == nil {
		t.Fatal("the resume threshold must include the saved selection")
	}
	// A report without a selection clears the saved one.
	e.putProgress(t, admin, id, 130, 7200)
	if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; got != nil {
		t.Fatalf("selection kept after a report without one: %v", got)
	}
	for _, selection := range []map[string]any{
		{"versionId": otherVersion},
		{"versionId": uuid.New().String()},
		{"versionId": version, "audioIndex": 3},
		{"versionId": version, "subtitleIndex": 2},
		{"versionId": version, "externalSubtitleId": uuid.New().String()},
		{"versionId": version, "externalSubtitleId": otherExternalID},
		{"versionId": version, "subtitleIndex": 3, "externalSubtitleId": externalID},
	} {
		if r := put(selection, 140); r.status != http.StatusBadRequest {
			t.Errorf("invalid selection accepted: %v: %d %v", selection, r.status, r.body)
		}
	}
	do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "alice", "password": "password123"})
	alice := do(t, e.h, http.MethodPost, "/api/v1/auth/login", "", map[string]any{"username": "alice", "password": "password123", "tokenDelivery": "body"}).body["accessToken"].(string)
	if got := e.get(t, alice, "/api/v1/items/"+id)["resumeSelection"]; got != nil {
		t.Fatalf("selection leaked to another user: %v", got)
	}
	assertSelectionCleared := func() {
		t.Helper()
		var cleared bool
		if err := e.srv.Pool.QueryRow(context.Background(),
			`SELECT selection IS NULL FROM playback_progress WHERE item_id = $1`, id).Scan(&cleared); err != nil {
			t.Fatal(err)
		}
		if !cleared {
			t.Fatal("watched playback must clear the stored selection")
		}
	}
	put(map[string]any{"versionId": version, "audioIndex": float64(2)}, 7000)
	assertSelectionCleared()
	if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; got != nil {
		t.Fatalf("finished playback still has a selection: %v", got)
	}
	// Clearing the watched flag starts a new playback without the previous selection.
	do(t, e.h, http.MethodDelete, "/api/v1/items/"+id+"/watched", admin, nil)
	e.putProgress(t, admin, id, 120, 7200)
	if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; got != nil {
		t.Fatalf("old selection restored after reset: %v", got)
	}
	if r := put(map[string]any{"versionId": version, "audioIndex": 2}, 120); r.status != http.StatusOK {
		t.Fatalf("new playback: %d %v", r.status, r.body)
	}
	if r := do(t, e.h, http.MethodPost, "/api/v1/items/"+id+"/watched", admin, nil); r.status != http.StatusNoContent {
		t.Fatalf("mark watched: %d %v", r.status, r.body)
	}
	assertSelectionCleared()
	if got := e.get(t, admin, "/api/v1/items/"+id)["resumeSelection"]; got != nil {
		t.Fatalf("marking watched must discard the selection: %v", got)
	}
}

func TestHomeImages(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	writeFiles(t, e.root, "series/Show.S01E01.mkv", "series/Show.S01E02.mkv", "films/Alien.1979.mkv")
	e.createScannedLibrary(t, admin, "Séries", "series", "series", nil)
	e.createScannedLibrary(t, admin, "Films", "movies", "films", nil)

	ids := map[string]string{}
	rows, err := e.srv.Pool.Query(context.Background(), `SELECT id::text, kind::text || COALESCE(episode_number::text, '') FROM items`)
	if err != nil {
		t.Fatal(err)
	}
	for rows.Next() {
		var id, key string
		if err := rows.Scan(&id, &key); err != nil {
			t.Fatal(err)
		}
		ids[key] = id
	}
	if err := rows.Err(); err != nil {
		t.Fatal(err)
	}
	set := func(key, column, path string) {
		t.Helper()
		if _, err := e.srv.Pool.Exec(context.Background(), `UPDATE items SET `+column+` = $2 WHERE id = $1`, ids[key], path); err != nil {
			t.Fatal(err)
		}
	}
	image := func(path, key, field string) any {
		t.Helper()
		for _, it := range e.get(t, admin, path)["items"].([]any) {
			if it.(map[string]any)["id"] == ids[key] {
				return it.(map[string]any)[field]
			}
		}
		t.Fatalf("%s is not in %s", key, path)
		return nil
	}
	backdrop := func(path, key string) any { t.Helper(); return image(path, key, "backdropUrl") }
	const wide = "/api/v1/images/tmdb/w780"

	e.putProgress(t, admin, ids["movie"], 100, 7200)
	e.putProgress(t, admin, ids["episode1"], 100, 7200)
	if got := backdrop("/api/v1/me/continue-watching", "movie"); got != nil {
		t.Errorf("a movie without a backdrop: %v", got)
	}
	set("movie", "backdrop_path", "/movie.jpg")
	if got := backdrop("/api/v1/me/continue-watching", "movie"); got != wide+"/movie.jpg" {
		t.Errorf("movie backdrop: %v", got)
	}
	set("series", "backdrop_path", "/show.jpg")
	if got := backdrop("/api/v1/me/continue-watching", "episode1"); got != wide+"/show.jpg" {
		t.Errorf("an episode without a still uses its series' backdrop: %v", got)
	}
	set("episode1", "thumb_path", "/still.jpg")
	if got := backdrop("/api/v1/me/continue-watching", "episode1"); got != wide+"/still.jpg" {
		t.Errorf("episode still: %v", got)
	}

	e.putProgress(t, admin, ids["episode1"], 7000, 7200)
	if got := backdrop("/api/v1/me/next-up", "episode2"); got != wide+"/show.jpg" {
		t.Errorf("next up: %v", got)
	}

	const logo = "/api/v1/images/tmdb/w500"
	if got := image("/api/v1/me/continue-watching", "movie", "logoUrl"); got != nil {
		t.Errorf("a movie without a logo: %v", got)
	}
	set("movie", "logo_path", "/movie.png")
	set("series", "logo_path", "/show.png")
	if got := image("/api/v1/me/continue-watching", "movie", "logoUrl"); got != logo+"/movie.png" {
		t.Errorf("movie logo: %v", got)
	}
	if got := image("/api/v1/me/next-up", "episode2", "logoUrl"); got != logo+"/show.png" {
		t.Errorf("an episode shows the logo of its series in next up: %v", got)
	}
	e.putProgress(t, admin, ids["episode2"], 100, 7200)
	if got := image("/api/v1/me/continue-watching", "episode2", "logoUrl"); got != logo+"/show.png" {
		t.Errorf("an episode shows the logo of its series: %v", got)
	}
}
