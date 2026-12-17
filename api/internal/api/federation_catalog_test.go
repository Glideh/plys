package api

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"net/url"
	"slices"
	"testing"
	"time"

	"github.com/google/uuid"
	"toto/api/internal/store"
)

func sourced(kind string, tmdb *int32, title string, serverID uuid.UUID) sourcedCard {
	return sourcedCard{
		federatedCard: federatedCard{
			itemCardDTO: itemCardDTO{ID: uuid.New(), Kind: kind, Title: title},
			TMDBID:      tmdb,
			SortTitle:   title,
			AddedAt:     time.Now(),
		},
		source: cardSourceDTO{ServerID: serverID, ServerName: "srv", ItemID: uuid.New()},
	}
}

func TestFederatedCatalogForwardsFiltersAndSkipsIncompatiblePeers(t *testing.T) {
	env, peer, admin := pairedEnv(t)
	received := make(chan string, 2)
	remote := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/api/v1/federation/catalog/kinds/movies/items" {
			received <- r.URL.Query().Get("filters")
			_ = json.NewEncoder(w).Encode(map[string]any{"items": []map[string]any{{"id": uuid.New(), "kind": "movie", "title": "Remote title", "sortTitle": "remote title", "tmdbId": 603, "addedAt": time.Now()}}, "total": 1})
			return
		}
		peer.handler.ServeHTTP(w, r)
	}))
	t.Cleanup(remote.Close)
	env.srv.HTTPClient = remote.Client()
	if _, err := env.srv.q.UpdatePeerURL(context.Background(), store.UpdatePeerURLParams{ID: peer.id, Url: remote.URL}); err != nil {
		t.Fatal(err)
	}
	filters := `{"genres":[878],"ratingMin":7}`
	result := do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/items?filters="+url.QueryEscape(filters), admin, nil)
	if result.status != http.StatusOK || result.body["total"] != float64(1) {
		t.Fatalf("federated filters: %d %v", result.status, result.body)
	}
	select {
	case got := <-received:
		if got != filters {
			t.Fatalf("filters changed: %s", got)
		}
	default:
		t.Fatal("peer was not queried")
	}
	peer.version = "1.0.0"
	result = do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/items", admin, nil)
	if result.status != http.StatusOK || result.body["total"] != float64(0) || result.body["unavailableServers"] != float64(1) {
		t.Fatalf("incompatible peer included: %d %v", result.status, result.body)
	}
	select {
	case <-received:
		t.Fatal("incompatible peer catalog was queried")
	default:
	}
}

func TestTmdbSagaPrefersOpenedMetadataLanguage(t *testing.T) {
	env, peer, admin := pairedEnv(t)
	writeFiles(t, env.root, "en/Alpha.1979.mkv", "en/Beta.1980.mkv", "en/Gamma.1981.mkv", "fr/Zoulou.1985.mkv")
	env.createScannedLibrary(t, admin, "English films", "movies", "en", map[string]any{"metadataLanguage": "en-US"})
	frLibrary := env.createScannedLibrary(t, admin, "French films", "movies", "fr", map[string]any{"metadataLanguage": "fr-FR"})
	ctx := context.Background()
	if _, err := env.srv.Pool.Exec(ctx, `UPDATE items i SET tmdb_collection_id = 8091, metadata_language = l.metadata_language,
		original_language = 'en', tmdb_id = CASE i.title WHEN 'Beta' THEN 102 WHEN 'Gamma' THEN 103 ELSE 101 END
		FROM libraries l WHERE l.id = i.library_id`); err != nil {
		t.Fatal(err)
	}
	var frID uuid.UUID
	if err := env.srv.Pool.QueryRow(ctx, `SELECT id FROM items WHERE library_id = $1`, frLibrary).Scan(&frID); err != nil {
		t.Fatal(err)
	}
	var enID uuid.UUID
	if err := env.srv.Pool.QueryRow(ctx, `SELECT id FROM items WHERE title = 'Alpha'`).Scan(&enID); err != nil {
		t.Fatal(err)
	}
	if r := do(t, env.h, http.MethodPost, "/api/v1/items/"+enID.String()+"/watched", admin, nil); r.status != http.StatusNoContent {
		t.Fatalf("mark English copy watched: %d %v", r.status, r.body)
	}
	detail := do(t, env.h, http.MethodGet, "/api/v1/items/"+frID.String(), admin, nil)
	if detail.status != http.StatusOK || detail.body["metadataLanguage"] != "fr-FR" || detail.body["originalLanguage"] != "en" {
		t.Fatalf("French item detail: %d %v", detail.status, detail.body)
	}

	remoteID := uuid.New()
	remote := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/api/v1/federation/catalog/kinds/movies/items" {
			_ = json.NewEncoder(w).Encode(map[string]any{"items": []map[string]any{
				{"id": remoteID, "kind": "movie", "title": "Zèbre", "sortTitle": "zèbre", "year": 1981, "tmdbId": 103, "metadataLanguage": "fr-FR"},
			}, "total": 1})
			return
		}
		peer.handler.ServeHTTP(w, r)
	}))
	t.Cleanup(remote.Close)
	env.srv.HTTPClient = remote.Client()
	if _, err := env.srv.q.UpdatePeerURL(ctx, store.UpdatePeerURLParams{ID: peer.id, Url: remote.URL}); err != nil {
		t.Fatal(err)
	}

	path := "/api/v1/kinds/movies/items?sort=release&filters=" + url.QueryEscape(`{"tmdbCollections":[8091]}`)
	for _, test := range []struct {
		language string
		titles   []string
	}{
		{detail.body["metadataLanguage"].(string), []string{"Zoulou", "Beta", "Zèbre"}},
		{"en-US", []string{"Alpha", "Beta", "Gamma"}},
		{"", []string{"Alpha", "Beta", "Gamma"}},
	} {
		target := path
		if test.language != "" {
			target += "&preferMetadataLanguage=" + test.language
		}
		result := do(t, env.h, http.MethodGet, target, admin, nil)
		if result.status != http.StatusOK || result.body["total"] != float64(3) || result.body["unavailableServers"] != float64(0) {
			t.Fatalf("saga (%q): %d %v", test.language, result.status, result.body)
		}
		items := result.body["items"].([]any)
		if len(items) != len(test.titles) {
			t.Fatalf("saga (%q): expected %d cards, got %v", test.language, len(test.titles), items)
		}
		for i, want := range test.titles {
			if card := items[i].(map[string]any); card["title"] != want {
				t.Errorf("saga (%q), card %d: got %v, want %q", test.language, i, card["title"], want)
			}
		}
		if test.language == "fr-FR" {
			if items[0].(map[string]any)["watched"] != true {
				t.Errorf("preferred French card lost the watched status of its English copy: %v", items[0])
			}
			for _, want := range []struct {
				index  int
				itemID uuid.UUID
			}{{0, frID}, {2, remoteID}} {
				card := items[want.index].(map[string]any)
				sources := card["sources"].([]any)
				if card["id"] != want.itemID.String() || len(sources) != 2 || sources[0].(map[string]any)["itemId"] != want.itemID.String() {
					t.Errorf("expected copy %s as primary, with the other source retained: %v", want.itemID, card)
				}
			}
		}
	}
	if r := do(t, env.h, http.MethodGet, path+"&preferMetadataLanguage=fr", admin, nil); r.status != http.StatusBadRequest {
		t.Errorf("invalid metadata language: expected 400, got %d %v", r.status, r.body)
	}
}

func TestGroupCardsMergesVersionsOfSameTitle(t *testing.T) {
	id := int32(603)
	local, peer := uuid.New(), uuid.New()
	cards := []sourcedCard{
		sourced("movie", &id, "Matrix", local),
		sourced("movie", &id, "Matrix", peer),
		sourced("movie", nil, "Matrix", peer),
		sourced("series", &id, "Matrix", peer),
	}
	groups := groupCards(cards, "")
	if len(groups) != 3 {
		t.Fatalf("expected 3 groups (movie merged, untagged movie and series apart), got %d", len(groups))
	}
	if len(groups[0].Sources) != 2 || groups[0].Sources[0].ServerID != local {
		t.Fatalf("merged card: expected 2 sources with the first one primary, got %+v", groups[0].Sources)
	}
	if len(groups[1].Sources) != 1 || len(groups[2].Sources) != 1 {
		t.Fatal("untagged or other-kind cards must not be merged")
	}
}

func TestCompareCardsOrdersByTitleThenID(t *testing.T) {
	s := uuid.New()
	a := sourced("movie", nil, "Alien", s)
	b := sourced("movie", nil, "Brazil", s)
	if compareCards(a, b, "title", false) >= 0 {
		t.Fatal("Alien must sort before Brazil")
	}
	if compareCards(a, b, "title", false) != -compareCards(b, a, "title", false) {
		t.Fatal("comparison must be antisymmetric")
	}
}

func TestPeerKindItemsRejectsUnauthenticatedRequests(t *testing.T) {
	env, peer, _ := pairedEnv(t)
	const path = "/api/v1/federation/catalog/kinds/movies/items"

	req := httptest.NewRequest(http.MethodGet, path, nil)
	rec := httptest.NewRecorder()
	env.h.ServeHTTP(rec, req)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("without token: expected 401, got %d", rec.Code)
	}

	// A correctly signed token for a user that is not a shadow of this peer must be refused.
	token := forgeFederatedToken(peer.priv, federatedClaims{
		Issuer: peer.id, Subject: uuid.New(), Audience: env.srv.Identity.ID,
		IssuedAt: time.Now().Unix(), ExpiresAt: time.Now().Add(time.Minute).Unix(),
	})
	req = httptest.NewRequest(http.MethodGet, path, nil)
	req.Header.Set("Authorization", "Bearer "+token)
	rec = httptest.NewRecorder()
	env.h.ServeHTTP(rec, req)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("unknown subject: expected 401, got %d", rec.Code)
	}
}

func TestFederatedFilterOptionsFallBackToEnglishForOlderPeers(t *testing.T) {
	env, peer, admin := pairedEnv(t)
	received := make(chan string, 4)
	remote := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/api/v1/federation/catalog/kinds/movies/filters" {
			locale := r.URL.Query().Get("locale")
			received <- locale
			if locale != "fr" && locale != "en" {
				// A peer released before pt-BR support rejects the locale.
				w.WriteHeader(http.StatusBadRequest)
				return
			}
			_ = json.NewEncoder(w).Encode(map[string]any{"options": map[string]any{"languages": []map[string]any{{"id": "ja", "label": "Japanese"}}}})
			return
		}
		peer.handler.ServeHTTP(w, r)
	}))
	t.Cleanup(remote.Close)
	env.srv.HTTPClient = remote.Client()
	if _, err := env.srv.q.UpdatePeerURL(context.Background(), store.UpdatePeerURLParams{ID: peer.id, Url: remote.URL}); err != nil {
		t.Fatal(err)
	}
	result := do(t, env.h, http.MethodGet, "/api/v1/kinds/movies/filters?category=languages&locale=pt-BR", admin, nil)
	if result.status != http.StatusOK || result.body["unavailableServers"] != float64(0) {
		t.Fatalf("older peer must answer in English: %d %v", result.status, result.body)
	}
	if languages, _ := result.body["options"].(map[string]any)["languages"].([]any); len(languages) != 1 {
		t.Fatalf("peer suggestions missing: %v", result.body)
	}
	if first, second := <-received, <-received; first != "pt-BR" || second != "en" {
		t.Fatalf("locales sent to the peer: %s then %s", first, second)
	}
}

func TestCompareCardsByWatchedPutsRecentFirstAndUnwatchedLast(t *testing.T) {
	s := uuid.New()
	older, recent := time.Now().Add(-time.Hour), time.Now()
	a := sourced("movie", nil, "Alien", s)
	b := sourced("movie", nil, "Brazil", s)
	c := sourced("movie", nil, "Casablanca", s)
	b.WatchedOn, c.WatchedOn = &older, &recent
	cards := []sourcedCard{a, b, c}
	slices.SortStableFunc(cards, func(x, y sourcedCard) int { return compareCards(x, y, "watched", false) })
	if cards[0].Title != "Casablanca" || cards[1].Title != "Brazil" || cards[2].Title != "Alien" {
		t.Fatalf("expected Casablanca, Brazil, Alien, got %s, %s, %s", cards[0].Title, cards[1].Title, cards[2].Title)
	}
}

func TestCompareCardsByIMDbRatingPutsUnratedLast(t *testing.T) {
	s := uuid.New()
	low, high := float32(6.1), float32(8.4)
	a := sourced("movie", nil, "Alien", s)
	b := sourced("movie", nil, "Brazil", s)
	c := sourced("movie", nil, "Casablanca", s)
	b.IMDbRating, c.IMDbRating = &low, &high
	cards := []sourcedCard{a, b, c}
	slices.SortStableFunc(cards, func(x, y sourcedCard) int { return compareCards(x, y, "imdbRating", false) })
	if cards[0].Title != "Casablanca" || cards[1].Title != "Brazil" || cards[2].Title != "Alien" {
		t.Fatalf("expected Casablanca, Brazil, Alien, got %s, %s, %s", cards[0].Title, cards[1].Title, cards[2].Title)
	}
}

func TestCompareCardsByReleasePutsOldestFirstAndUndatedLast(t *testing.T) {
	s := uuid.New()
	alien3 := time.Date(1992, time.May, 22, 0, 0, 0, 0, time.UTC)
	year := int32(1986)
	a := sourced("movie", nil, "Alien 3", s)
	b := sourced("movie", nil, "Aliens", s)
	c := sourced("movie", nil, "Alien: Romulus", s)
	a.ReleaseDate, b.Year = &alien3, &year
	cards := []sourcedCard{c, a, b}
	slices.SortStableFunc(cards, func(x, y sourcedCard) int { return compareCards(x, y, "release", false) })
	if cards[0].Title != "Aliens" || cards[1].Title != "Alien 3" || cards[2].Title != "Alien: Romulus" {
		t.Fatalf("expected Aliens, Alien 3, Alien: Romulus, got %s, %s, %s", cards[0].Title, cards[1].Title, cards[2].Title)
	}
}

func TestCompareCardsReverseKeepsMissingValuesLast(t *testing.T) {
	s := uuid.New()
	short, long, unknown := sourced("movie", nil, "Short", s), sourced("movie", nil, "Long", s), sourced("movie", nil, "Unknown", s)
	five, ninety := 300.0, 5400.0
	short.DurationSeconds, long.DurationSeconds = &five, &ninety
	order := func(reverse bool) []string {
		cards := []sourcedCard{unknown, long, short}
		slices.SortStableFunc(cards, func(a, b sourcedCard) int { return compareCards(a, b, "duration", reverse) })
		out := []string{}
		for _, c := range cards {
			out = append(out, c.Title)
		}
		return out
	}
	if got := order(false); !slices.Equal(got, []string{"Short", "Long", "Unknown"}) {
		t.Errorf("duration: %v", got)
	}
	if got := order(true); !slices.Equal(got, []string{"Long", "Short", "Unknown"}) {
		t.Errorf("reversed duration: %v", got)
	}
}
