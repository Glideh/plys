import Foundation

/// ISO 639-2 bibliographic codes, as ffprobe reports them, to their ISO 639-1 code; terminology codes ("fra", "deu")
/// are resolved by Foundation.
private let bibliographicCodes: [String: String] = [
    "fre": "fr", "ger": "de", "chi": "zh", "dut": "nl", "gre": "el", "cze": "cs", "per": "fa", "rum": "ro", "slo": "sk",
    "alb": "sq", "arm": "hy", "baq": "eu", "bur": "my", "geo": "ka", "ice": "is", "mac": "mk", "mao": "mi", "may": "ms",
    "tib": "bo", "wel": "cy", "heb": "he",
]

private func alpha2(_ code: String) -> String {
    if let known = bibliographicCodes[code] { return known }
    return Locale.LanguageCode(code).identifier(.alpha2) ?? code
}

/// A track language as a short code: the ISO 639-1 language in upper case, followed by the region in lower case when
/// there is one ("fre" → "FR", "eng" → "EN", "fr-CA" → "FR-ca"). Codes without a two-letter equivalent are kept, in
/// upper case. Nil when the language is blank or undetermined ("und").
func shortLanguage(_ code: String) -> String? {
    let parts = code.trimmingCharacters(in: .whitespaces).split(whereSeparator: { $0 == "-" || $0 == "_" }).map(String.init).filter { !$0.isEmpty }
    guard let first = parts.first?.lowercased(), first != "und" else { return nil }
    let language = (first.count == 3 ? alpha2(first) : first).uppercased()
    guard parts.count > 1 else { return language }
    return "\(language)-\(parts[1].lowercased())"
}

/// A language code reduced to what two tracks in the same language share: the ISO 639-1 code when known, without
/// the region ("fre", "fra", "fr" and "fr-CA" all give "fr"). Nil when the language is blank or undetermined.
func languageKey(_ code: String?) -> String? {
    guard let code, let short = shortLanguage(code) else { return nil }
    return String(short.split(separator: "-").first ?? Substring(short)).lowercased()
}

/// The key of a TMDB original language: TMDB writes Cantonese "cn" where files tag Chinese tracks, and "xx" for titles
/// without speech.
func originalLanguageKey(_ code: String?) -> String? {
    switch languageKey(code) {
    case "cn": return "zh"
    case "xx": return nil
    case let key: return key
    }
}

/// The language of the interface, which the texts of the app follow.
func interfaceLanguage() -> String? {
    languageKey(Bundle.main.preferredLocalizations.first ?? Locale.current.language.languageCode?.identifier)
}

/// A track language named in [locale], capitalized ("fre" → "Français", "eng" → "English", "fr-CA" →
/// "Français (Canada)"). Codes the device does not know are kept as they are. Nil when blank or undetermined.
func languageName(_ code: String, locale: Locale = .current) -> String? {
    guard let tag = shortLanguage(code) else { return nil }
    let parts = tag.split(separator: "-")
    let identifier = parts.count > 1 ? "\(parts[0].lowercased())-\(parts[1].uppercased())" : tag.lowercased()
    guard let name = locale.localizedString(forIdentifier: identifier), !name.isEmpty,
          name.caseInsensitiveCompare(identifier) != .orderedSame, name.caseInsensitiveCompare(tag) != .orderedSame
    else { return code.trimmingCharacters(in: .whitespaces) }
    return name.prefix(1).uppercased(with: locale) + name.dropFirst()
}

/// Channel count as people read it.
func channelLayout(_ channels: Int) -> String? {
    switch channels {
    case 0: return nil
    case 1: return "Mono"
    case 2: return "2.0"
    case 6: return "5.1"
    case 8: return "7.1"
    default: return "\(channels) ch"
    }
}

extension MediaTrack {
    /// The track as the web names it: its language in full, in the language of the device, or else its title, then
    /// its formats ("Français · EAC3 · 5.1", "VFF · AC3 · 5.1", "? · HDMV_PGS_SUBTITLE").
    func trackLabel(locale: Locale = .current) -> String {
        let name = languageName(language, locale: locale) ?? (title.trimmingCharacters(in: .whitespaces).isEmpty ? "?" : title)
        return [name, codec.isEmpty ? nil : codec.uppercased(), channelLayout(channels)].compactMap { $0 }.joined(separator: " · ")
    }
}

/// Languages offered in the online subtitle search, as OpenSubtitles codes.
let subtitleLanguages = [
    "en", "fr", "es", "de", "it", "pt-PT", "pt-BR", "nl", "pl", "ru", "ar", "zh-CN", "zh-TW", "ja", "ko", "sv", "da",
    "no", "fi", "tr", "el", "he", "cs", "hu", "ro", "uk",
]

/// The OpenSubtitles language matching the device language, English when it is not offered.
func defaultSubtitleLanguage(locale: Locale = .current) -> String {
    let language = locale.language.languageCode?.identifier ?? "en"
    let region = locale.region?.identifier ?? ""
    let regional = "\(language)-\(region)"
    if subtitleLanguages.contains(regional) { return regional }
    if language == "pt" { return "pt-PT" }
    if language == "zh" { return "zh-CN" }
    if subtitleLanguages.contains(language) { return language }
    return "en"
}

func subtitleLanguageName(_ code: String, locale: Locale = .current) -> String {
    guard let name = locale.localizedString(forIdentifier: code), !name.isEmpty else { return code }
    return name.prefix(1).uppercased(with: locale) + name.dropFirst()
}

/// Maps the interface language to a filter locale the server understands.
func filterLocale(_ language: String?) -> String {
    switch language {
    case "fr": return "fr"
    case "pt": return "pt-BR"
    default: return "en"
    }
}
