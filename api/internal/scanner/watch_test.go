package scanner

import (
	"context"
	"os"
	"path/filepath"
	"testing"
	"time"

	"github.com/google/uuid"

	"toto/api/internal/store"
	"toto/api/internal/testdb"
)

const testQuiet = 200 * time.Millisecond

type watchEnv struct {
	*watcher
	t       *testing.T
	root    string
	lib     uuid.UUID
	changes chan uuid.UUID
}

func startWatcher(t *testing.T, root string, setup func(*watcher)) watchEnv {
	t.Helper()
	e := watchEnv{t: t, root: root, lib: uuid.New(), changes: make(chan uuid.UUID, 100)}
	e.watcher = newWatcher(func(id uuid.UUID) { e.changes <- id })
	e.quiet = testQuiet
	if setup != nil {
		setup(e.watcher)
	}
	e.start(t.Context(), []store.LibraryPath{{LibraryID: e.lib, Path: root}})
	if e.fs == nil {
		t.Fatal("inotify is unavailable")
	}
	// The folders are first watched in the background; once more here to know that they all are.
	e.watchTree(t.Context(), root)
	return e
}

func (e watchEnv) expectChange(what string) {
	e.t.Helper()
	select {
	case id := <-e.changes:
		if id != e.lib {
			e.t.Fatalf("%s: reported library %s, want %s", what, id, e.lib)
		}
	case <-time.After(5 * time.Second):
		e.t.Fatalf("%s: not noticed", what)
	}
	e.expectNothing(what + ", reported twice")
}

func (e watchEnv) expectNothing(what string) {
	e.t.Helper()
	select {
	case <-e.changes:
		e.t.Fatalf("%s: unexpected change", what)
	case <-time.After(3 * testQuiet):
	}
}

func TestWatcherReportsVideoChanges(t *testing.T) {
	t.Parallel()
	root := t.TempDir()
	touch(t, root, "Alien.1979.mkv", "Show/Season 01/Show.S01E01.mkv")
	e := startWatcher(t, root, nil)

	touch(t, root, "Show/Season 01/Show.S01E01.nfo", "Show/Season 01/._Show.S01E02.mkv", "@eaDir/Show.S01E02.mkv")
	e.expectNothing("files that are not scanned")

	touch(t, root, "Show/Season 01/Show.S01E02.mkv")
	e.expectChange("new file")

	touch(t, root, "Other/Season 01/Other.S01E01.mkv")
	e.expectChange("new file in new folders")
	touch(t, root, "Other/Season 01/Other.S01E02.mkv")
	e.expectChange("second file in a new folder")

	if err := os.Rename(filepath.Join(root, "Alien.1979.mkv"), filepath.Join(root, "Alien.1979.part")); err != nil {
		t.Fatal(err)
	}
	e.expectChange("renamed file")

	if err := os.RemoveAll(filepath.Join(root, "Other")); err != nil {
		t.Fatal(err)
	}
	e.expectChange("deleted folder")
}

func TestWatcherFollowsMovedFolders(t *testing.T) {
	t.Parallel()
	root, outside := t.TempDir(), t.TempDir()
	touch(t, root, "Shwo/Season 01/Show.S01E01.mkv")
	touch(t, outside, "Movie/Movie.2020.mkv")
	e := startWatcher(t, root, nil)

	if err := os.Rename(filepath.Join(root, "Shwo"), filepath.Join(root, "Show")); err != nil {
		t.Fatal(err)
	}
	e.expectChange("renamed folder")
	touch(t, root, "Show/Season 01/Show.S01E02.mkv")
	e.expectChange("new file below a renamed folder")
	touch(t, root, "Show/Season 02/Show.S02E01.mkv")
	e.expectChange("new folder in a renamed folder")

	if err := os.Rename(filepath.Join(outside, "Movie"), filepath.Join(root, "Movie")); err != nil {
		t.Fatal(err)
	}
	e.expectChange("folder moved into the library")

	if err := os.Rename(filepath.Join(root, "Movie"), filepath.Join(outside, "Movie")); err != nil {
		t.Fatal(err)
	}
	e.expectChange("folder moved out of the library")
	touch(t, outside, "Movie/Movie.2020.1080p.mkv")
	e.expectNothing("file outside the library")
}

func TestWatcherWaitsForTheEndOfACopy(t *testing.T) {
	root := t.TempDir()
	e := startWatcher(t, root, nil)

	f, err := os.Create(filepath.Join(root, "Alien.1979.mkv"))
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	for range 15 {
		if _, err := f.WriteString("x"); err != nil {
			t.Fatal(err)
		}
		time.Sleep(testQuiet / 5)
		if len(e.changes) > 0 {
			t.Fatal("reported while the file was being written")
		}
	}
	e.expectChange("copied file")
}

func TestWatcherLeavesNetworkSharesOut(t *testing.T) {
	t.Parallel()
	root := t.TempDir()
	touch(t, root, "Local/Alien.1979.mkv", "Share/Movies/Aliens.1986.mkv")
	e := startWatcher(t, root, func(w *watcher) {
		w.isNetwork = func(path string) bool { return path == filepath.Join(root, "Share") }
	})

	touch(t, root, "Share/Movies/Heat.1995.mkv")
	e.expectNothing("file on a share")
	// A scan walks every folder, shares included.
	if e.watchDir(filepath.Join(root, "Share/Movies")) {
		t.Fatal("a folder below a share must not be watched")
	}
	touch(t, root, "Local/Heat.1995.mkv")
	e.expectChange("file next to a share")
}

func TestWatcherStopsWithTheLibraryFolders(t *testing.T) {
	t.Parallel()
	root := t.TempDir()
	touch(t, root, "A/Alien.1979.mkv", "B/Aliens.1986.mkv")
	e := startWatcher(t, root, nil)

	e.setRoots(e.lib, []string{filepath.Join(root, "A")})
	touch(t, root, "B/Heat.1995.mkv")
	e.expectNothing("folder removed from the library")
	touch(t, root, "A/Heat.1995.mkv")
	e.expectChange("folder kept in the library")

	touch(t, root, "A/Ronin.1998.mkv")
	e.setRoots(e.lib, nil)
	e.expectNothing("deleted library")
	if n := len(e.fs.WatchList()); n != 0 {
		t.Fatalf("%d folders still watched", n)
	}
}

func TestChangeDuringAScanSchedulesAnother(t *testing.T) {
	s := New(nil, fakeProber{}, nil, 0)
	id := uuid.New()
	s.statuses[id] = &Status{LibraryID: id, State: StateRunning}
	s.filesChanged(id)
	if len(s.queue) != 0 || !s.takeAgain(id) || s.takeAgain(id) {
		t.Fatal("a change during a scan must be kept, once, for when it ends")
	}
	s.statuses[id].State = StateDone
	s.filesChanged(id)
	if len(s.queue) != 1 {
		t.Fatal("a change after a scan must queue another")
	}
}

func TestRunScansChangedLibraries(t *testing.T) {
	pool := testdb.New(t, "test_scanner")
	root := t.TempDir()
	touch(t, root, "Alien.1979.mkv")
	id := newLibrary(t, pool, "movies", root)
	s := New(pool, fakeProber{}, nil, 0)
	s.watch.quiet = testQuiet
	ctx, cancel := context.WithCancel(context.Background())
	done := make(chan struct{})
	go func() {
		defer close(done)
		s.Run(ctx)
	}()
	defer func() {
		cancel()
		<-done
	}()

	waitMovies := func(want int64) {
		t.Helper()
		for deadline := time.Now().Add(5 * time.Second); counts(t, pool, id)["movie"] != want; time.Sleep(50 * time.Millisecond) {
			if time.Now().After(deadline) {
				t.Fatalf("expected %d movies, got %v", want, counts(t, pool, id))
			}
		}
	}
	s.Enqueue(id)
	waitMovies(1)
	touch(t, root, "Aliens (1986)/Aliens.1986.mkv")
	waitMovies(2)

	// Folders added to a library are watched from the scan that follows.
	added := t.TempDir()
	touch(t, added, "Heat.1995.mkv")
	if err := store.New(pool).AddLibraryPath(ctx, store.AddLibraryPathParams{LibraryID: id, Path: added}); err != nil {
		t.Fatal(err)
	}
	s.Enqueue(id)
	waitMovies(3)
	touch(t, added, "Ronin.1998.mkv")
	waitMovies(4)
}
