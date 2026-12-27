package api

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/google/uuid"
)

func TestPeerCORSAllowsPairedOriginOnly(t *testing.T) {
	env, peer, _ := pairedEnv(t)
	path := "/api/v1/items/" + uuid.New().String()

	preflight := func(origin string) *httptest.ResponseRecorder {
		req := httptest.NewRequest(http.MethodOptions, path, nil)
		req.Header.Set("Origin", origin)
		req.Header.Set("Access-Control-Request-Method", http.MethodGet)
		req.Header.Set("Access-Control-Request-Headers", "authorization")
		rec := httptest.NewRecorder()
		env.h.ServeHTTP(rec, req)
		return rec
	}

	rec := preflight(peer.srv.URL)
	if rec.Code != http.StatusNoContent || rec.Header().Get("Access-Control-Allow-Origin") != peer.srv.URL {
		t.Fatalf("paired origin preflight: %d %v", rec.Code, rec.Header())
	}
	if !strings.Contains(rec.Header().Get("Access-Control-Allow-Headers"), "Authorization") {
		t.Fatalf("authorization header not allowed: %v", rec.Header())
	}

	if rec := preflight("https://evil.example.org"); rec.Header().Get("Access-Control-Allow-Origin") != "" {
		t.Fatalf("unpaired origin allowed: %v", rec.Header())
	}
}

func TestCastReceiverCORSAllowsStreamOnly(t *testing.T) {
	env, _, _ := pairedEnv(t)
	request := func(method, path, origin string) *httptest.ResponseRecorder {
		req := httptest.NewRequest(method, path, nil)
		req.Header.Set("Origin", origin)
		if method == http.MethodOptions {
			req.Header.Set("Access-Control-Request-Method", http.MethodGet)
		}
		rec := httptest.NewRecorder()
		env.h.ServeHTTP(rec, req)
		return rec
	}
	stream := "/api/v1/stream/" + uuid.New().String() + "/index.m3u8"

	if rec := request(http.MethodGet, stream, castReceiverOrigin); rec.Header().Get("Access-Control-Allow-Origin") != castReceiverOrigin {
		t.Fatalf("cast receiver not allowed on the stream: %d %v", rec.Code, rec.Header())
	}
	if rec := request(http.MethodOptions, stream, castReceiverOrigin); rec.Code != http.StatusNoContent ||
		!strings.Contains(rec.Header().Get("Access-Control-Allow-Headers"), "Range") {
		t.Fatalf("cast receiver preflight: %d %v", rec.Code, rec.Header())
	}
	if rec := request(http.MethodGet, stream, "https://evil.example.org"); rec.Header().Get("Access-Control-Allow-Origin") != "" {
		t.Fatalf("other origin allowed on the stream: %v", rec.Header())
	}
	items := "/api/v1/items/" + uuid.New().String()
	if rec := request(http.MethodOptions, items, castReceiverOrigin); rec.Header().Get("Access-Control-Allow-Origin") != "" {
		t.Fatalf("cast receiver allowed beyond the stream: %v", rec.Header())
	}
}
