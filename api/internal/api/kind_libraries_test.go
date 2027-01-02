package api

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"slices"
	"testing"
	"time"

	"github.com/google/uuid"
	"toto/api/internal/store"
)

func libraryNames(t *testing.T, body map[string]any) []string {
	t.Helper()
	names := []string{}
	for _, raw := range body["items"].([]any) {
		names = append(names, raw.(map[string]any)["name"].(string))
	}
	return names
}

func TestKindLibrariesAcrossServers(t *testing.T) {
	env, peer, admin := pairedEnv(t)
	writeFiles(t, env.root, "films/Alpha.1979.mkv", "shows/Show/Show.S01E01.mkv")
	local := env.createScannedLibrary(t, admin, "Films", "movies", "films", nil)
	env.createScannedLibrary(t, admin, "Shows", "series", "shows", nil)

	remoteLibrary := uuid.New()
	supported := true
	var itemsAsked, filtersAsked []string
	remote := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/api/v1/federation/catalog/kinds/movies/libraries":
			if !supported {
				http.NotFound(w, r)
				return
			}
			_ = json.NewEncoder(w).Encode(map[string]any{"items": []map[string]any{{"id": remoteLibrary, "name": "Remote films"}}})
		case r.URL.Path == "/api/v1/federation/catalog/kinds/movies/items":
			itemsAsked = append(itemsAsked, r.URL.Query().Get("library"))
			_ = json.NewEncoder(w).Encode(map[string]any{"items": []map[string]any{{"id": uuid.New(), "kind": "movie", "title": "Remote title", "sortTitle": "remote title"}}, "total": 1})
		case r.URL.Path == "/api/v1/federation/catalog/kinds/movies/filters":
			filtersAsked = append(filtersAsked, r.URL.Query().Get("library"))
			_ = json.NewEncoder(w).Encode(map[string]any{"options": map[string]any{"genres": []map[string]any{{"id": "878", "label": "SF"}}}})
		default:
			peer.handler.ServeHTTP(w, r)
		}
	}))
	t.Cleanup(remote.Close)
	env.srv.HTTPClient = remote.Client()
	ctx := context.Background()
	if _, err := env.srv.q.UpdatePeerURL(ctx, store.UpdatePeerURLParams{ID: peer.id, Url: remote.URL}); err != nil {
		t.Fatal(err)
	}

	result := do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/libraries", admin, nil)
	if result.status != http.StatusOK || result.body["unavailableServers"] != float64(0) || !slices.Equal(libraryNames(t, result.body), []string{"Films", "Remote films"}) {
		t.Fatalf("libraries: %d %v", result.status, result.body)
	}
	first, second := result.body["items"].([]any)[0].(map[string]any), result.body["items"].([]any)[1].(map[string]any)
	if first["local"] != true || first["id"] != local || first["serverName"] != "Local" {
		t.Fatalf("local library: %v", first)
	}
	if second["local"] != false || second["serverId"] != peer.id.String() {
		t.Fatalf("remote library: %v", second)
	}

	// A library of a peer: only that peer is asked, for that library.
	scope := "library=" + remoteLibrary.String() + "&server=" + peer.id.String()
	result = do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/items?"+scope, admin, nil)
	if result.status != http.StatusOK || result.body["total"] != float64(1) || !slices.Equal(itemsAsked, []string{remoteLibrary.String()}) {
		t.Fatalf("remote library items: %d %v, asked %v", result.status, result.body, itemsAsked)
	}
	result = do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/filters?category=genres&"+scope, admin, nil)
	if result.status != http.StatusOK || !slices.Equal(filtersAsked, []string{remoteLibrary.String()}) || len(result.body["options"].(map[string]any)["genres"].([]any)) != 1 {
		t.Fatalf("remote library filters: %d %v, asked %v", result.status, result.body, filtersAsked)
	}
	// A library of this server, named or not: no peer is asked.
	for _, query := range []string{"library=" + local, "library=" + local + "&server=" + env.srv.Identity.ID.String()} {
		result = do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/items?"+query, admin, nil)
		if result.status != http.StatusOK || result.body["total"] != float64(1) || len(itemsAsked) != 1 {
			t.Fatalf("local library (%s): %d %v, asked %v", query, result.status, result.body, itemsAsked)
		}
	}
	for query, want := range map[string]int{
		"server=" + peer.id.String():                       http.StatusBadRequest,
		"library=" + local + "&server=nope":                http.StatusBadRequest,
		"library=" + local + "&server=" + uuid.NewString(): http.StatusNotFound,
	} {
		if r := do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/items?"+query, admin, nil); r.status != want {
			t.Errorf("%s: expected %d, got %d", query, want, r.status)
		}
	}

	// A peer that does not list its libraries yet offers none, and is not reported as unavailable.
	supported = false
	result = do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/libraries", admin, nil)
	if result.status != http.StatusOK || result.body["unavailableServers"] != float64(0) || !slices.Equal(libraryNames(t, result.body), []string{"Films"}) {
		t.Fatalf("older peer: %d %v", result.status, result.body)
	}

	// The selected server is named when it cannot answer, paused included.
	if _, err := env.srv.Pool.Exec(ctx, `UPDATE peers SET paused = true WHERE id = $1`, peer.id); err != nil {
		t.Fatal(err)
	}
	result = do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/items?"+scope, admin, nil)
	if result.status != http.StatusOK || result.body["total"] != float64(0) || result.body["unavailableServers"] != float64(1) {
		t.Fatalf("paused server: %d %v", result.status, result.body)
	}
}

func TestPeerKindLibrariesFollowAccessRules(t *testing.T) {
	env, peer, admin := pairedEnv(t)
	writeFiles(t, env.root, "open/Alpha.1979.mkv", "closed/Beta.1980.mkv")
	open := env.createScannedLibrary(t, admin, "Open", "movies", "open", map[string]any{"restricted": false})
	closed := env.createScannedLibrary(t, admin, "Closed", "movies", "closed", map[string]any{"restricted": true})
	userID := uuid.New()
	peer.users = []peerUserDTO{{ID: userID, Username: "remote-viewer"}}
	if r := do(t, env.h, http.MethodPost, "/api/v1/admin/federation/peers/"+peer.id.String()+"/sync", admin, nil); r.status != http.StatusOK {
		t.Fatal(r.body)
	}
	token := forgeFederatedToken(peer.priv, federatedClaims{Issuer: peer.id, Subject: userID, Audience: env.srv.Identity.ID, IssuedAt: time.Now().Unix(), ExpiresAt: time.Now().Add(time.Minute).Unix()})

	const base = "/api/v1/federation/catalog/kinds/movies/"
	if r := do(t, env.h, http.MethodGet, base+"libraries", "", nil); r.status != http.StatusUnauthorized {
		t.Fatalf("without token: %d", r.status)
	}
	r := do(t, env.h, http.MethodGet, base+"libraries", token, nil)
	if r.status != http.StatusOK || !slices.Equal(libraryNames(t, r.body), []string{"Open"}) {
		t.Fatalf("shared libraries: %d %v", r.status, r.body)
	}
	for id, want := range map[string]float64{"": 1, open: 1, closed: 0} {
		if r := do(t, env.h, http.MethodGet, base+"items?library="+id, token, nil); r.status != http.StatusOK || r.body["total"] != want {
			t.Errorf("items of %q: %d %v, want %v", id, r.status, r.body, want)
		}
		if r := do(t, env.h, http.MethodGet, base+"filters?library="+id, token, nil); r.status != http.StatusOK {
			t.Errorf("filters of %q: %d %v", id, r.status, r.body)
		}
	}
}
