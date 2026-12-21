import Foundation

/// Runs async sections one at a time, in the order they asked, even when they suspend: a refresh token must never be
/// submitted twice, so every API call goes through one of these, like the Android client's mutex.
@MainActor
final class AsyncMutex {
    private var locked = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    func withLock<T>(_ action: () async throws -> T) async throws -> T {
        await lock()
        defer { unlock() }
        return try await action()
    }

    private func lock() async {
        if !locked {
            locked = true
            return
        }
        await withCheckedContinuation { waiters.append($0) }
    }

    private func unlock() {
        if waiters.isEmpty {
            locked = false
        } else {
            // The lock passes straight to the next waiter, which never sees it free.
            waiters.removeFirst().resume()
        }
    }
}
