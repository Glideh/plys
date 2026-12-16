package api

import (
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestVersionDownload(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	writeFiles(t, e.root, "private/Alien.1979.mkv")
	if err := os.WriteFile(filepath.Join(e.root, "private/Alien.1979.mkv"), []byte("0123456789"), 0o644); err != nil {
		t.Fatal(err)
	}

	carolID := do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "carol", "password": "password123"}).body["id"].(string)
	carol := do(t, e.h, http.MethodPost, "/api/v1/auth/login", "", map[string]any{"username": "carol", "password": "password123"}).body["accessToken"].(string)
	lib := e.createScannedLibrary(t, admin, "Privé", "movies", "private", map[string]any{"restricted": true})
	itemID := e.get(t, admin, "/api/v1/libraries/"+lib+"/items")["items"].([]any)[0].(map[string]any)["id"].(string)
	version := e.get(t, admin, "/api/v1/items/"+itemID)["versions"].([]any)[0].(map[string]any)["id"].(string)

	create := func(token string) response {
		return do(t, e.h, http.MethodPost, "/api/v1/downloads", token, map[string]any{"versionId": version})
	}
	fetch := func(url, rangeHeader string) *httptest.ResponseRecorder {
		req := httptest.NewRequest(http.MethodGet, url, nil)
		if rangeHeader != "" {
			req.Header.Set("Range", rangeHeader)
		}
		rec := httptest.NewRecorder()
		e.h.ServeHTTP(rec, req)
		return rec
	}

	if r := create(""); r.status != http.StatusUnauthorized {
		t.Errorf("anonymous request: expected 401, got %d", r.status)
	}
	if r := create(carol); r.status != http.StatusNotFound {
		t.Errorf("restricted version: expected 404, got %d", r.status)
	}
	r := create(admin)
	if r.status != http.StatusCreated {
		t.Fatalf("create download: %d %v", r.status, r.body)
	}
	url := r.body["url"].(string)
	if !strings.HasPrefix(url, "/api/v1/downloads/") {
		t.Fatalf("unexpected url %q", url)
	}

	rec := fetch(url, "")
	if rec.Code != http.StatusOK || rec.Body.String() != "0123456789" {
		t.Fatalf("download: %d %q", rec.Code, rec.Body.String())
	}
	if got := rec.Header().Get("Content-Disposition"); got != `attachment; filename=Alien.1979.mkv` {
		t.Errorf("Content-Disposition: %q", got)
	}
	rec = fetch(url, "bytes=4-")
	if body, _ := io.ReadAll(rec.Body); rec.Code != http.StatusPartialContent || string(body) != "456789" {
		t.Errorf("resumed download: %d %q", rec.Code, body)
	}

	if rec := fetch("/api/v1/downloads/"+admin, ""); rec.Code != http.StatusNotFound {
		t.Errorf("an access token must not work as a download link, got %d", rec.Code)
	}
	if rec := fetch(url+"x", ""); rec.Code != http.StatusNotFound {
		t.Errorf("tampered link: expected 404, got %d", rec.Code)
	}

	// A link stops working once its user loses access to the library.
	setAccess := func(users []string) {
		t.Helper()
		if r := do(t, e.h, http.MethodPatch, "/api/v1/libraries/"+lib, admin, map[string]any{"userIds": users}); r.status != http.StatusOK {
			t.Fatalf("library access: %d %v", r.status, r.body)
		}
	}
	setAccess([]string{carolID})
	r = create(carol)
	if r.status != http.StatusCreated {
		t.Fatalf("create download for an allowed user: %d %v", r.status, r.body)
	}
	carolURL := r.body["url"].(string)
	if rec := fetch(carolURL, ""); rec.Code != http.StatusOK {
		t.Fatalf("allowed user download: %d", rec.Code)
	}
	setAccess([]string{})
	if rec := fetch(carolURL, ""); rec.Code != http.StatusNotFound {
		t.Errorf("revoked access: expected 404, got %d", rec.Code)
	}
}
