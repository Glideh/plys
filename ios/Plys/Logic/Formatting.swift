import Foundation

/// A localized text of the app; keys are the Android apps' string names.
func L(_ key: String) -> String {
    NSLocalizedString(key, comment: "")
}

/// A localized text with its arguments; plurals come from Localizable.stringsdict.
func L(_ key: String, _ arguments: CVarArg...) -> String {
    String(format: NSLocalizedString(key, comment: ""), locale: Locale.current, arguments: arguments)
}

/// "S1 · E4", or nil outside series.
func episodeCode(season: Int?, episode: Int?) -> String? {
    if let season, let episode { return "S\(season) · E\(episode)" }
    if let episode { return "E\(episode)" }
    return nil
}

/// A duration for people, e.g. "1 h 05" or "42 min".
func durationLabel(_ seconds: Double) -> String {
    let minutes = max(1, Int((seconds / 60).rounded()))
    return minutes >= 60 ? "\(minutes / 60) h \(String(format: "%02d", minutes % 60))" : "\(minutes) min"
}

/// "1:02:03" or "2:03".
func clock(_ seconds: Double) -> String {
    let value = max(0, Int(seconds.isFinite ? seconds : 0))
    return value >= 3600 ? String(format: "%d:%02d:%02d", value / 3600, value / 60 % 60, value % 60)
        : String(format: "%d:%02d", value / 60, value % 60)
}

/// "8.5 Mb/s", "850 kb/s".
func formatBitrate(_ bps: Int64, locale: Locale = .current) -> String {
    let formatter = NumberFormatter()
    formatter.locale = locale
    formatter.numberStyle = .decimal
    if bps >= 1_000_000 {
        let mbps = Double(bps) / 1_000_000
        formatter.maximumFractionDigits = mbps < 10 ? 1 : 0
        return "\(formatter.string(from: NSNumber(value: mbps)) ?? "\(mbps)") Mb/s"
    }
    formatter.maximumFractionDigits = 0
    return "\(formatter.string(from: NSNumber(value: Double(bps) / 1000)) ?? "\(bps / 1000)") kb/s"
}

func formatFileSize(_ bytes: Int64) -> String {
    ByteCountFormatter.string(fromByteCount: bytes, countStyle: .file)
}

func formatRating(_ rating: Double) -> String {
    String(format: "%.1f", locale: Locale.current, min(max(rating, 0), 10))
}

/// Resolution and formats of the version that will play, e.g. "1080p · HDR · HEVC · EAC3 5.1".
func versionSummary(_ item: ItemDetail, selection: PlaybackSelection) -> String {
    let chosen = selection.normalized(item)
    guard let version = chosen.version(item) else { return "" }
    let audio = version.audio.first { $0.index == chosen.audioIndex }
    let audioLabel = audio.map { [$0.codec.isEmpty ? nil : $0.codec.uppercased(), channelLayout($0.channels)].compactMap { $0 }.joined(separator: " ") }
    return [
        version.resolution.isEmpty ? nil : version.resolution, version.hdr ? "HDR" : nil,
        version.videoCodec.isEmpty ? nil : version.videoCodec.uppercased(), audioLabel?.isEmpty == false ? audioLabel : nil,
    ].compactMap { $0 }.joined(separator: " · ")
}

/// Says that some servers were left out of an aggregated answer, naming them when the server reports their names.
func partialResults(_ count: Int, names: [String]) -> String {
    names.isEmpty ? L("partial_results", count) : L("partial_results_named", names.joined(separator: ", "))
}

/// Seasons and episodes without metadata have no title: show their number instead.
func detailTitle(_ item: ItemDetail) -> String {
    if !item.title.trimmingCharacters(in: .whitespaces).isEmpty { return item.title }
    if item.kind == "season", let season = item.seasonNumber { return L("season", season) }
    if item.kind == "episode", let episode = item.episodeNumber { return L("episode", episode) }
    return ""
}

func childLabel(_ child: ChildItem) -> String {
    let label: String
    switch child.kind {
    case "season": label = L("season", child.seasonNumber ?? 0)
    case "episode": label = L("episode", child.episodeNumber ?? 0)
    default: label = ""
    }
    var parts: [String] = []
    for part in [label, child.title] where !part.trimmingCharacters(in: .whitespaces).isEmpty && !parts.contains(part) { parts.append(part) }
    return parts.joined(separator: " · ")
}

func kindLabel(_ kind: CatalogKind) -> String {
    switch kind {
    case .movies: return L("movies")
    case .series: return L("series")
    case .other: return L("other")
    }
}

func kindSymbol(_ kind: CatalogKind) -> String {
    switch kind {
    case .movies: return "film"
    case .series: return "tv"
    case .other: return "play.rectangle.on.rectangle"
    }
}

func recentLabel(_ kind: CatalogKind) -> String {
    switch kind {
    case .movies: return L("recent_movies")
    case .series: return L("recent_series")
    case .other: return L("recent_other")
    }
}

func sortLabel(_ sort: String) -> String {
    switch sort {
    case "year": return L("sort_year")
    case "added": return L("sort_added")
    case "rating": return L("sort_rating")
    case "imdbRating": return L("sort_imdb_rating")
    case "watched": return L("sort_watched")
    case "duration": return L("sort_duration")
    default: return L("sort_title")
    }
}

let catalogSorts = ["title", "year", "added", "rating", "imdbRating", "watched", "duration"]

/// "Sort : Duration", followed by `reversed` in parentheses when the order is reversed.
func sortButtonLabel(_ sort: String, _ value: String, reversed: String?) -> String {
    "\(sort) : \(value)" + (reversed.map { " (\($0))" } ?? "")
}

func errorMessage(_ error: Error) -> String {
    guard let error = error as? ClientError else { return L("error_network") }
    switch error.failure {
    case .url: return L("error_url")
    case .network: return L("error_network")
    case .credentials: return L("error_credentials")
    case .session: return L("error_session")
    case .setup: return L("error_setup")
    case .busy: return L("error_busy")
    case .rateLimited: return L("error_rate_limited")
    case .notFound: return L("error_not_found")
    case .homeUnavailable: return L("error_home_unavailable")
    case .subtitles: return L("error_subtitles")
    case .subtitlesQuota: return L("error_subtitles_quota")
    case .subtitlesOnline: return L("error_subtitles_online")
    case .storage: return L("error_storage")
    case .response: return L("error_response")
    case .server: return L("error_server", error.status)
    }
}

/// Columns of the catalog grid for a screen [width] points wide: as many cards of at least 100 points as fit, two at
/// least, with a 16-point gutter on each side and 10 points between cards.
func catalogColumns(width: Double) -> Int {
    let columns = Int((width - 32 + 10) / (100 + 10))
    return min(max(columns, 2), 10)
}
