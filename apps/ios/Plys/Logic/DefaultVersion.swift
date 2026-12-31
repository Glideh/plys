import Foundation

extension Version {
    /// Whether the server should send the picture as it is to a player announcing [caps]. A guess from what the page
    /// knows: the server decides when the playback starts, and converts the few files misjudged here (10-bit H.264,
    /// heights between two labels).
    func playsDirectly(_ caps: ClientCaps) -> Bool {
        let codec = videoCodec.replacingOccurrences(of: ".", with: "").lowercased()
        // "SD" has no height, and fits everywhere.
        let height = Int(resolution.replacingOccurrences(of: "p", with: "")) ?? 0
        return error == nil && caps.videoCodecs.contains(codec) && (!hdr || caps.hdr) && height <= caps.maxHeight
    }
}

extension ItemDetail {
    fileprivate var inProgress: Bool { positionSeconds > 0 && !watched }

    fileprivate func heaviest(_ usable: (Version) -> Bool) -> Version? {
        versions.filter { $0.error == nil && usable($0) }.reduce(nil) { best, version in
            if let best, best.size >= version.size { return best }
            return version
        }
    }

    /// The version a title opens with: the one being watched, otherwise the heaviest that plays [directly], without a
    /// video conversion, otherwise the heaviest.
    func defaultVersion(_ directly: (Version) -> Bool) -> Version? {
        if inProgress, let saved = versions.first(where: { $0.id == resumeSelection?.versionId && $0.error == nil }) { return saved }
        return heaviest(directly) ?? heaviest { _ in true }
    }
}

extension TrackPreferences {
    /// The tracks of the version a title opens with.
    func defaultSelection(_ item: ItemDetail, directly: (Version) -> Bool) -> PlaybackSelection {
        selection(item, versionId: item.defaultVersion(directly)?.id)
    }
}

/// The copy a title opens on, among those of every server, the opened one first: the one being watched, otherwise the
/// one with the heaviest version that plays [directly], on the user's own server before the others, otherwise the
/// heaviest in the same order. Nil when nothing can be played.
func defaultCopy(_ copies: [TitleCopy], localServerId: String?, directly: (Version) -> Bool) -> TitleCopy? {
    let readable = copies.filter { $0.item.playableVersion != nil }
    if let watching = readable.first(where: { $0.item.inProgress }) { return watching }
    func isOwn(_ copy: TitleCopy) -> Bool { copy.source == nil || copy.source?.serverId == localServerId }
    func best(own: Bool, _ usable: (Version) -> Bool) -> TitleCopy? {
        var found: (copy: TitleCopy, size: Int64)?
        for copy in readable where isOwn(copy) == own {
            guard let version = copy.item.heaviest(usable) else { continue }
            if let found, found.size >= version.size { continue }
            found = (copy, version.size)
        }
        return found?.copy
    }
    return best(own: true, directly) ?? best(own: false, directly) ?? best(own: true) { _ in true } ?? best(own: false) { _ in true }
}
