import Foundation
import Security

/// Keeps the refresh token in the Keychain, readable only on this device once it was unlocked after a restart, and the
/// server address in the user defaults, where the sign-in form reads it back.
@MainActor
final class KeychainSessionStore: SessionStore {
    private let defaults: UserDefaults
    private let service = "fr.plys.mobile.session"
    private let account = "refresh"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    var server: String { defaults.string(forKey: "server") ?? "" }

    func read() throws -> StoredSession? {
        // The token belongs to the server it was issued by: one saved for another address is never sent, and without
        // any the Keychain is not read.
        guard let stored = defaults.string(forKey: "tokenServer"), stored == server else { return nil }
        var query = baseQuery()
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = result as? Data, let token = String(data: data, encoding: .utf8) else {
            throw ClientError(failure: .storage)
        }
        return StoredSession(server: server, refreshToken: token)
    }

    func save(_ session: StoredSession) throws {
        let data = Data(session.refreshToken.utf8)
        let update: [String: Any] = [kSecValueData as String: data]
        var status = SecItemUpdate(baseQuery() as CFDictionary, update as CFDictionary)
        if status == errSecItemNotFound {
            var add = baseQuery()
            add[kSecValueData as String] = data
            add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            status = SecItemAdd(add as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw ClientError(failure: .storage) }
        defaults.set(session.server, forKey: "server")
        defaults.set(session.server, forKey: "tokenServer")
    }

    func clear() throws {
        let status = SecItemDelete(baseQuery() as CFDictionary)
        defaults.removeObject(forKey: "tokenServer")
        guard status == errSecSuccess || status == errSecItemNotFound else { throw ClientError(failure: .storage) }
    }

    private func baseQuery() -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account]
    }
}

/// Keeps the session in memory only, for the tests and the previews.
@MainActor
final class MemorySessionStore: SessionStore {
    private var stored: StoredSession?
    private(set) var server = ""

    func read() throws -> StoredSession? { stored }

    func save(_ session: StoredSession) throws {
        stored = session
        server = session.server
    }

    func clear() throws { stored = nil }
}
