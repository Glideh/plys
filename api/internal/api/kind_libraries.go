package api

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"net/url"
	"slices"
	"strings"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"toto/api/internal/auth"
	"toto/api/internal/httpx"
	"toto/api/internal/store"
)

// libraryScope narrows a kind listing to one library, of this server or of a paired one.
// The zero value is every library of every server.
type libraryScope struct {
	// peer holds the library; nil when it is on this server.
	peer      *store.Peer
	libraryID *uuid.UUID
}

// asksPeers tells whether a listing needs the paired servers: not when it is narrowed to a local library.
func (c libraryScope) asksPeers() bool { return c.peer != nil || c.libraryID == nil }

// libraryKey is the library as sent to the peers, empty for all of them.
func (c libraryScope) libraryKey() string {
	if c.libraryID == nil {
		return ""
	}
	return c.libraryID.String()
}

// libraryParam reads the optional library parameter; it answers the error itself.
func libraryParam(w http.ResponseWriter, r *http.Request) (*uuid.UUID, bool) {
	raw := r.URL.Query().Get("library")
	if raw == "" {
		return nil, true
	}
	id, err := uuid.Parse(raw)
	if err != nil {
		httpx.Error(w, http.StatusBadRequest, "validation", "library must be a uuid")
		return nil, false
	}
	return &id, true
}

// parseLibraryScope reads the library parameter, and the server holding it: this one when omitted.
func (s *Server) parseLibraryScope(w http.ResponseWriter, r *http.Request) (libraryScope, bool) {
	var scope libraryScope
	var ok bool
	if scope.libraryID, ok = libraryParam(w, r); !ok {
		return scope, false
	}
	raw := r.URL.Query().Get("server")
	if raw == "" {
		return scope, true
	}
	serverID, err := uuid.Parse(raw)
	if err != nil || scope.libraryID == nil {
		httpx.Error(w, http.StatusBadRequest, "validation", "server must be a uuid, given with a library")
		return scope, false
	}
	if serverID == s.Identity.ID {
		return scope, true
	}
	peer, err := s.q.GetPeer(r.Context(), serverID)
	if errors.Is(err, pgx.ErrNoRows) {
		httpx.Error(w, http.StatusNotFound, "not_found", "server not found")
		return scope, false
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return scope, false
	}
	scope.peer = &peer
	return scope, true
}

// fanOutScope is fanOutPeers limited to the server of the scope, if any. That server is reported as unavailable even
// when paused: the caller asked for it by name.
func fanOutScope[T any](ctx context.Context, s *Server, scope libraryScope, what string, call func(context.Context, store.Peer) (T, error)) ([]T, []string, error) {
	if scope.peer == nil {
		return fanOutPeers(ctx, s, what, call)
	}
	result, err := call(ctx, *scope.peer)
	if err != nil {
		if !errors.Is(err, errPeerSkipped) {
			slog.Warn("federated "+what+" unavailable", "peer", scope.peer.ID, "err", err)
		}
		return nil, []string{peerDisplayName(*scope.peer)}, nil
	}
	return []T{result}, []string{}, nil
}

// peerLibraryDTO is a library as shared with a paired server: nothing but what its users need to pick it.
type peerLibraryDTO struct {
	ID   uuid.UUID `json:"id"`
	Name string    `json:"name"`
}

type kindLibraryDTO struct {
	peerLibraryDTO
	ServerID   uuid.UUID `json:"serverId"`
	ServerName string    `json:"serverName"`
	// Local is set for the libraries of this server.
	Local bool `json:"local"`
}

type kindLibrariesResponse struct {
	Items              []kindLibraryDTO `json:"items"`
	UnavailableServers int              `json:"unavailableServers"`
	// UnavailableServerNames names the peers left out, so that clients can say which servers are missing.
	UnavailableServerNames []string `json:"unavailableServerNames"`
}

func (s *Server) kindLibraries(ctx context.Context, userID uuid.UUID, isAdmin bool, kind string) ([]peerLibraryDTO, error) {
	rows, err := s.q.ListKindLibraries(ctx, store.ListKindLibrariesParams{Kind: kind, IsAdmin: isAdmin, UserID: userID})
	if err != nil {
		return nil, err
	}
	out := make([]peerLibraryDTO, 0, len(rows))
	for _, row := range rows {
		out = append(out, peerLibraryDTO{ID: row.ID, Name: row.Name})
	}
	return out, nil
}

// listKindLibraries lists the libraries of one kind that the caller can read: those of this server first, then those
// of each paired server.
func (s *Server) listKindLibraries(w http.ResponseWriter, r *http.Request) {
	kind := chi.URLParam(r, "kind")
	if !slices.Contains(libraryKinds, kind) {
		httpx.Error(w, http.StatusBadRequest, "validation", "kind must be one of: movies, series, other")
		return
	}
	ctx := r.Context()
	p, _ := auth.PrincipalFrom(ctx)
	local, err := s.kindLibraries(ctx, p.UserID, p.Role == auth.RoleAdmin, kind)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	serverName, err := s.Settings.ServerName(ctx)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	results, unavailable, err := fanOutPeers(ctx, s, "libraries", func(ctx context.Context, peer store.Peer) ([]kindLibraryDTO, error) {
		key := strings.Join([]string{p.UserID.String(), kind}, "\x00")
		libraries, err := cachedPeerCall(ctx, s, s.peerLibraries, peer, key, func(ctx context.Context) ([]peerLibraryDTO, error) {
			return s.fetchPeerLibraries(ctx, peer, p.UserID, kind)
		})
		if err != nil {
			return nil, err
		}
		out := make([]kindLibraryDTO, 0, len(libraries))
		for _, l := range libraries {
			out = append(out, kindLibraryDTO{peerLibraryDTO: l, ServerID: peer.ID, ServerName: peerDisplayName(peer)})
		}
		return out, nil
	})
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	response := kindLibrariesResponse{Items: []kindLibraryDTO{}, UnavailableServers: len(unavailable), UnavailableServerNames: unavailable}
	for _, l := range local {
		response.Items = append(response.Items, kindLibraryDTO{peerLibraryDTO: l, ServerID: s.Identity.ID, ServerName: serverName, Local: true})
	}
	for _, libraries := range results {
		response.Items = append(response.Items, libraries...)
	}
	httpx.JSON(w, http.StatusOK, response)
}

// peerKindLibraries lists the libraries of one kind for a user of a paired peer, under this server's own access rules.
func (s *Server) peerKindLibraries(w http.ResponseWriter, r *http.Request) {
	kind := chi.URLParam(r, "kind")
	if !slices.Contains(libraryKinds, kind) {
		httpx.Error(w, http.StatusBadRequest, "validation", "kind must be one of: movies, series, other")
		return
	}
	userID, ok := s.federatedUser(w, r)
	if !ok {
		return
	}
	libraries, err := s.kindLibraries(r.Context(), userID, false, kind)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	httpx.JSON(w, http.StatusOK, map[string]any{"items": libraries})
}

// fetchPeerLibraries reads the libraries of one peer for the user; callers go through callPeer. A peer too old to list
// them offers none: its titles still show in the unfiltered catalog.
func (s *Server) fetchPeerLibraries(ctx context.Context, peer store.Peer, userID uuid.UUID, kind string) ([]peerLibraryDTO, error) {
	token, err := s.federatedTokenFor(peer.ID, userID)
	if err != nil {
		return nil, err
	}
	var response struct {
		Items []peerLibraryDTO `json:"items"`
	}
	err = s.getPeerCatalog(ctx, peer.Url+"/api/v1/federation/catalog/kinds/"+url.PathEscape(kind)+"/libraries", token, &response)
	if errors.Is(err, errPeerUnexpected) {
		return nil, nil
	}
	return response.Items, err
}
