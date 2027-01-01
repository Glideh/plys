package metadata

import (
	"context"
	"net/http"
	"net/http/httptest"
	"slices"
	"testing"
)

func TestCandidatesAcceptLinksAndIDs(t *testing.T) {
	// Any other path answers 404, as TMDB does for an unknown ID.
	responses := map[string]string{
		"/find/tt0070085": `{"movie_results":[{"id":20567}]}`,
		"/find/tt2560140": `{"tv_results":[{"id":1429}]}`,
		"/find/tt2825724": `{"tv_episode_results":[{"show_id":1429}]}`,
		"/find/tt9999999": `{}`,
		"/movie/20567":    `{"id":20567,"title":"Sex & fury","release_date":"1973-02-17"}`,
		"/movie/1917":     `{"id":1917,"title":"Unrelated"}`,
		"/tv/1429":        `{"id":1429,"name":"L'Attaque des Titans","first_air_date":"2013-04-07"}`,
	}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, ok := responses[r.URL.Path]
		if r.URL.Path == "/search/movie" || r.URL.Path == "/search/tv" {
			body, ok = `{"results":[]}`, true
			if r.URL.Query().Get("query") == "1917" {
				body = `{"results":[{"id":530915,"title":"1917"}]}`
			}
		}
		if !ok {
			w.WriteHeader(http.StatusNotFound)
			return
		}
		_, _ = w.Write([]byte(body))
	}))
	defer srv.Close()
	c := NewTMDB("key", srv.URL)

	for _, tc := range []struct {
		kind, query string
		want        []int
	}{
		{"movie", "https://www.imdb.com/fr/title/tt0070085/", []int{20567}},
		{"movie", "https://m.imdb.com/title/tt0070085/?ref_=nv_sr_1", []int{20567}},
		{"movie", " TT0070085 ", []int{20567}},
		{"movie", "https://www.themoviedb.org/movie/20567-furyo-anego-den?language=fr-FR", []int{20567}},
		{"movie", "themoviedb.org/movie/20567", []int{20567}},
		{"movie", "20567", []int{20567}},
		{"movie", "1917", []int{530915, 1917}},
		{"series", "https://www.imdb.com/title/tt2560140/", []int{1429}},
		{"series", "tt2825724", []int{1429}},
		{"series", "https://www.themoviedb.org/tv/1429-shingeki-no-kyojin/season/1", []int{1429}},
		{"series", "1429", []int{1429}},
		// The link names a title of the other kind.
		{"series", "https://www.themoviedb.org/movie/20567", nil},
		{"movie", "https://www.themoviedb.org/tv/1429", nil},
		{"series", "tt0070085", nil},
		{"movie", "tt2560140", nil},
		// Unknown or out of range.
		{"movie", "tt9999999", nil},
		{"movie", "tt8888888", nil},
		{"movie", "https://www.themoviedb.org/movie/404404", nil},
		{"movie", "99999999999", nil},
	} {
		results, err := c.candidates(context.Background(), tc.kind, tc.query, 2001, "fr-FR")
		if err != nil {
			t.Errorf("%s %q: %v", tc.kind, tc.query, err)
			continue
		}
		var ids []int
		for _, r := range results {
			ids = append(ids, r.ID)
		}
		if !slices.Equal(ids, tc.want) {
			t.Errorf("%s %q = %v, want %v", tc.kind, tc.query, ids, tc.want)
		}
	}

	results, err := c.candidates(context.Background(), "series", "tt2560140", 0, "fr-FR")
	if err != nil || len(results) != 1 {
		t.Fatalf("series by IMDb ID: %+v (%v)", results, err)
	}
	if title, _ := results[0].Titles(); title != "L'Attaque des Titans" || results[0].Year() != 2013 {
		t.Errorf("series details = %q %d", title, results[0].Year())
	}
}
