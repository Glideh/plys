package database

import (
	"context"
	"os"
	"strings"
	"testing"
	"time"
)

func TestConnectGivesUpWhenTheDatabaseStaysDown(t *testing.T) {
	old := connectTimeout
	connectTimeout = 1500 * time.Millisecond
	t.Cleanup(func() { connectTimeout = old })

	start := time.Now()
	_, err := Connect(context.Background(), "postgres://u:p@127.0.0.1:1/db?sslmode=disable&connect_timeout=1")
	if err == nil || !strings.Contains(err.Error(), "ping database") {
		t.Fatalf("expected a ping error, got %v", err)
	}
	if elapsed := time.Since(start); elapsed < time.Second {
		t.Errorf("must retry before giving up, returned after %v", elapsed)
	}
}

func testDatabaseURL(t *testing.T) string {
	t.Helper()
	url := os.Getenv("TEST_DATABASE_URL")
	if url == "" {
		if os.Getenv("TESTDB_REQUIRED") != "" {
			t.Fatal("TEST_DATABASE_URL not set while TESTDB_REQUIRED is")
		}
		t.Skip("TEST_DATABASE_URL not set")
	}
	return url
}

func TestConnectSucceedsWhenTheDatabaseIsUp(t *testing.T) {
	pool, err := Connect(context.Background(), testDatabaseURL(t))
	if err != nil {
		t.Fatal(err)
	}
	pool.Close()
}

func TestConnectPlansRepeatedStatementsForTheirParameters(t *testing.T) {
	ctx := context.Background()
	pool, err := Connect(ctx, testDatabaseURL(t))
	if err != nil {
		t.Fatal(err)
	}
	defer pool.Close()
	// Plans are counted per connection.
	conn, err := pool.Acquire(ctx)
	if err != nil {
		t.Fatal(err)
	}
	defer conn.Release()

	const statement = "SELECT $1::int AS plan_probe"
	const runs = 10 // PostgreSQL considers a generic plan from the sixth run
	for i := range runs {
		if _, err := conn.Exec(ctx, statement, i); err != nil {
			t.Fatal(err)
		}
	}
	var generic, custom int
	if err := conn.QueryRow(ctx, "SELECT generic_plans, custom_plans FROM pg_prepared_statements WHERE statement = $1", statement).Scan(&generic, &custom); err != nil {
		t.Fatal(err)
	}
	if generic != 0 || custom != runs {
		t.Errorf("expected %d custom plans and no generic one, got %d and %d", runs, custom, generic)
	}
}

func TestConnectKeepsThePlanModeOfTheURL(t *testing.T) {
	ctx := context.Background()
	url := testDatabaseURL(t)
	separator := "?"
	if strings.Contains(url, "?") {
		separator = "&"
	}
	pool, err := Connect(ctx, url+separator+"plan_cache_mode=auto")
	if err != nil {
		t.Fatal(err)
	}
	defer pool.Close()
	var mode string
	if err := pool.QueryRow(ctx, "SHOW plan_cache_mode").Scan(&mode); err != nil {
		t.Fatal(err)
	}
	if mode != "auto" {
		t.Errorf("expected the mode of the URL, got %q", mode)
	}
}
