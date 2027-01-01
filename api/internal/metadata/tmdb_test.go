package metadata

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"slices"
	"testing"
)

func TestSearchRetriesWithoutAccents(t *testing.T) {
	const invasion = "L'Invasion des profanateurs de sepultures"
	for _, tc := range []struct {
		name, query string
		found       string // the only query the fake TMDB knows
		want        []string
	}{
		{"accented title missed by TMDB", "L'Invasion des profanateurs de sépultures", invasion, []string{"L'Invasion des profanateurs de sépultures", invasion}},
		{"accented title found", "Amélie", "Amélie", []string{"Amélie"}},
		{"no accent to remove", "Nothing", "", []string{"Nothing"}},
		{"voiced kana are not accents", "ガンダム", "", []string{"ガンダム"}},
	} {
		t.Run(tc.name, func(t *testing.T) {
			var queries, years []string
			yearParam := map[string]string{"/search/movie": "year", "/search/tv": "first_air_date_year"}
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				q := r.URL.Query().Get("query")
				queries = append(queries, q)
				years = append(years, r.URL.Query().Get(yearParam[r.URL.Path]))
				results := []map[string]any{}
				if q == tc.found {
					results = append(results, map[string]any{"id": 11549})
				}
				_ = json.NewEncoder(w).Encode(map[string]any{"results": results})
			}))
			defer srv.Close()
			c := NewTMDB("key", srv.URL)
			for kind, search := range map[string]func(context.Context, string, int, string) ([]SearchResult, error){
				"movie": c.SearchMovie, "tv": c.SearchTV,
			} {
				queries, years = nil, nil
				results, err := search(context.Background(), tc.query, 1956, "fr-FR")
				if err != nil {
					t.Fatal(err)
				}
				if !slices.Equal(queries, tc.want) {
					t.Errorf("%s queries = %q, want %q", kind, queries, tc.want)
				}
				if slices.ContainsFunc(years, func(y string) bool { return y != "1956" }) {
					t.Errorf("%s years = %q, want 1956 on each request", kind, years)
				}
				if (len(results) == 1) != (tc.found != "") {
					t.Errorf("%s results = %+v", kind, results)
				}
			}
		})
	}
}
