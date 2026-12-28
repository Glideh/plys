package database_test

import (
	"context"
	"testing"

	"github.com/jackc/pgx/v5/stdlib"
	"github.com/pressly/goose/v3"

	"toto/api/db/migrations"
	"toto/api/internal/testdb"
)

func TestRepairTrackPreferencesMigration(t *testing.T) {
	const version = 40
	ctx := context.Background()
	pool := testdb.New(t, "test_database")
	db := stdlib.OpenDBFromPool(pool)
	t.Cleanup(func() { db.Close() })
	provider, err := goose.NewProvider(goose.DialectPostgres, db, migrations.FS)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := provider.ApplyVersion(ctx, version, false); err != nil {
		t.Fatal(err)
	}

	cases := []struct{ name, stored, want string }{
		{"untouched", `{}`, `{}`},
		{"healthy", `{"audio": {"en": "original"}, "subtitles": {"en": "fr"}}`, `{"audio": {"en": "original"}, "subtitles": {"en": "fr"}}`},
		{"one-category", `{"audio": {"en": "original"}, "subtitles": [{}, null]}`, `{"audio": {"en": "original"}, "subtitles": {}}`},
		{
			"both-categories",
			`{"audio": [{"en": "original", "ja": "fr"}, null, {"ja": "original"}], "subtitles": [{"en": "en"}, null, {"en": "fr", "fr": "off"}, null, {}, {"en": "off"}]}`,
			`{"audio": {"en": "original", "ja": "original"}, "subtitles": {"en": "off", "fr": "off"}}`,
		},
	}
	for _, c := range cases {
		if _, err := pool.Exec(ctx, `INSERT INTO users (username, password_hash, role, track_preferences) VALUES ($1, 'x', 'user', $2::jsonb)`, c.name, c.stored); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := provider.ApplyVersion(ctx, version, true); err != nil {
		t.Fatal(err)
	}
	for _, c := range cases {
		var got string
		var same bool
		if err := pool.QueryRow(ctx, `SELECT track_preferences::text, track_preferences = $2::jsonb FROM users WHERE username = $1`, c.name, c.want).Scan(&got, &same); err != nil {
			t.Fatal(err)
		}
		if !same {
			t.Errorf("%s: got %s, want %s", c.name, got, c.want)
		}
	}
}
