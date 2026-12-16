import Foundation

/// Filter categories picked from a list the server gives, one value each, as on the Android apps.
let filterCategories = ["genres", "excludeGenres", "actors", "creators", "languages", "countries"]
/// Technical filters picked from a fixed list.
let filterChoices = ["resolution", "audio"]
let numericFilterKeys = ["yearMin", "yearMax", "votesMin", "runtimeMin", "runtimeMax"]

func choiceValue(_ filters: CatalogFilters, _ key: String) -> String? {
    key == "resolution" ? filters.resolution : filters.audio
}

func withChoice(_ filters: CatalogFilters, _ key: String, _ value: String?) -> CatalogFilters {
    var result = filters
    if key == "resolution" { result.resolution = value } else { result.audio = value }
    return result
}

func filterSelection(_ filters: CatalogFilters, _ key: String) -> [String] {
    switch key {
    case "genres": return filters.genres.map(String.init)
    case "excludeGenres": return filters.excludeGenres.map(String.init)
    case "actors": return filters.actors.map(String.init)
    case "creators": return filters.creators.map(String.init)
    case "languages": return filters.languages
    case "countries": return filters.countries
    default: return []
    }
}

/// [filters] with [values] for the category [key]; the apps keep one value per category.
func withFilterSelection(_ filters: CatalogFilters, _ key: String, _ values: [String]) -> CatalogFilters {
    var result = filters
    let first = Array(values.prefix(1))
    let ids = first.compactMap { Int($0) }
    switch key {
    case "genres": result.genres = ids
    case "excludeGenres": result.excludeGenres = ids
    case "actors": result.actors = ids
    case "creators": result.creators = ids
    case "languages": result.languages = first
    case "countries": result.countries = first
    default: break
    }
    return result
}

func numericValue(_ filters: CatalogFilters, _ key: String) -> Int? {
    switch key {
    case "yearMin": return filters.yearMin
    case "yearMax": return filters.yearMax
    case "votesMin": return filters.votesMin
    case "runtimeMin": return filters.runtimeMin
    case "runtimeMax": return filters.runtimeMax
    default: return nil
    }
}

func withNumber(_ filters: CatalogFilters, _ key: String, _ value: Int?) -> CatalogFilters {
    var result = filters
    switch key {
    case "yearMin": result.yearMin = value
    case "yearMax": result.yearMax = value
    case "votesMin": result.votesMin = value
    case "runtimeMin": result.runtimeMin = value
    case "runtimeMax": result.runtimeMax = value
    default: break
    }
    return result
}

func filterLabel(_ key: String, _ kind: CatalogKind) -> String {
    switch key {
    case "genres": return L("filter_genres")
    case "excludeGenres": return L("filter_excluded_genres")
    case "actors": return L("filter_actors")
    case "creators": return L(kind == .movies ? "filter_directors" : "filter_creators")
    case "languages": return L("filter_languages")
    case "countries": return L(kind == .movies ? "filter_countries" : "filter_origins")
    case "yearMin": return L("filter_year_min")
    case "yearMax": return L("filter_year_max")
    case "votesMin": return L("filter_votes")
    case "runtimeMin": return L("filter_runtime_min")
    case "resolution": return L("filter_resolution")
    case "audio": return L("filter_audio")
    default: return L("filter_runtime_max")
    }
}

func choiceLabel(_ key: String, _ value: String) -> String {
    if key == "resolution" {
        switch value {
        case "2160p": return L("resolution_2160p")
        case "1080p": return L("resolution_1080p")
        case "720p": return L("resolution_720p")
        default: return value
        }
    }
    switch value {
    case "atmos": return "Dolby Atmos"
    case "truehd": return "Dolby TrueHD"
    case "eac3": return "Dolby Digital Plus"
    case "ac3": return "Dolby Digital"
    case "dtsHdMa": return "DTS-HD Master Audio"
    case "dts": return L("audio_dts_all")
    case "pcm": return L("audio_pcm")
    case "opus": return "Opus"
    default: return value.uppercased()
    }
}
