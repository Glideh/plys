package api

import (
	"errors"
	"mime"
	"net/http"
	"os"
	"path/filepath"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"toto/api/internal/auth"
	"toto/api/internal/httpx"
)

// A download link only has to start the transfer, but browsers fetch it again to resume an interrupted download.
const downloadLinkTTL = 6 * time.Hour

type createDownloadRequest struct {
	VersionID uuid.UUID `json:"versionId"`
}

type downloadDTO struct {
	// URL fetches the file without any other credential, as a plain link the browser saves.
	URL       string    `json:"url"`
	ExpiresAt time.Time `json:"expiresAt"`
}

// createDownload signs a link to the original file of a version the caller can read.
func (s *Server) createDownload(w http.ResponseWriter, r *http.Request) {
	var req createDownloadRequest
	if !httpx.DecodeRequired(w, r, &req) {
		return
	}
	f, err := s.q.GetPlaybackFile(r.Context(), req.VersionID)
	if errors.Is(err, pgx.ErrNoRows) {
		httpx.Error(w, http.StatusNotFound, "not_found", "version not found or unreadable")
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	allowed, err := s.canAccessLibrary(r, f.LibraryID)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	if !allowed {
		httpx.Error(w, http.StatusNotFound, "not_found", "version not found or unreadable")
		return
	}
	p, _ := auth.PrincipalFrom(r.Context())
	token, err := s.Tokens.IssueDownload(p.UserID, f.ID, downloadLinkTTL)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	httpx.JSON(w, http.StatusCreated, downloadDTO{URL: "/api/v1/downloads/" + token, ExpiresAt: time.Now().Add(downloadLinkTTL)})
}

// serveDownload sends the file of a signed link as an attachment. Access is checked again, so a link stops working
// once its user is deleted or loses access to the library.
func (s *Server) serveDownload(w http.ResponseWriter, r *http.Request) {
	notFound := func() { httpx.Error(w, http.StatusNotFound, "not_found", "download link invalid or expired") }
	claims, err := s.Tokens.ParseDownload(chi.URLParam(r, "token"))
	if err != nil {
		notFound()
		return
	}
	userID, err := uuid.Parse(claims.Subject)
	if err != nil {
		notFound()
		return
	}
	ctx := r.Context()
	user, err := s.q.GetUserByID(ctx, userID)
	if errors.Is(err, pgx.ErrNoRows) {
		notFound()
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	role := user.Role
	if user.OriginPeerID != nil {
		role = auth.RoleUser
	}
	r = r.WithContext(auth.WithPrincipal(ctx, auth.Principal{UserID: user.ID, Role: role}))

	f, err := s.q.GetPlaybackFile(ctx, claims.FileID)
	if errors.Is(err, pgx.ErrNoRows) {
		notFound()
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	allowed, err := s.canAccessLibrary(r, f.LibraryID)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	if !allowed {
		notFound()
		return
	}

	file, err := os.Open(f.Path)
	if err != nil {
		httpx.Error(w, http.StatusNotFound, "not_found", "file not found")
		return
	}
	defer file.Close()
	info, err := file.Stat()
	if err != nil || !info.Mode().IsRegular() {
		httpx.Error(w, http.StatusNotFound, "not_found", "file not found")
		return
	}
	name := filepath.Base(f.Path)
	contentType := mime.TypeByExtension(filepath.Ext(name))
	if contentType == "" {
		contentType = "application/octet-stream"
	}
	w.Header().Set("Content-Type", contentType)
	w.Header().Set("Content-Disposition", mime.FormatMediaType("attachment", map[string]string{"filename": name}))
	w.Header().Set("Cache-Control", "private, no-store")
	http.ServeContent(w, r, name, info.ModTime(), file)
}
