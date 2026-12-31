package api

import (
	"context"
	"net/http"
	"slices"
	"strings"

	"github.com/google/uuid"
	"toto/api/internal/auth"
	"toto/api/internal/httpx"
	"toto/api/internal/store"
)

type sourcedHomeItem struct {
	homeItemDTO
	Source cardSourceDTO `json:"source"`
}

type homeResponse struct {
	ContinueWatching   []sourcedHomeItem `json:"continueWatching"`
	NextUp             []sourcedHomeItem `json:"nextUp"`
	UnavailableServers int               `json:"unavailableServers"`
	// UnavailableServerNames names the peers left out, so that clients can say which servers are missing.
	UnavailableServerNames []string `json:"unavailableServerNames"`
	// UnavailableServerIDs identifies the same peers, as the serverId of their items' source: a client keeps what it
	// last got from them instead of taking their absence for an empty answer.
	UnavailableServerIDs []uuid.UUID `json:"unavailableServerIds"`
}

func (s *Server) localHome(ctx context.Context, userID uuid.UUID, isAdmin bool) (homeResponse, error) {
	response := homeResponse{ContinueWatching: []sourcedHomeItem{}, NextUp: []sourcedHomeItem{}, UnavailableServerNames: []string{}, UnavailableServerIDs: []uuid.UUID{}}
	continued, err := s.localContinueWatching(ctx, userID, isAdmin)
	if err != nil {
		return response, err
	}
	next, err := s.localNextUp(ctx, userID, isAdmin)
	if err != nil {
		return response, err
	}
	name, err := s.Settings.ServerName(ctx)
	if err != nil {
		return response, err
	}
	for _, item := range continued {
		response.ContinueWatching = append(response.ContinueWatching, sourcedHomeItem{homeItemDTO: item, Source: cardSourceDTO{ServerID: s.Identity.ID, ServerName: name, ItemID: item.ID}})
	}
	for _, item := range next {
		response.NextUp = append(response.NextUp, sourcedHomeItem{homeItemDTO: item, Source: cardSourceDTO{ServerID: s.Identity.ID, ServerName: name, ItemID: item.ID}})
	}
	return response, nil
}

func (s *Server) peerHome(w http.ResponseWriter, r *http.Request) {
	userID, ok := s.federatedUser(w, r)
	if !ok {
		return
	}
	response, err := s.localHome(r.Context(), userID, false)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	httpx.JSON(w, http.StatusOK, response)
}

func (s *Server) home(w http.ResponseWriter, r *http.Request) {
	principal, _ := auth.PrincipalFrom(r.Context())
	response, err := s.localHome(r.Context(), principal.UserID, principal.Role == auth.RoleAdmin)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	results, unavailable, err := fanOutPeerResults(r.Context(), s, "home", func(ctx context.Context, peer store.Peer) (homeResponse, error) {
		return cachedPeerCall(ctx, s, s.peerHomes, peer, principal.UserID.String(), func(ctx context.Context) (homeResponse, error) {
			return s.fetchPeerHome(ctx, peer, principal.UserID)
		})
	})
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	response.UnavailableServers = len(unavailable)
	for _, peer := range unavailable {
		response.UnavailableServerNames = append(response.UnavailableServerNames, peerDisplayName(peer))
		response.UnavailableServerIDs = append(response.UnavailableServerIDs, peer.ID)
	}
	for _, result := range results {
		response.ContinueWatching = append(response.ContinueWatching, result.ContinueWatching...)
		response.NextUp = append(response.NextUp, result.NextUp...)
	}
	order := func(left, right sourcedHomeItem) int {
		if compared := right.UpdatedAt.Compare(left.UpdatedAt); compared != 0 {
			return compared
		}
		return strings.Compare(left.Source.ServerID.String()+left.ID.String(), right.Source.ServerID.String()+right.ID.String())
	}
	slices.SortStableFunc(response.ContinueWatching, order)
	response.NextUp = mergeNextUp(response.NextUp, response.ContinueWatching, s.Identity.ID)
	slices.SortStableFunc(response.NextUp, order)
	response.ContinueWatching = response.ContinueWatching[:min(len(response.ContinueWatching), homeRailSize)]
	response.NextUp = response.NextUp[:min(len(response.NextUp), homeRailSize)]
	httpx.JSON(w, http.StatusOK, response)
}

// fetchPeerHome reads the home rails of one peer for the user; callers go through callPeer.
func (s *Server) fetchPeerHome(ctx context.Context, peer store.Peer, userID uuid.UUID) (homeResponse, error) {
	var response homeResponse
	token, err := s.federatedTokenFor(peer.ID, userID)
	if err != nil {
		return response, err
	}
	if err := s.getPeerCatalog(ctx, peer.Url+"/api/v1/federation/home", token, &response); err != nil {
		return response, err
	}
	for _, rail := range [][]sourcedHomeItem{response.ContinueWatching, response.NextUp} {
		for index := range rail {
			item := &rail[index]
			item.Source = cardSourceDTO{ServerID: peer.ID, ServerName: peerDisplayName(peer), ServerURL: peer.Url, ItemID: item.ID}
			for _, url := range []**string{&item.PosterURL, &item.BackdropURL, &item.LogoURL} {
				if *url != nil && strings.HasPrefix(**url, "/") {
					absolute := peer.Url + **url
					*url = &absolute
				}
			}
		}
	}
	return response, nil
}

// episodeRank orders the episodes of a series by season, then episode.
func episodeRank(item homeItemDTO) int64 {
	var season, episode int64
	if item.SeasonNumber != nil {
		season = int64(*item.SeasonNumber)
	}
	if item.EpisodeNumber != nil {
		episode = int64(*item.EpisodeNumber)
	}
	return season*100000 + episode
}

// mergeNextUp keeps one "next up" card per series when the user watches it on several servers. Each server only knows
// the episodes watched on it, so the card that is furthest in the series wins (ties go to this server, then to the
// most recent activity) and carries the most recent activity of the series for the ordering. A series whose episode
// at or after that point is already in "continue watching" is left out, as each server does for its own episodes.
// Series without a TMDB ID cannot be matched across servers and are kept as they are.
func mergeNextUp(nextUp, continueWatching []sourcedHomeItem, localID uuid.UUID) []sourcedHomeItem {
	resumed := map[int32]int64{}
	for _, item := range continueWatching {
		if item.Kind != "episode" || item.SeriesTMDBID == nil {
			continue
		}
		if rank, ok := resumed[*item.SeriesTMDBID]; !ok || episodeRank(item.homeItemDTO) > rank {
			resumed[*item.SeriesTMDBID] = episodeRank(item.homeItemDTO)
		}
	}
	merged := make([]sourcedHomeItem, 0, len(nextUp))
	bySeries := map[int32]int{}
	for _, item := range nextUp {
		if item.SeriesTMDBID == nil {
			merged = append(merged, item)
			continue
		}
		key := *item.SeriesTMDBID
		index, seen := bySeries[key]
		if !seen {
			bySeries[key] = len(merged)
			merged = append(merged, item)
			continue
		}
		current := merged[index]
		latest := current.UpdatedAt
		if item.UpdatedAt.After(latest) {
			latest = item.UpdatedAt
		}
		if preferNextUp(item, current, localID) {
			current = item
		}
		current.UpdatedAt = latest
		merged[index] = current
	}
	kept := merged[:0]
	for _, item := range merged {
		if item.SeriesTMDBID != nil {
			if rank, ok := resumed[*item.SeriesTMDBID]; ok && rank >= episodeRank(item.homeItemDTO) {
				continue
			}
		}
		kept = append(kept, item)
	}
	return kept
}

// preferNextUp reports whether candidate should replace current as the "next up" card of their series.
func preferNextUp(candidate, current sourcedHomeItem, localID uuid.UUID) bool {
	if left, right := episodeRank(candidate.homeItemDTO), episodeRank(current.homeItemDTO); left != right {
		return left > right
	}
	if (candidate.Source.ServerID == localID) != (current.Source.ServerID == localID) {
		return candidate.Source.ServerID == localID
	}
	return candidate.UpdatedAt.After(current.UpdatedAt)
}
