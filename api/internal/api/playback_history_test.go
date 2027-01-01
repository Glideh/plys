package api

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"

	"toto/api/internal/playback"
)

func TestPlaybackPlatform(t *testing.T) {
	for ua, want := range map[string]string{
		"Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36": playback.PlatformWeb,
		"Plys-TV/0.8.0":      playback.PlatformAndroidTV,
		"Plys-Fire/1.2.0":    playback.PlatformFire,
		"Plys-Android/1.0.0": playback.PlatformAndroid,
		"Plys-iOS/0.7.17":    playback.PlatformIOS,
		"Plys-Vega/1.1.1":    playback.PlatformVega,
		"":                   playback.PlatformOther,
		"curl/8.5.0":         playback.PlatformOther,
	} {
		if got := playbackPlatform(ua); got != want {
			t.Errorf("playbackPlatform(%q) = %q, want %q", ua, got, want)
		}
	}
}

func TestAdminPlaybackHistory(t *testing.T) {
	const path = "/api/v1/admin/playback/history"
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "alice", "password": "password123"})
	alice := do(t, e.h, http.MethodPost, "/api/v1/auth/login", "", map[string]any{"username": "alice", "password": "password123"}).body["accessToken"].(string)

	if r := do(t, e.h, http.MethodGet, path, "", nil); r.status != http.StatusUnauthorized {
		t.Fatalf("unauthenticated request: %d", r.status)
	}
	if r := do(t, e.h, http.MethodGet, path, alice, nil); r.status != http.StatusForbidden {
		t.Fatalf("non-admin request: %d", r.status)
	}
	if r := do(t, e.h, http.MethodGet, path, admin, nil); r.status != http.StatusOK || r.body["total"] != float64(0) {
		t.Fatalf("expected an empty history: %d %v", r.status, r.body)
	}

	writeFiles(t, e.root, "movies/Alien.1979.mkv")
	lib := e.createScannedLibrary(t, admin, "Movies", "movies", "movies", nil)
	item := e.get(t, admin, "/api/v1/libraries/"+lib+"/items")["items"].([]any)[0].(map[string]any)
	version := e.get(t, admin, "/api/v1/items/"+item["id"].(string))["versions"].([]any)[0].(map[string]any)
	play := func(userAgent string, caps map[string]any) {
		t.Helper()
		body, _ := json.Marshal(map[string]any{"versionId": version["id"], "caps": caps})
		req := httptest.NewRequest(http.MethodPost, "/api/v1/playback/sessions", bytes.NewReader(body))
		req.Header.Set("Authorization", "Bearer "+alice)
		req.Header.Set("User-Agent", userAgent)
		rec := httptest.NewRecorder()
		e.h.ServeHTTP(rec, req)
		var session map[string]any
		if err := json.Unmarshal(rec.Body.Bytes(), &session); rec.Code != http.StatusCreated || err != nil {
			t.Fatalf("start playback: %d %s", rec.Code, rec.Body)
		}
		if r := do(t, e.h, http.MethodDelete, "/api/v1/playback/sessions/"+session["id"].(string), alice, nil); r.status != http.StatusNoContent {
			t.Fatalf("stop playback: %d %v", r.status, r.body)
		}
	}
	web := "Mozilla/5.0 (Macintosh) Firefox/140.0"
	transcode := map[string]any{"videoCodecs": []string{"h264"}, "audioCodecs": []string{"aac"}, "maxHeight": 1080}
	play(web, transcode)
	// A seek restarts the session: it is counted in the same entry, which keeps the latest details.
	play(web, map[string]any{"videoCodecs": []string{"hevc"}, "audioCodecs": []string{"aac"}, "hdr": true, "maxHeight": 2160})
	play("Plys-TV/0.8.0", transcode)

	r := do(t, e.h, http.MethodGet, path, admin, nil)
	if r.status != http.StatusOK || r.header.Get("Cache-Control") != "no-store" || r.body["total"] != float64(2) {
		t.Fatalf("list history: %d %v", r.status, r.body)
	}
	items := r.body["items"].([]any)
	tv, browser := items[0].(map[string]any), items[1].(map[string]any)
	if tv["platform"] != "androidtv" || browser["platform"] != "web" {
		t.Fatalf("incorrect platforms or order: %v / %v", tv["platform"], browser["platform"])
	}
	media := browser["media"].(map[string]any)
	if media["itemId"] != item["id"] || media["title"] != item["title"] || media["kind"] != "movie" {
		t.Errorf("incorrect media: %v", media)
	}
	if user := browser["user"].(map[string]any); user["displayName"] != "alice" {
		t.Errorf("incorrect user: %v", user)
	}
	if browser["startedAt"] == nil || browser["durationSeconds"] == nil {
		t.Errorf("missing times: %v", browser)
	}
	plan := browser["plan"].(map[string]any)
	if plan["copyVideo"] != true || browser["source"].(map[string]any)["video"].(map[string]any)["codec"] != "hevc" {
		t.Errorf("the merged entry must keep the latest session: %v", browser)
	}
	if plan := tv["plan"].(map[string]any); plan["copyVideo"] != false || plan["copyAudio"] != false || tv["outputAudioCodec"] != "aac" {
		t.Errorf("incorrect transcode details: %v", tv)
	}
	if _, leaked := browser["path"]; leaked {
		t.Errorf("source path leaked: %v", browser)
	}

	if r := do(t, e.h, http.MethodGet, path+"?limit=1&offset=1", admin, nil); len(r.body["items"].([]any)) != 1 || r.body["items"].([]any)[0].(map[string]any)["platform"] != "web" {
		t.Errorf("pagination: %v", r.body)
	}
	if r := do(t, e.h, http.MethodGet, path+"?limit=0", admin, nil); r.status != http.StatusBadRequest {
		t.Errorf("invalid limit: %d", r.status)
	}
}
