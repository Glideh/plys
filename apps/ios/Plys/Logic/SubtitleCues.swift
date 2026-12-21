import Foundation

/// One WebVTT cue: its text with the markup removed, shown from [start] to [end] seconds of the stream's clock.
struct SubtitleCue: Equatable {
    var start: Double
    var end: Double
    var text: String
}

/// The cues of a session's WebVTT subtitle, shown by the player itself: a subtitle that the server is still writing
/// is fetched again and replaced while it plays, as the web player does.
struct SubtitleCues: Equatable {
    let cues: [SubtitleCue]

    static let empty = SubtitleCues(cues: [])

    init(cues: [SubtitleCue]) {
        self.cues = cues.sorted { $0.start < $1.start }
    }

    var count: Int { cues.count }

    /// The texts on screen at [position], in the stream's clock; empty between cues. Cues that overlap all show,
    /// the one started first on top.
    func at(_ position: Double) -> [String] {
        var low = 0
        var high = cues.count - 1
        var found = -1
        while low <= high {
            let mid = (low + high) / 2
            if cues[mid].start <= position { found = mid; low = mid + 1 } else { high = mid - 1 }
        }
        guard found >= 0 else { return [] }
        var shown: [String] = []
        // Events may overlap in a file written by hand: look back a few cues for one still running.
        for index in stride(from: found, through: max(0, found - 8), by: -1) where position < cues[index].end {
            shown.insert(cues[index].text, at: 0)
        }
        return shown
    }

    /// Parses a WebVTT file; malformed cues are skipped.
    static func parse(_ vtt: String) -> SubtitleCues {
        let lines = vtt.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
            .split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
        var cues: [SubtitleCue] = []
        var index = 0
        while index < lines.count {
            let line = lines[index]
            guard line.contains("-->") else { index += 1; continue }
            let parts = line.components(separatedBy: "-->")
            let endField = parts.count > 1 ? parts[1].trimmingCharacters(in: .whitespaces).split(separator: " ").first.map(String.init) : nil
            guard let start = timestamp(parts[0]), let endField, let end = timestamp(endField) else { index += 1; continue }
            var text: [String] = []
            index += 1
            while index < lines.count, !lines[index].trimmingCharacters(in: .whitespaces).isEmpty {
                text.append(lines[index])
                index += 1
            }
            let clean = stripMarkup(text.joined(separator: "\n"))
            if !clean.isEmpty && end > start { cues.append(SubtitleCue(start: start, end: end, text: clean)) }
        }
        return SubtitleCues(cues: cues)
    }

    /// "01:02:03.456" or "02:03.456" in seconds.
    static func timestamp(_ value: String) -> Double? {
        let fields = value.trimmingCharacters(in: .whitespaces).split(separator: ":")
        guard (2...3).contains(fields.count) else { return nil }
        var seconds = 0.0
        for field in fields.dropLast() {
            guard let number = Int(field) else { return nil }
            seconds = seconds * 60 + Double(number)
        }
        guard let last = Double(fields.last!.replacingOccurrences(of: ",", with: ".")) else { return nil }
        return seconds * 60 + last
    }

    private static func stripMarkup(_ text: String) -> String {
        var result = text.replacingOccurrences(of: "<[^>]*>", with: "", options: .regularExpression)
        for (entity, character) in [("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"), ("&nbsp;", "\u{00A0}"), ("&lrm;", ""), ("&rlm;", "")] {
            result = result.replacingOccurrences(of: entity, with: character)
        }
        return result.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}
