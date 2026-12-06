package api

import (
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"math"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/go-chi/chi/v5/middleware"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"toto/api/internal/auth"
	"toto/api/internal/httpx"
	"toto/api/internal/store"
)

var (
	errInvalidRefresh = errors.New("invalid refresh token")
	errRefreshReused  = errors.New("refresh token reused")
)

type loginRequest struct {
	Username string `json:"username"`
	Password string `json:"password"`
	sessionOptions
}

func (s *Server) login(w http.ResponseWriter, r *http.Request) {
	var req loginRequest
	if !httpx.DecodeRequired(w, r, &req) {
		return
	}
	if err := req.normalize(); err != nil {
		httpx.Error(w, http.StatusBadRequest, "validation", err.Error())
		return
	}
	ip := clientIP(r)
	username := strings.ToLower(strings.TrimSpace(req.Username))
	// The account limiter only counts attempts the address limiter let through.
	wait := s.loginIPs.allow(ip)
	if wait == 0 {
		wait = s.loginUsers.allow(username)
	}
	if wait > 0 {
		slog.WarnContext(r.Context(), "login throttled", "username", username, "client_ip", ip,
			"retry_after", wait, "request_id", middleware.GetReqID(r.Context()))
		w.Header().Set("Retry-After", strconv.Itoa(int(math.Ceil(wait.Seconds()))))
		httpx.Error(w, http.StatusTooManyRequests, "rate_limited", "too many login attempts")
		return
	}
	if len(req.Password) > maxPasswordLen {
		loginFailed(w, r, username, ip)
		return
	}

	ctx := r.Context()
	user, err := s.q.GetUserByUsername(ctx, strings.TrimSpace(req.Username))
	if errors.Is(err, pgx.ErrNoRows) {
		auth.BurnPasswordCheck(req.Password)
		loginFailed(w, r, username, ip)
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	ok, err := auth.VerifyPassword(req.Password, user.PasswordHash)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	if !ok {
		loginFailed(w, r, username, ip)
		return
	}

	sess, err := s.createSession(ctx, s.q, user, uuid.New(), req.DeviceName)
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	s.loginUsers.reset(username)
	s.writeSession(w, http.StatusOK, sess, req.TokenDelivery)
}

// loginFailed logs the attempt with the client address, for fail2ban or CrowdSec.
func loginFailed(w http.ResponseWriter, r *http.Request, username, ip string) {
	slog.WarnContext(r.Context(), "login failed", "username", username, "client_ip", ip,
		"request_id", middleware.GetReqID(r.Context()))
	httpx.Error(w, http.StatusUnauthorized, "invalid_credentials", "invalid username or password")
}

type refreshRequest struct {
	RefreshToken string `json:"refreshToken"`
}

// readRefreshToken prefers the body (mobile) and falls back to the cookie (web).
func readRefreshToken(w http.ResponseWriter, r *http.Request) (token, delivery string, err error) {
	var req refreshRequest
	if err := httpx.Decode(w, r, &req); err != nil && !errors.Is(err, io.EOF) {
		return "", "", err
	}
	if req.RefreshToken != "" {
		return req.RefreshToken, deliveryBody, nil
	}
	if c, err := r.Cookie(refreshCookieName); err == nil && c.Value != "" {
		return c.Value, deliveryCookie, nil
	}
	return "", "", errInvalidRefresh
}

func (s *Server) refresh(w http.ResponseWriter, r *http.Request) {
	token, delivery, err := readRefreshToken(w, r)
	if err != nil {
		s.rejectRefresh(w, err)
		return
	}

	ctx := r.Context()
	var sess session
	err = pgx.BeginFunc(ctx, s.Pool, func(tx pgx.Tx) error {
		q := s.q.WithTx(tx)
		rt, err := q.GetRefreshTokenForUpdate(ctx, auth.HashRefreshToken(token))
		if errors.Is(err, pgx.ErrNoRows) {
			return errInvalidRefresh
		}
		if err != nil {
			return err
		}
		if rt.RevokedAt != nil {
			// A rotated token being presented again means it leaked: kill the whole chain.
			if err := q.RevokeRefreshFamily(ctx, rt.FamilyID); err != nil {
				return err
			}
			slog.WarnContext(ctx, "refresh token reuse detected", "user_id", rt.UserID, "family_id", rt.FamilyID)
			return nil
		}
		if time.Now().After(rt.ExpiresAt) {
			return errInvalidRefresh
		}
		if err := q.RevokeRefreshToken(ctx, rt.ID); err != nil {
			return err
		}
		user, err := q.GetUserByID(ctx, rt.UserID)
		if err != nil {
			return err
		}
		sess, err = s.createSession(ctx, q, user, rt.FamilyID, rt.DeviceName)
		return err
	})
	if err == nil && sess.accessToken == "" {
		err = errRefreshReused
	}
	if errors.Is(err, errInvalidRefresh) || errors.Is(err, errRefreshReused) {
		s.rejectRefresh(w, err)
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	s.writeSession(w, http.StatusOK, sess, delivery)
}

func (s *Server) rejectRefresh(w http.ResponseWriter, err error) {
	s.clearRefreshCookie(w)
	if errors.Is(err, errInvalidRefresh) || errors.Is(err, errRefreshReused) {
		httpx.Error(w, http.StatusUnauthorized, "invalid_refresh_token", "refresh token is invalid, expired or revoked")
		return
	}
	httpx.Error(w, http.StatusBadRequest, "invalid_body", err.Error())
}

func (s *Server) logout(w http.ResponseWriter, r *http.Request) {
	token, _, err := readRefreshToken(w, r)
	s.clearRefreshCookie(w)
	if err == nil {
		ctx := r.Context()
		rt, err := s.q.GetRefreshTokenForUpdate(ctx, auth.HashRefreshToken(token))
		if err == nil {
			err = s.q.RevokeRefreshFamily(ctx, rt.FamilyID)
		}
		if err != nil && !errors.Is(err, pgx.ErrNoRows) {
			httpx.InternalError(w, r, err)
			return
		}
	}
	w.WriteHeader(http.StatusNoContent)
}

func (s *Server) me(w http.ResponseWriter, r *http.Request) {
	p, _ := auth.PrincipalFrom(r.Context())
	user, err := s.q.GetUserByID(r.Context(), p.UserID)
	if errors.Is(err, pgx.ErrNoRows) {
		httpx.Error(w, http.StatusUnauthorized, "unauthorized", "user no longer exists")
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	httpx.JSON(w, http.StatusOK, toMeDTO(user))
}

type updatePreferencesRequest struct {
	AutoplayNext     *bool                  `json:"autoplayNext"`
	Locale           *string                `json:"locale"`
	TrackPreferences *trackPreferencesPatch `json:"trackPreferences"`
}

// updateMe changes the caller's own preferences.
func (s *Server) updateMe(w http.ResponseWriter, r *http.Request) {
	var req updatePreferencesRequest
	if !httpx.DecodeRequired(w, r, &req) {
		return
	}
	if req.Locale != nil {
		locale, ok := canonicalLocale(*req.Locale)
		if !ok {
			httpx.Error(w, http.StatusBadRequest, "validation", errUnsupportedLocale.Error())
			return
		}
		req.Locale = &locale
	}
	var patch []byte
	if req.TrackPreferences != nil {
		if err := req.TrackPreferences.validate(); err != nil {
			httpx.Error(w, http.StatusBadRequest, "validation", err.Error())
			return
		}
		var err error
		if patch, err = json.Marshal(req.TrackPreferences); err != nil {
			httpx.InternalError(w, r, err)
			return
		}
	}
	p, _ := auth.PrincipalFrom(r.Context())
	user, err := s.q.UpdateUserPreferences(r.Context(), store.UpdateUserPreferencesParams{ID: p.UserID, AutoplayNext: req.AutoplayNext, Locale: req.Locale})
	if err == nil && patch != nil {
		user, err = s.q.MergeUserTrackPreferences(r.Context(), store.MergeUserTrackPreferencesParams{ID: p.UserID, Patch: patch})
	}
	if errors.Is(err, pgx.ErrNoRows) {
		httpx.Error(w, http.StatusUnauthorized, "unauthorized", "user no longer exists")
		return
	}
	if err != nil {
		httpx.InternalError(w, r, err)
		return
	}
	httpx.JSON(w, http.StatusOK, toMeDTO(user))
}
