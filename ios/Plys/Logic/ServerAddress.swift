import Foundation

/// The scheme picked beside the server address on the sign-in screen, so that it is not typed.
enum Scheme: String, CaseIterable {
    case https = "https://"
    case http = "http://"

    var prefix: String { rawValue }
    var toggled: Scheme { self == .https ? .http : .https }
}

/// A server address as the sign-in screen shows it: a scheme picker (HTTPS by default) and the rest of the URL.
struct ServerAddress: Equatable {
    var scheme: Scheme = .https
    var address: String = ""

    /// The URL to sign in to, or an empty string while no address is entered.
    var url: String {
        let trimmed = address.trimmingCharacters(in: .whitespaces)
        return trimmed.isEmpty ? "" : scheme.prefix + trimmed
    }

    /// The field changed to `value`: a scheme typed or pasted in it moves to the picker.
    func edit(_ value: String) -> ServerAddress { ServerAddress.parse(value, fallback: scheme, trimSlash: false) }

    /// Splits a saved server URL (`https://host/`) into the picker and the field.
    static func from(_ url: String) -> ServerAddress { parse(url, fallback: .https, trimSlash: true) }

    private static func parse(_ value: String, fallback: Scheme, trimSlash: Bool) -> ServerAddress {
        let trimmed = String(value.drop(while: \.isWhitespace))
        guard let scheme = Scheme.allCases.first(where: { trimmed.lowercased().hasPrefix($0.prefix) }) else {
            return ServerAddress(scheme: fallback, address: value)
        }
        var rest = String(trimmed.dropFirst(scheme.prefix.count))
        if trimSlash {
            rest = rest.trimmingCharacters(in: .whitespaces)
            if rest.hasSuffix("/") { rest.removeLast() }
        }
        return ServerAddress(scheme: scheme, address: rest)
    }
}
