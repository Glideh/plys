package api

import (
	"fmt"
	"net/http"
	"testing"
)

func TestAutoplayPreference(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)

	if me := e.get(t, admin, "/api/v1/me"); me["autoplayNext"] != false {
		t.Fatalf("autoplay must be off by default: %v", me)
	}
	r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"autoplayNext": true})
	if r.status != http.StatusOK || r.body["autoplayNext"] != true {
		t.Fatalf("enable autoplay: %d %v", r.status, r.body)
	}
	if me := e.get(t, admin, "/api/v1/me"); me["autoplayNext"] != true {
		t.Errorf("the preference must persist: %v", me)
	}
	// An empty patch leaves the preference untouched.
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{}); r.body["autoplayNext"] != true {
		t.Errorf("empty patch must not reset it: %v", r.body)
	}

	if r := do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "alice", "password": "password123"}); r.status != http.StatusCreated || r.body["autoplayNext"] != false {
		t.Fatalf("a new user starts with autoplay off: %d %v", r.status, r.body)
	}
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", "", map[string]any{"autoplayNext": true}); r.status != http.StatusUnauthorized {
		t.Errorf("preferences need authentication: %d", r.status)
	}
}

func TestTrackPreferences(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)
	rules := func(body map[string]any) map[string]any { return body["trackPreferences"].(map[string]any) }

	if me := e.get(t, admin, "/api/v1/me"); fmt.Sprint(rules(me)) != "map[audio:map[] subtitles:map[]]" {
		t.Fatalf("no rule by default: %v", me["trackPreferences"])
	}
	r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"trackPreferences": map[string]any{"audio": map[string]any{"en": "original", "ja": "fr"}, "subtitles": map[string]any{"en": "en"}}})
	if r.status != http.StatusOK || fmt.Sprint(rules(r.body)) != "map[audio:map[en:original ja:fr] subtitles:map[en:en]]" {
		t.Fatalf("set rules: %d %v", r.status, r.body)
	}
	// Another device learning a rule keeps the others; null removes one.
	r = do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"trackPreferences": map[string]any{"audio": map[string]any{"ja": nil, "ko": "fr"}, "subtitles": map[string]any{"fr": "off"}}})
	if r.status != http.StatusOK || fmt.Sprint(rules(r.body)) != "map[audio:map[en:original ko:fr] subtitles:map[en:en fr:off]]" {
		t.Fatalf("merge rules: %d %v", r.status, r.body)
	}
	if me := e.get(t, admin, "/api/v1/me"); fmt.Sprint(rules(me)) != "map[audio:map[en:original ko:fr] subtitles:map[en:en fr:off]]" {
		t.Errorf("the rules must persist: %v", me["trackPreferences"])
	}
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"autoplayNext": true}); fmt.Sprint(rules(r.body)) != "map[audio:map[en:original ko:fr] subtitles:map[en:en fr:off]]" {
		t.Errorf("other preferences must not touch the rules: %v", r.body["trackPreferences"])
	}

	// The web client only sends the category that changed: the other one must stay as it is.
	for _, step := range []struct {
		patch map[string]any
		want  string
	}{
		{map[string]any{"audio": map[string]any{"ja": "original"}}, "map[audio:map[en:original ja:original ko:fr] subtitles:map[en:en fr:off]]"},
		{map[string]any{"subtitles": map[string]any{"ja": "fr"}}, "map[audio:map[en:original ja:original ko:fr] subtitles:map[en:en fr:off ja:fr]]"},
		{map[string]any{"audio": map[string]any{"ko": nil}, "subtitles": nil}, "map[audio:map[en:original ja:original] subtitles:map[en:en fr:off ja:fr]]"},
		{map[string]any{}, "map[audio:map[en:original ja:original] subtitles:map[en:en fr:off ja:fr]]"},
	} {
		if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"trackPreferences": step.patch}); r.status != http.StatusOK || fmt.Sprint(rules(r.body)) != step.want {
			t.Fatalf("patch %v: %d %v, want %s", step.patch, r.status, r.body["trackPreferences"], step.want)
		}
	}

	for _, invalid := range []map[string]any{
		{"audio": map[string]any{"EN": "fr"}},
		{"audio": map[string]any{"en": "off"}},
		{"subtitles": map[string]any{"en": "original"}},
		{"subtitles": map[string]any{"en": "french"}},
	} {
		if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"trackPreferences": invalid}); r.status != http.StatusBadRequest {
			t.Errorf("invalid rules must be rejected: %v → %d", invalid, r.status)
		}
	}

	if r := do(t, e.h, http.MethodPost, "/api/v1/users", admin, map[string]any{"username": "alice", "password": "password123"}); r.status != http.StatusCreated || r.body["trackPreferences"] != nil {
		t.Errorf("the rules of a user are only sent to themselves: %d %v", r.status, r.body)
	}
}

// A user without any rule yet starts with a single category.
func TestTrackPreferencesFirstRule(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)

	r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"trackPreferences": map[string]any{"subtitles": map[string]any{"en": "fr"}}})
	if r.status != http.StatusOK || fmt.Sprint(r.body["trackPreferences"]) != "map[audio:map[] subtitles:map[en:fr]]" {
		t.Fatalf("first rule: %d %v", r.status, r.body)
	}
}

func TestLocalePreference(t *testing.T) {
	e := newTestEnv(t)
	admin := setupAdmin(t, e.h).body["accessToken"].(string)

	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"locale": "en"}); r.status != http.StatusOK || r.body["locale"] != "en" {
		t.Fatalf("switch to en: %d %v", r.status, r.body)
	}
	if me := e.get(t, admin, "/api/v1/me"); me["locale"] != "en" {
		t.Errorf("the locale must persist: %v", me)
	}
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"locale": "de"}); r.status != http.StatusBadRequest {
		t.Errorf("unsupported locale must be rejected: %d %v", r.status, r.body)
	}
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"locale": ""}); r.status != http.StatusBadRequest {
		t.Errorf("empty locale must be rejected: %d %v", r.status, r.body)
	}
	if me := e.get(t, admin, "/api/v1/me"); me["locale"] != "en" {
		t.Errorf("a rejected update must not change the locale: %v", me)
	}
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"locale": "pt-br"}); r.status != http.StatusOK || r.body["locale"] != "pt-BR" {
		t.Errorf("pt-BR must be accepted case-insensitively and stored canonically: %d %v", r.status, r.body)
	}
	if r := do(t, e.h, http.MethodPatch, "/api/v1/me", admin, map[string]any{"locale": "pt"}); r.status != http.StatusBadRequest {
		t.Errorf("a bare pt locale must be rejected: %d %v", r.status, r.body)
	}
}
