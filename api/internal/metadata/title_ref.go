package metadata

import (
	"context"
	"errors"
	"regexp"
	"slices"
	"strconv"
	"strings"
)

var (
	imdbRefRe   = regexp.MustCompile(`(?i)^(?:(?:https?://)?(?:[a-z0-9-]+\.)*imdb\.com/(?:[^?#]*/)?title/)?(tt\d{7,10})(?:[/?#].*)?$`)
	tmdbRefRe   = regexp.MustCompile(`(?i)^(?:https?://)?(?:www\.)?themoviedb\.org/(movie|tv)/(\d+)(?:[^\d].*)?$`)
	plainTMDBRe = regexp.MustCompile(`^[1-9]\d*$`)
)

// candidates lists the titles of a kind ("movie" or "series") for what an administrator typed: a title, or
// an IMDb or TMDB link or ID. The year only applies to titles.
func (c *TMDB) candidates(ctx context.Context, kind, query string, year int, lang string) ([]SearchResult, error) {
	query = strings.TrimSpace(query)
	if m := imdbRefRe.FindStringSubmatch(query); m != nil {
		id, err := c.idFromIMDb(ctx, kind, strings.ToLower(m[1]))
		if err != nil || id == 0 {
			return nil, err
		}
		return c.byID(ctx, kind, id, lang)
	}
	if m := tmdbRefRe.FindStringSubmatch(query); m != nil {
		// Movies and series are numbered separately: the same ID names an unrelated title in the other kind.
		if (strings.ToLower(m[1]) == "tv") != (kind == "series") {
			return nil, nil
		}
		return c.byID(ctx, kind, parseTMDBID(m[2]), lang)
	}

	find := c.SearchMovie
	if kind == "series" {
		find = c.SearchTV
	}
	results, err := find(ctx, query, year, lang)
	if err != nil || !plainTMDBRe.MatchString(query) {
		return results, err
	}
	// A number may be a title ("1917") as well as a TMDB ID, so the title with that ID comes last.
	byID, err := c.byID(ctx, kind, parseTMDBID(query), lang)
	if err != nil {
		return nil, err
	}
	for _, r := range byID {
		if !slices.ContainsFunc(results, func(o SearchResult) bool { return o.ID == r.ID }) {
			results = append(results, r)
		}
	}
	return results, nil
}

// idFromIMDb returns 0 when TMDB has no title of this kind for the IMDb ID. An episode gives its series.
func (c *TMDB) idFromIMDb(ctx context.Context, kind, imdbID string) (int, error) {
	found, err := c.FindIMDb(ctx, imdbID)
	if errors.Is(err, ErrNotFound) {
		return 0, nil
	}
	if err != nil {
		return 0, err
	}
	switch {
	case kind != "series" && len(found.MovieResults) > 0:
		return found.MovieResults[0].ID, nil
	case kind == "series" && len(found.TVResults) > 0:
		return found.TVResults[0].ID, nil
	case kind == "series" && len(found.TVEpisodeResults) > 0:
		return found.TVEpisodeResults[0].ShowID, nil
	}
	return 0, nil
}

// byID returns the title with this TMDB ID, or nothing when there is none.
func (c *TMDB) byID(ctx context.Context, kind string, id int, lang string) ([]SearchResult, error) {
	if id <= 0 {
		return nil, nil
	}
	var r SearchResult
	var err error
	if kind == "series" {
		var t TV
		t, err = c.TV(ctx, id, lang)
		r = SearchResult{ID: t.ID, Name: t.Name, OriginalName: t.OriginalName, FirstAirDate: t.FirstAirDate, Overview: t.Overview, PosterPath: t.PosterPath}
	} else {
		var m Movie
		m, err = c.Movie(ctx, id, lang)
		r = SearchResult{ID: m.ID, Title: m.Title, OriginalTitle: m.OriginalTitle, ReleaseDate: m.ReleaseDate, Overview: m.Overview, PosterPath: m.PosterPath}
	}
	if errors.Is(err, ErrNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return []SearchResult{r}, nil
}

// parseTMDBID returns 0 for numbers that do not fit the database column.
func parseTMDBID(s string) int {
	id, err := strconv.ParseInt(s, 10, 32)
	if err != nil {
		return 0
	}
	return int(id)
}
