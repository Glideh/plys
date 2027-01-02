package scanner

import (
	"context"
	"errors"
	"io/fs"
	"log/slog"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"

	"github.com/fsnotify/fsnotify"
	"github.com/google/uuid"

	"toto/api/internal/store"
)

// watchQuiet is how long the files of a library must stop changing before it is scanned, so that a
// file being copied is not probed halfway.
const watchQuiet = time.Minute

// watcher reports the libraries whose folders changed. Network shares are left to the periodic scan:
// inotify accepts them but never sees what other machines write there.
type watcher struct {
	quiet     time.Duration
	changed   func(uuid.UUID)
	isNetwork func(path string) bool

	// treeMu guards the watched folders. fs is nil until start, and stays nil when inotify is unavailable.
	treeMu       sync.Mutex
	fs           *fsnotify.Watcher
	dirs         map[string]bool
	network      map[string]bool
	limitReached bool

	// mu is separate so that reading fs.Errors never waits for a folder being added, which would deadlock.
	mu     sync.Mutex
	roots  map[string]uuid.UUID
	timers map[uuid.UUID]*time.Timer
}

func newWatcher(changed func(uuid.UUID)) *watcher {
	return &watcher{
		quiet:     watchQuiet,
		changed:   changed,
		isNetwork: isNetworkFS,
		dirs:      map[string]bool{},
		network:   map[string]bool{},
		roots:     map[string]uuid.UUID{},
		timers:    map[uuid.UUID]*time.Timer{},
	}
}

// start watches the given library folders until ctx is done.
func (w *watcher) start(ctx context.Context, paths []store.LibraryPath) {
	fsw, err := fsnotify.NewWatcher()
	if err != nil {
		slog.Warn("library folders are not watched, only periodic scans will find new files", "err", err)
		return
	}
	w.treeMu.Lock()
	w.fs = fsw
	w.treeMu.Unlock()
	w.mu.Lock()
	for _, p := range paths {
		w.roots[p.Path] = p.LibraryID
	}
	w.mu.Unlock()

	go func() {
		<-ctx.Done()
		_ = fsw.Close()
		w.mu.Lock()
		defer w.mu.Unlock()
		for _, t := range w.timers {
			t.Stop()
		}
	}()
	go func() {
		for err := range fsw.Errors {
			slog.Warn("watch library folders", "err", err)
			if errors.Is(err, fsnotify.ErrEventOverflow) {
				w.touchAll()
			}
		}
	}()
	go func() {
		for ev := range fsw.Events {
			w.handle(ctx, ev)
		}
	}()
	go func() {
		for _, p := range paths {
			w.watchTree(ctx, p.Path)
		}
		w.treeMu.Lock()
		defer w.treeMu.Unlock()
		slog.Info("watching library folders", "folders", len(w.dirs))
	}()
}

// setRoots replaces the folders of a library; none when it was deleted.
func (w *watcher) setRoots(id uuid.UUID, paths []string) {
	w.mu.Lock()
	for p, lib := range w.roots {
		if lib == id {
			delete(w.roots, p)
		}
	}
	for _, p := range paths {
		w.roots[p] = id
	}
	if t := w.timers[id]; t != nil && len(paths) == 0 {
		t.Stop()
		delete(w.timers, id)
	}
	w.mu.Unlock()

	w.treeMu.Lock()
	defer w.treeMu.Unlock()
	for d := range w.dirs {
		if _, ok := w.library(d); !ok {
			w.unwatch(d)
		}
	}
}

// watchDir watches one folder, not its subfolders. It returns false for a folder on a network share.
func (w *watcher) watchDir(path string) bool {
	w.treeMu.Lock()
	defer w.treeMu.Unlock()
	if w.fs == nil {
		return true
	}
	if _, ok := w.library(path); !ok {
		return true
	}
	for top := range w.network {
		if within(path, top) {
			return false
		}
	}
	if w.isNetwork(path) {
		w.network[path] = true
		slog.Info("folder on a network share, only periodic scans will find its new files", "path", path)
		return false
	}
	switch err := w.fs.Add(path); {
	case err == nil:
		w.dirs[path] = true
	case errors.Is(err, syscall.ENOSPC):
		if !w.limitReached {
			w.limitReached = true
			slog.Warn("too many folders to watch them all, raise fs.inotify.max_user_watches on the host", "path", path, "watched", len(w.dirs))
		}
	case !errors.Is(err, fs.ErrNotExist) && !errors.Is(err, fsnotify.ErrClosed):
		slog.Warn("watch folder", "path", path, "err", err)
	}
	return true
}

// watchTree watches a folder and everything below it, and tells whether it holds videos.
func (w *watcher) watchTree(ctx context.Context, root string) (videos bool) {
	_ = filepath.WalkDir(root, func(p string, d fs.DirEntry, err error) error {
		if ctx.Err() != nil {
			return ctx.Err()
		}
		if err != nil {
			return nil
		}
		if !d.IsDir() {
			videos = videos || isVideoFile(d.Name())
			return nil
		}
		if p != root && isIgnoredDir(d.Name()) || !w.watchDir(p) {
			return filepath.SkipDir
		}
		return nil
	})
	return videos
}

// unwatch must be called with treeMu held.
func (w *watcher) unwatch(dir string) {
	// Fails when the folder is gone, which already ended its watch.
	_ = w.fs.Remove(dir)
	delete(w.dirs, dir)
}

// forgetTree drops a folder that was deleted or moved and tells whether it was watched. A moved folder
// keeps its watches under the old paths otherwise: they are created again from its new place.
func (w *watcher) forgetTree(path string) bool {
	w.treeMu.Lock()
	defer w.treeMu.Unlock()
	if !w.dirs[path] {
		return false
	}
	for d := range w.dirs {
		if within(d, path) {
			w.unwatch(d)
		}
	}
	return true
}

func (w *watcher) handle(ctx context.Context, ev fsnotify.Event) {
	video := isVideoFile(filepath.Base(ev.Name))
	switch {
	case ev.Has(fsnotify.Remove) || ev.Has(fsnotify.Rename):
		if w.forgetTree(ev.Name) || video {
			w.touch(ev.Name)
		}
	case ev.Has(fsnotify.Create):
		if info, err := os.Lstat(ev.Name); err == nil && info.IsDir() {
			video = !isIgnoredDir(info.Name()) && w.watchTree(ctx, ev.Name)
		}
		if video {
			w.touch(ev.Name)
		}
	case ev.Has(fsnotify.Write) && video:
		w.touch(ev.Name)
	}
}

// touch reports the library holding path once nothing else changed in it for the quiet period.
func (w *watcher) touch(path string) {
	w.mu.Lock()
	defer w.mu.Unlock()
	if id, ok := w.libraryLocked(path); ok {
		w.schedule(id)
	}
}

func (w *watcher) touchAll() {
	w.mu.Lock()
	defer w.mu.Unlock()
	for _, id := range w.roots {
		w.schedule(id)
	}
}

// schedule must be called with mu held.
func (w *watcher) schedule(id uuid.UUID) {
	if t := w.timers[id]; t != nil {
		t.Reset(w.quiet)
		return
	}
	w.timers[id] = time.AfterFunc(w.quiet, func() { w.changed(id) })
}

func (w *watcher) library(path string) (uuid.UUID, bool) {
	w.mu.Lock()
	defer w.mu.Unlock()
	return w.libraryLocked(path)
}

// Libraries never share folders, so a path belongs to one at most.
func (w *watcher) libraryLocked(path string) (uuid.UUID, bool) {
	for root, id := range w.roots {
		if within(path, root) {
			return id, true
		}
	}
	return uuid.Nil, false
}

func within(path, root string) bool {
	return path == root || strings.HasPrefix(path, strings.TrimSuffix(root, "/")+"/")
}

// isNetworkFS recognizes network shares from the file system magic numbers of statfs(2).
func isNetworkFS(path string) bool {
	var st syscall.Statfs_t
	if err := syscall.Statfs(path, &st); err != nil {
		return false
	}
	switch uint32(st.Type) {
	case 0x517b, 0xff534d42, 0xfe534d42, // SMB, CIFS, SMB2
		0x6969,                 // NFS
		0x01021997,             // 9P, e.g. Windows folders in WSL
		0x00c36400,             // Ceph
		0x5346414f, 0x6b414653: // AFS
		return true
	}
	return false
}
