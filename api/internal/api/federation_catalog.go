package api

import (
	"cmp"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"net/url"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"toto/api/internal/httpx"
	"toto/api/internal/store"
)

const (
	// allRows asks a listing for every row, so that merged listings are paged after grouping.
	allRows            = 1<<31 - 1
	peerCatalogTimeout = 15 * time.Second
	// maxPeerPageSize is the largest page a peer may ask for, so that it reads a whole catalog in one call.
	maxPeerPageSize = 20000
	// legacyPeerPageSize is the largest page that peers released before maxPeerPageSize serve.
	legacyPeerPageSize = 200
	// peerPageConcurrency bounds the pages read at once from a peer that serves small pages only.
	peerPageConcurrency = 4
)

// federatedCard is a catalogue entry with the keys a peer exports so that the origin can merge and group it.
type federatedCard struct {
	itemCardDTO
	TMDBID           *int32    `json:"tmdbId"`
	SortTitle        string    `json:"sortTitle"`
	AddedAt          time.Time `json:"addedAt"`
	MetadataLanguage *string   `json:"metadataLanguage,omitempty"`
	// WatchedOn is the last time the user played anything of the title; peers released before it leave it out.
	WatchedOn *time.Time `json:"watchedOn,omitempty"`
	// IMDbRating orders the "imdbRating" sort; peers released before it leave it out.
	IMDbRating *float32 `json:"imdbRating,omitempty"`
	// ReleaseDate orders the "release" sort; peers released before it leave it out.
	ReleaseDate *time.Time `json:"releaseDate,omitempty"`
	// DurationSeconds orders the "duration" sort; absent when unknown and from peers released before it.
	DurationSeconds *float64 `json:"durationSeconds,omitempty"`
}

// sourcedCard is a catalogue entry together with the server that holds it.
type sourcedCard struct {
	federatedCard
	source cardSourceDTO
}

type cardSourceDTO struct {
	ServerID   uuid.UUID `json:"serverId"`
	ServerName string    `json:"serverName"`
	ServerURL  string    `json:"serverUrl,omitempty"`
	ItemID     uuid.UUID `json:"itemId"`
}

// catalogCardDTO is one title of a kind listing; the versions of a same TMDB title share a card.
type catalogCardDTO struct {
	itemCardDTO
	// Sources lists the servers holding a version of the title; the first one is the primary.
	Sources []cardSourceDTO `json:"sources"`
}

// kindCards reads the top-level entries of one kind that a user can see on this server.
func (s *Server) kindCards(ctx context.Context, userID uuid.UUID, isAdmin bool, kind string, libraryID *uuid.UUID, query, sort string, offset, limit int, filters json.RawMessage) ([]federatedCard, int32, error) {
	rows, err := s.q.ListKindItems(ctx, store.ListKindItemsParams{
		UserID: userID, IsAdmin: isAdmin, Kind: kind, LibraryID: libraryID,
		Query: query, Sort: sort, Off: int32(offset), Lim: int32(limit),
		Filters: filters,
	})
	if err != nil {
		return nil, 0, err
	}
	total := int32(0)
	cards := make([]federatedCard, 0, len(rows))
	for _, row := range rows {
		total = row.Total
		poster := imageURL(row.PosterPath, "w342")
		if poster == nil {
			poster = imageURL(row.ThumbPath, "w342")
		}
		cards = append(cards, federatedCard{
			itemCardDTO: itemCardDTO{
				ID: row.ID, Kind: row.Kind, Title: row.Title, Year: row.Year, PosterURL: poster,
				Rating: row.Rating, EpisodeCount: row.EpisodeCount, MatchStatus: row.MatchStatus,
				Watched: row.Watched || (row.Kind == "series" && row.UnwatchedCount == 0), UnwatchedCount: row.UnwatchedCount,
			},
			TMDBID: row.TmdbID, SortTitle: row.SortTitle, AddedAt: row.CreatedAt, WatchedOn: row.WatchedOn,
			IMDbRating: row.ImdbRating, ReleaseDate: row.ReleaseDate, MetadataLanguage: row.MetadataLanguage,
			DurationSeconds: entryDuration(row.FileSeconds, row.RuntimeMinutes),
		})
	}
	return cards, total, nil
}

// federatedUser authenticates a request made with a peer's federated token; it answers the error itself.
func (s *Server) federatedUser(w http.ResponseWriter, r *http.Request) (uuid.UUID, bool) {
	token, ok := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
	if !ok {
		httpx.Error(w, http.StatusUnauthorized, "unauthorized", "federated token required")
		return uuid.UUID{}, false
	}
	claims, err := s.authenticateFederatedToken(r, token)
	if err != nil {
		httpx.Error(w, http.StatusUnauthorized, "unauthorized", "invalid federated token")
		return uuid.UUID{}, false
	}
	// Only shadow users of the issuing peer may be read on its behalf.
	user, err := s.q.GetUserByID(r.Context(), claims.Subject)
	if errors.Is(err, pgx.ErrNoRows) || (err == nil && (user.OriginPeerID == nil || *user.OriginPeerID != claims.Issuer)) {
		httpx.Error(w, http.StatusUnauthorized, "unauthorized", "invalid federated token")
		return uuid.UUID{}, false
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return uuid.UUID{}, false
	}
	return claims.Subject, true
}

// peerKindItems lists one kind for a user of a paired peer, under this server's own access rules.
func (s *Server) peerKindItems(w http.ResponseWriter, r *http.Request) {
	kind := chi.URLParam(r, "kind")
	if !slices.Contains(libraryKinds, kind) {
		httpx.Error(w, http.StatusBadRequest, "validation", "kind must be one of: movies, series, other")
		return
	}
	userID, ok := s.federatedUser(w, r)
	if !ok {
		return
	}
	params, ok := parseItemListParams(w, r, maxPeerPageSize)
	if !ok {
		return
	}
	cards, total, err := s.kindCards(r.Context(), userID, false, kind, nil, params.query, params.sort, params.offset, params.limit, params.filters)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	httpx.JSON(w, http.StatusOK, map[string]any{"items": cards, "total": total})
}

// peerKindCards reads every visible card of one kind from each paired peer; the names of the unavailable peers are returned.
func (s *Server) peerKindCards(ctx context.Context, userID uuid.UUID, kind, query, sort string, filters json.RawMessage) ([]sourcedCard, []string, error) {
	results, unavailable, err := fanOutPeers(ctx, s, "catalog", func(ctx context.Context, p store.Peer) ([]sourcedCard, error) {
		key := strings.Join([]string{userID.String(), kind, query, sort, string(filters)}, "\x00")
		return cachedPeerCall(ctx, s, s.peerCatalogs, p, key, func(ctx context.Context) ([]sourcedCard, error) {
			return s.fetchPeerCards(ctx, p, userID, kind, query, sort, filters)
		})
	})
	if err != nil {
		return nil, nil, err
	}
	var out []sourcedCard
	for _, cards := range results {
		out = append(out, cards...)
	}
	return out, unavailable, nil
}

type peerCardPage struct {
	Items []federatedCard `json:"items"`
	Total int32           `json:"total"`
}

// fetchPeerCards reads the whole listing of one peer, with a federated token for the user. It asks for every card
// in one page; a peer released before large pages refuses it, and is then read in parallel pages of legacyPeerPageSize.
func (s *Server) fetchPeerCards(ctx context.Context, p store.Peer, userID uuid.UUID, kind, query, sort string, filters json.RawMessage) ([]sourcedCard, error) {
	token, err := s.federatedTokenFor(p.ID, userID)
	if err != nil {
		return nil, err
	}
	// The origin sorts the merged cards itself, so a sort that older peers refuse is asked by title instead:
	// the peer still reports watchedOn, imdbRating and releaseDate when it knows them.
	if sort == "watched" || sort == "imdbRating" || sort == "release" || sort == "duration" {
		sort = "title"
	}
	fetch := func(ctx context.Context, offset, limit int) (peerCardPage, error) {
		target := p.Url + "/api/v1/federation/catalog/kinds/" + url.PathEscape(kind) + "/items?" + url.Values{
			"sort":    {sort},
			"query":   {query},
			"filters": {string(filters)},
			"offset":  {strconv.Itoa(offset)},
			"limit":   {strconv.Itoa(limit)},
		}.Encode()
		var page peerCardPage
		err := s.getPeerCatalog(ctx, target, token, &page)
		return page, err
	}
	pageSize := maxPeerPageSize
	first, err := fetch(ctx, 0, pageSize)
	if errors.Is(err, errPeerBadRequest) {
		pageSize = legacyPeerPageSize
		first, err = fetch(ctx, 0, pageSize)
	}
	if err != nil {
		return nil, err
	}
	pages := []peerCardPage{first}
	// The step is the size of the first page, in case the peer serves smaller pages than asked.
	if step := len(first.Items); step > 0 && step < int(first.Total) {
		offsets := []int{}
		for offset := step; offset < int(first.Total); offset += step {
			offsets = append(offsets, offset)
		}
		rest := make([]peerCardPage, len(offsets))
		errs := make([]error, len(offsets))
		slots := make(chan struct{}, peerPageConcurrency)
		var wg sync.WaitGroup
		for i, offset := range offsets {
			wg.Go(func() {
				slots <- struct{}{}
				defer func() { <-slots }()
				rest[i], errs[i] = fetch(ctx, offset, step)
			})
		}
		wg.Wait()
		if err := errors.Join(errs...); err != nil {
			return nil, err
		}
		pages = append(pages, rest...)
	}

	var out []sourcedCard
	for _, page := range pages {
		for _, c := range page.Items {
			// Posters of a peer are relative to its own origin; the client needs the absolute address.
			if c.PosterURL != nil && strings.HasPrefix(*c.PosterURL, "/") {
				abs := p.Url + *c.PosterURL
				c.PosterURL = &abs
			}
			out = append(out, sourcedCard{federatedCard: c, source: cardSourceDTO{
				ServerID: p.ID, ServerName: peerDisplayName(p), ServerURL: p.Url, ItemID: c.ID,
			}})
		}
	}
	return out, nil
}

func (s *Server) getPeerCatalog(ctx context.Context, target, token string, out any) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+token)
	resp, err := s.httpClient().Do(req)
	if err != nil {
		return fmt.Errorf("%w: %w: %v", errPeerUnreachable, errPeerDown, err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return peerStatusError(resp.StatusCode)
	}
	return decodePeerJSON(resp.Body, maxPeerCatalogResponse, out)
}

// compareCards orders cards like the local listing query: the sort key, then the sort title and the ID.
// reverse flips the order of the sort key only: missing values stay last and ties stay in title order.
func compareCards(a, b sourcedCard, sort string, reverse bool) int {
	if sort == "title" && reverse {
		if c := cmp.Compare(b.SortTitle, a.SortTitle); c != 0 {
			return c
		}
		return strings.Compare(b.ID.String(), a.ID.String())
	}
	c := 0
	switch sort {
	case "year":
		c = compareDescNullsLast(a.Year, b.Year)
	case "added":
		c = b.AddedAt.Compare(a.AddedAt)
	case "rating":
		c = compareDescNullsLast(a.Rating, b.Rating)
	case "imdbRating":
		c = compareDescNullsLast(a.IMDbRating, b.IMDbRating)
	case "watched":
		c = compareTimesDescNullsLast(a.WatchedOn, b.WatchedOn)
	case "release":
		c = compareTimesAscNullsLast(releaseDay(a.federatedCard), releaseDay(b.federatedCard))
	case "duration":
		c = compareAscNullsLast(a.DurationSeconds, b.DurationSeconds)
	}
	if c != 0 {
		if reverse && !oneMissing(a.federatedCard, b.federatedCard, sort) {
			return -c
		}
		return c
	}
	if c := cmp.Compare(a.SortTitle, b.SortTitle); c != 0 {
		return c
	}
	return strings.Compare(a.ID.String(), b.ID.String())
}

// compareDescNullsLast orders larger values first and missing values last.
func compareDescNullsLast[T cmp.Ordered](a, b *T) int {
	switch {
	case a == nil && b == nil:
		return 0
	case a == nil:
		return 1
	case b == nil:
		return -1
	}
	return cmp.Compare(*b, *a)
}

// compareAscNullsLast orders smaller values first and missing values last.
func compareAscNullsLast[T cmp.Ordered](a, b *T) int {
	switch {
	case a == nil && b == nil:
		return 0
	case a == nil:
		return 1
	case b == nil:
		return -1
	}
	return cmp.Compare(*a, *b)
}

// compareTimesDescNullsLast orders later times first and missing times last.
func compareTimesDescNullsLast(a, b *time.Time) int {
	switch {
	case a == nil && b == nil:
		return 0
	case a == nil:
		return 1
	case b == nil:
		return -1
	}
	return b.Compare(*a)
}

// compareTimesAscNullsLast orders earlier times first and missing times last.
func compareTimesAscNullsLast(a, b *time.Time) int {
	switch {
	case a == nil && b == nil:
		return 0
	case a == nil:
		return 1
	case b == nil:
		return -1
	}
	return a.Compare(*b)
}

// oneMissing tells whether exactly one of two cards lacks the key of the sort, which stays last in both directions.
func oneMissing(a, b federatedCard, sort string) bool {
	missing := func(c federatedCard) bool {
		switch sort {
		case "year":
			return c.Year == nil
		case "rating":
			return c.Rating == nil
		case "imdbRating":
			return c.IMDbRating == nil
		case "watched":
			return c.WatchedOn == nil
		case "release":
			return releaseDay(c) == nil
		case "duration":
			return c.DurationSeconds == nil
		}
		return false
	}
	return missing(a) != missing(b)
}

// entryDuration is the playing time of an entry from its files, or from its TMDB runtime when no file was probed.
func entryDuration(fileSeconds *float64, runtimeMinutes *int32) *float64 {
	if fileSeconds != nil && *fileSeconds > 0 {
		return fileSeconds
	}
	if runtimeMinutes != nil && *runtimeMinutes > 0 {
		seconds := float64(*runtimeMinutes) * 60
		return &seconds
	}
	return nil
}

// releaseDay is the release date of a card, or the last day of its year when only the year is known, as the
// listing queries order it.
func releaseDay(c federatedCard) *time.Time {
	if c.ReleaseDate != nil {
		return c.ReleaseDate
	}
	if c.Year == nil {
		return nil
	}
	day := time.Date(int(*c.Year), time.December, 31, 0, 0, 0, 0, time.UTC)
	return &day
}

// groupCards keeps each title's place in sort order, but makes its first copy in the preferred language primary.
func groupCards(cards []sourcedCard, preferredLanguage string) []catalogCardDTO {
	type titleGroup struct {
		index     int
		preferred bool
	}
	out := []catalogCardDTO{}
	byTitle := map[string]titleGroup{}
	for _, c := range cards {
		if c.TMDBID != nil {
			key := c.Kind + ":" + strconv.Itoa(int(*c.TMDBID))
			preferred := preferredLanguage != "" && c.MetadataLanguage != nil && *c.MetadataLanguage == preferredLanguage
			if group, ok := byTitle[key]; ok {
				g := &out[group.index]
				watched := g.Watched || c.Watched
				unwatched := min(g.UnwatchedCount, c.UnwatchedCount)
				episodes := max(g.EpisodeCount, c.EpisodeCount)
				if preferred && !group.preferred {
					g.itemCardDTO = c.itemCardDTO
					g.Sources = slices.Insert(g.Sources, 0, c.source)
					group.preferred = true
					byTitle[key] = group
				} else {
					g.Sources = append(g.Sources, c.source)
				}
				g.Watched, g.UnwatchedCount, g.EpisodeCount = watched, unwatched, episodes
				continue
			}
			byTitle[key] = titleGroup{index: len(out), preferred: preferred}
		}
		out = append(out, catalogCardDTO{itemCardDTO: c.itemCardDTO, Sources: []cardSourceDTO{c.source}})
	}
	return out
}
