import XCTest
@testable import Plys

final class LanguageTests: XCTestCase {
    func testShortLanguageMapsBibliographicAndTerminologyCodes() {
        XCTAssertEqual(shortLanguage("fre"), "FR")
        XCTAssertEqual(shortLanguage("fra"), "FR")
        XCTAssertEqual(shortLanguage("eng"), "EN")
        XCTAssertEqual(shortLanguage("ger"), "DE")
        XCTAssertEqual(shortLanguage("fr-CA"), "FR-ca")
        XCTAssertEqual(shortLanguage("pt_BR"), "PT-br")
        XCTAssertNil(shortLanguage("und"))
        XCTAssertNil(shortLanguage("  "))
    }

    func testLanguageKeyDropsTheRegion() {
        XCTAssertEqual(languageKey("fre"), "fr")
        XCTAssertEqual(languageKey("fr-CA"), "fr")
        XCTAssertNil(languageKey(nil))
        XCTAssertEqual(originalLanguageKey("cn"), "zh")
        XCTAssertNil(originalLanguageKey("xx"))
    }

    func testLanguageNameIsCapitalizedInTheGivenLocale() {
        let french = Locale(identifier: "fr_FR")
        XCTAssertEqual(languageName("fre", locale: french), "Français")
        XCTAssertEqual(languageName("eng", locale: Locale(identifier: "en_US")), "English")
        XCTAssertNil(languageName("und", locale: french))
    }

    func testSortButtonNamesTheReversedOrder() {
        XCTAssertEqual(sortButtonLabel("Tri", "Durée", reversed: nil), "Tri : Durée")
        XCTAssertEqual(sortButtonLabel("Tri", "Durée", reversed: "inversé"), "Tri : Durée (inversé)")
        XCTAssertTrue(catalogSorts.contains("duration"))
    }

    func testTrackLabel() {
        let track = MediaTrack(index: 1, language: "fre", codec: "eac3", channels: 6)
        XCTAssertEqual(track.trackLabel(locale: Locale(identifier: "fr_FR")), "Français · EAC3 · 5.1")
        XCTAssertEqual(MediaTrack(index: 2, title: "VFF", codec: "ac3", channels: 2).trackLabel(), "VFF · AC3 · 2.0")
        XCTAssertEqual(MediaTrack(index: 3, codec: "hdmv_pgs_subtitle").trackLabel(), "? · HDMV_PGS_SUBTITLE")
    }

    func testDefaultSubtitleLanguage() {
        XCTAssertEqual(defaultSubtitleLanguage(locale: Locale(identifier: "pt_BR")), "pt-BR")
        XCTAssertEqual(defaultSubtitleLanguage(locale: Locale(identifier: "pt_AO")), "pt-PT")
        XCTAssertEqual(defaultSubtitleLanguage(locale: Locale(identifier: "fr_FR")), "fr")
        XCTAssertEqual(defaultSubtitleLanguage(locale: Locale(identifier: "is_IS")), "en")
    }
}

final class TrackRuleTests: XCTestCase {
    private func movie(resume: PlaybackSelection? = nil, position: Double = 0) -> ItemDetail {
        let version = Version(
            id: "v1",
            audio: [MediaTrack(index: 1, language: "eng", default: true), MediaTrack(index: 2, language: "fre")],
            subtitles: [MediaTrack(index: 3, language: "fre", forced: true), MediaTrack(index: 4, language: "fre"), MediaTrack(index: 5, language: "eng")]
        )
        return ItemDetail(id: "m", kind: "movie", title: "Movie", versions: [version], positionSeconds: position, resumeSelection: resume, originalLanguage: "en")
    }

    func testWithoutRulesTheInterfaceLanguageIsPickedAndNoSubtitles() {
        let selection = TrackPreferences().selection(movie(), ui: "fr")
        XCTAssertEqual(selection, PlaybackSelection(versionId: "v1", audioIndex: 2))
    }

    func testOriginalRuleBringsSubtitlesInTheInterfaceLanguageNotForced() {
        let rules = TrackPreferences(audio: ["en": originalRule])
        XCTAssertEqual(rules.selection(movie(), ui: "fr"), PlaybackSelection(versionId: "v1", audioIndex: 1, subtitleIndex: 4))
    }

    func testSubtitleRuleOff() {
        let rules = TrackPreferences(audio: ["en": originalRule], subtitles: ["en": offRule])
        XCTAssertEqual(rules.selection(movie(), ui: "fr"), PlaybackSelection(versionId: "v1", audioIndex: 1))
    }

    func testResumeSelectionWins() {
        let resume = PlaybackSelection(versionId: "v1", audioIndex: 1, subtitleIndex: 5)
        XCTAssertEqual(TrackPreferences().selection(movie(resume: resume, position: 30), ui: "fr"), resume)
    }

    func testLearnedRules() {
        let item = movie()
        let patch = learnedRules(item, previous: PlaybackSelection(versionId: "v1", audioIndex: 2), next: PlaybackSelection(versionId: "v1", audioIndex: 1, subtitleIndex: 4))
        XCTAssertEqual(patch?.audio["en"], .some("original"))
        XCTAssertEqual(patch?.subtitles["en"], .some("fr"))
        XCTAssertNil(learnedRules(item, previous: PlaybackSelection(versionId: "v1", audioIndex: 1), next: PlaybackSelection(versionId: "v1", audioIndex: 1)))
    }

    func testMergeForgetsNilRules() {
        let rules = TrackPreferences(audio: ["en": "fr", "ja": "original"]).merge(TrackRulesPatch(audio: ["en": nil, "ko": "original"]))
        XCTAssertEqual(rules.audio, ["ja": "original", "ko": "original"])
    }

    func testNormalizedDropsUnknownTracks() {
        let selection = PlaybackSelection(versionId: "missing", audioIndex: 9, subtitleIndex: 9, externalSubtitleId: "x").normalized(movie())
        XCTAssertEqual(selection, PlaybackSelection(versionId: "v1", audioIndex: 1))
    }
}

final class BandwidthTests: XCTestCase {
    func testLimitFor() {
        XCTAssertEqual(limitFor(10_000_000), 7_500_000)
        XCTAssertEqual(limitFor(100_000), 500_000)
        XCTAssertEqual(limitFor(100_000_000), 0)
    }

    func testLimitAfterStall() {
        XCTAssertEqual(limitAfterStall(estimate: 4_000_000, streamBitrate: 8_000_000, currentLimit: 0), 3_000_000)
        XCTAssertNil(limitAfterStall(estimate: 9_000_000, streamBitrate: 8_000_000, currentLimit: 0))
        XCTAssertNil(limitAfterStall(estimate: 4_000_000, streamBitrate: 8_000_000, currentLimit: 2_000_000))
    }

    func testAutoStartLimitFollowsTheEstimate() {
        XCTAssertEqual(autoStartLimit(AutoBandwidth()), 0)
        XCTAssertEqual(autoStartLimit(AutoBandwidth(estimate: 0, limit: 3_000_000)), 3_000_000)
        XCTAssertEqual(autoStartLimit(AutoBandwidth(estimate: 8_000_000, limit: 3_000_000)), 6_000_000)
        XCTAssertEqual(maxBitrateFor(8_000_000, state: AutoBandwidth(estimate: 1, limit: 1)), 8_000_000)
    }

    func testMeterTrustsTheLowerAverage() {
        var meter = BandwidthMeter()
        meter.add(bitsPerSecond: 10_000_000)
        XCTAssertEqual(meter.estimate, 0)
        meter.add(bitsPerSecond: 2_000_000)
        XCTAssertEqual(meter.estimate, 6_000_000)
    }

    func testStoredChoice() {
        XCTAssertNil(bandwidthChoice("auto"))
        XCTAssertNil(bandwidthChoice("123"))
        XCTAssertEqual(bandwidthChoice("8000000"), 8_000_000)
        XCTAssertEqual(bandwidthChoice("0"), 0)
    }
}

final class SubtitleCueTests: XCTestCase {
    func testParsesCuesAndStripsMarkup() {
        let cues = SubtitleCues.parse("""
        WEBVTT

        1
        00:00:01.000 --> 00:00:02.500 align:center
        <i>Hello</i> &amp; welcome

        00:01:00.000 --> 00:01:02.000
        Line one
        Line two
        """)
        XCTAssertEqual(cues.count, 2)
        XCTAssertEqual(cues.at(1.5), ["Hello & welcome"])
        XCTAssertEqual(cues.at(2.6), [])
        XCTAssertEqual(cues.at(61), ["Line one\nLine two"])
        XCTAssertEqual(cues.at(0), [])
    }

    func testOverlappingCuesShowTogether() {
        let cues = SubtitleCues(cues: [SubtitleCue(start: 0, end: 10, text: "a"), SubtitleCue(start: 2, end: 4, text: "b")])
        XCTAssertEqual(cues.at(3), ["a", "b"])
        XCTAssertEqual(cues.at(5), ["a"])
    }

    func testTimestamps() {
        XCTAssertEqual(SubtitleCues.timestamp("01:02:03.500"), 3723.5)
        XCTAssertEqual(SubtitleCues.timestamp("02:03.250"), 123.25)
        XCTAssertNil(SubtitleCues.timestamp("bad"))
    }
}

final class FormattingTests: XCTestCase {
    func testClockAndDurations() {
        XCTAssertEqual(clock(0), "0:00")
        XCTAssertEqual(clock(125), "2:05")
        XCTAssertEqual(clock(3723), "1:02:03")
        XCTAssertEqual(durationLabel(42 * 60), "42 min")
        XCTAssertEqual(durationLabel(65 * 60), "1 h 05")
        XCTAssertEqual(episodeCode(season: 1, episode: 4), "S1 · E4")
        XCTAssertEqual(episodeCode(season: nil, episode: 4), "E4")
        XCTAssertNil(episodeCode(season: 1, episode: nil))
    }

    func testBitrates() {
        let locale = Locale(identifier: "en_US")
        XCTAssertEqual(formatBitrate(8_500_000, locale: locale), "8.5 Mb/s")
        XCTAssertEqual(formatBitrate(12_000_000, locale: locale), "12 Mb/s")
        XCTAssertEqual(formatBitrate(850_000, locale: locale), "850 kb/s")
    }

    func testCatalogColumns() {
        XCTAssertEqual(catalogColumns(width: 390), 3)
        XCTAssertEqual(catalogColumns(width: 200), 2)
        XCTAssertEqual(catalogColumns(width: 5000), 10)
    }

    func testPlaybackPositions() {
        XCTAssertEqual(sourcePosition(start: 100, streamPosition: 5, duration: 0), 105)
        XCTAssertEqual(sourcePosition(start: 100, streamPosition: 50, duration: 120), 120)
        XCTAssertEqual(seekPosition(10, delta: -20, duration: 100), 0)
        XCTAssertEqual(seekPosition(95, delta: 10, duration: 100), 99)
    }

    func testRecoveryAllowsThreeFailuresPerMinute() {
        var recovery = PlaybackRecovery()
        let now = Date()
        XCTAssertTrue(recovery.allow(now))
        XCTAssertTrue(recovery.allow(now))
        XCTAssertTrue(recovery.allow(now))
        XCTAssertFalse(recovery.allow(now))
        XCTAssertTrue(recovery.allow(now.addingTimeInterval(61)))
    }
}

final class FilterTests: XCTestCase {
    func testCountAndValidity() {
        var filters = CatalogFilters(genres: [1], yearMin: 1990, resolution: "1080p")
        XCTAssertEqual(filters.count, 3)
        XCTAssertTrue(filters.valid)
        filters.excludeGenres = [1]
        XCTAssertFalse(filters.valid)
        XCTAssertFalse(CatalogFilters(yearMin: 2000, yearMax: 1990).valid)
        XCTAssertFalse(CatalogFilters(languages: ["fra"]).valid)
        XCTAssertFalse(CatalogFilters(audio: "dolby").valid)
    }

    func testEncodingLeavesOutUnsetCriteria() throws {
        let json = String(decoding: try JSONEncoder().encode(CatalogFilters(actors: [42], votesMin: 100)), as: UTF8.self)
        XCTAssertTrue(json.contains("\"actors\":[42]"))
        XCTAssertTrue(json.contains("\"votesMin\":100"))
        XCTAssertFalse(json.contains("genres"))
        XCTAssertFalse(json.contains("yearMin"))
    }

    func testOneValuePerCategory() {
        let filters = withFilterSelection(CatalogFilters(), "genres", ["12", "14"])
        XCTAssertEqual(filters.genres, [12])
        XCTAssertEqual(filterSelection(withFilterSelection(filters, "languages", ["fr"]), "languages"), ["fr"])
    }

    func testSearchFilterOptionsIgnoresAccentsAndKeepsSelectedFirst() {
        let options = [FilterOption(id: "1", label: "Comédie"), FilterOption(id: "2", label: "Drame"), FilterOption(id: "3", label: "Action")]
        XCTAssertEqual(searchFilterOptions(options, query: "come", selected: []).map(\.id), ["1"])
        XCTAssertEqual(searchFilterOptions(options, query: "", selected: ["3"]).map(\.id), ["3", "1", "2"])
        XCTAssertEqual(namedFilterOptions([FilterOption(id: "", label: "x"), FilterOption(id: "XK", label: " ")]), [FilterOption(id: "XK", label: "XK")])
    }

    func testPersonCatalogQuery() {
        XCTAssertEqual(personCatalogQuery(itemKind: "episode", category: "actors", personId: 7), CatalogQuery(kind: .series, filters: CatalogFilters(actors: [7])))
        XCTAssertEqual(personCatalogQuery(itemKind: "movie", category: "creators", personId: 7), CatalogQuery(kind: .movies, filters: CatalogFilters(creators: [7])))
    }
}

final class ServerAddressTests: XCTestCase {
    func testHttpsIsTheDefault() {
        XCTAssertEqual(ServerAddress.from(""), ServerAddress(scheme: .https, address: ""))
        XCTAssertEqual(ServerAddress().edit(" plys.example.org ").url, "https://plys.example.org")
        XCTAssertEqual(ServerAddress(scheme: .http, address: "  ").url, "")
    }

    func testPickedSchemeIsPrefixed() {
        XCTAssertEqual(ServerAddress(scheme: .http).edit("192.168.1.10:8080").url, "http://192.168.1.10:8080")
    }

    func testTypedSchemeMovesToThePicker() {
        XCTAssertEqual(ServerAddress().edit("http://nas.local:8080"), ServerAddress(scheme: .http, address: "nas.local:8080"))
        XCTAssertEqual(ServerAddress(scheme: .http).edit("HTTPS://plys.example.org"), ServerAddress(scheme: .https, address: "plys.example.org"))
        XCTAssertEqual(ServerAddress().edit("http:/"), ServerAddress(scheme: .https, address: "http:/"))
    }

    func testSavedServerIsSplit() {
        XCTAssertEqual(ServerAddress.from("http://nas.local:8080/"), ServerAddress(scheme: .http, address: "nas.local:8080"))
        XCTAssertEqual(ServerAddress.from("https://plys.example.org/").url, "https://plys.example.org")
    }
}

final class SubtitleStyleTests: XCTestCase {
    private func defaults(_ values: [String: String]) -> UserDefaults {
        let suite = "SubtitleStyleTests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite)!
        defaults.removePersistentDomain(forName: suite)
        values.forEach { defaults.set($1, forKey: $0) }
        return defaults
    }

    func testStoredStyleIsReadBack() {
        let stored = defaults(["subtitle_size": "xlarge", "subtitle_weight": "bold", "subtitle_background": "outline-thick"])
        XCTAssertEqual(SubtitleStyle.read(stored), SubtitleStyle(size: .xlarge, weight: .bold, background: .outlineThick))
    }

    func testOlderStylesKeepExtraBoldAndTheirBackground() {
        // Before the weights and the outline thicknesses: the outline becomes the thin one, the box stays.
        XCTAssertEqual(SubtitleStyle.read(defaults(["subtitle_size": "large", "subtitle_background": "outline"])),
                       SubtitleStyle(size: .large, weight: .extrabold, background: .outlineThin))
        XCTAssertEqual(SubtitleStyle.read(defaults(["subtitle_background": "box"])), SubtitleStyle(background: .box))
    }

    func testMissingOrUnknownValuesFallBackToTheDefault() {
        XCTAssertEqual(SubtitleStyle(), SubtitleStyle(size: .medium, weight: .extrabold, background: .outlineThin))
        XCTAssertEqual(SubtitleStyle.read(defaults([:])), SubtitleStyle())
        XCTAssertEqual(SubtitleStyle.read(defaults(["subtitle_size": "huge", "subtitle_weight": "black", "subtitle_background": "blur"])), SubtitleStyle())
    }

    func testSavedStyleIsReadBack() {
        let stored = defaults([:])
        let style = SubtitleStyle(size: .small, weight: .semibold, background: .outlineMedium)
        style.save(stored)
        XCTAssertEqual(stored.string(forKey: "subtitle_background"), "outline-medium")
        XCTAssertEqual(SubtitleStyle.read(stored), style)
    }

    func testKeysAndOutlinesMatchTheOtherClients() {
        XCTAssertEqual(SubtitleBackground.allCases.map(\.rawValue), ["box", "outline-thin", "outline-medium", "outline-thick"])
        XCTAssertEqual(SubtitleWeight.allCases.map(\.rawValue), ["regular", "semibold", "bold", "extrabold"])
        XCTAssertEqual(SubtitleBackground.allCases.map(\.outline), [0, 0.035, 0.06, 0.09])
    }
}
