import Foundation

enum MediaKind: String, CaseIterable, Hashable, Codable {
    case movie
    case series
    case anime

    var title: String {
        switch self {
        case .movie: return "الأفلام"
        case .series: return "المسلسلات"
        case .anime: return "الأنمي"
        }
    }

    var gatewayType: String {
        switch self {
        case .movie: return "movie"
        case .series: return "series"
        case .anime: return "anime"
        }
    }

    var isEpisodic: Bool { self != .movie }
}

struct MediaItem: Identifiable, Hashable, Codable {
    let id: String
    var tmdbId: Int
    var aniListId: Int
    var imdbId: String
    var kind: MediaKind
    var title: String
    var originalTitle: String
    var alternativeTitles: [String]
    var overview: String
    var posterURL: String
    var backdropURL: String
    var year: String
    var rating: String
    var episodeCount: Int
    var isMovieFormat: Bool
    var isUpcoming: Bool
    var releaseDate: String = ""
    var originalLanguage: String = ""

    init(
        id: String,
        tmdbId: Int = 0,
        aniListId: Int = 0,
        imdbId: String = "",
        kind: MediaKind,
        title: String,
        originalTitle: String = "",
        alternativeTitles: [String] = [],
        overview: String = "",
        posterURL: String = "",
        backdropURL: String = "",
        year: String = "",
        rating: String = "",
        episodeCount: Int = 0,
        isMovieFormat: Bool = false,
        isUpcoming: Bool = false
    ) {
        self.id = id
        self.tmdbId = tmdbId
        self.aniListId = aniListId
        self.imdbId = imdbId
        self.kind = kind
        self.title = title
        self.originalTitle = originalTitle
        self.alternativeTitles = alternativeTitles
        self.overview = overview
        self.posterURL = posterURL
        self.backdropURL = backdropURL
        self.year = year
        self.rating = rating
        self.episodeCount = episodeCount
        self.isMovieFormat = isMovieFormat
        self.isUpcoming = isUpcoming
    }
}

struct MediaBrowseSection: Identifiable {
    let id: String
    let title: String
    let items: [MediaItem]
}

struct MediaEpisode: Identifiable, Hashable {
    let id: String
    let number: Int
    let seasonNumber: Int
    let title: String
    let overview: String
    let stillURL: String
    let airDate: String
    let isLocked: Bool
    let aniListId: Int
    let aniListEpisode: Int

    init(
        id: String,
        number: Int,
        seasonNumber: Int,
        title: String,
        overview: String = "",
        stillURL: String = "",
        airDate: String = "",
        isLocked: Bool = false,
        aniListId: Int = 0,
        aniListEpisode: Int = 0
    ) {
        self.id = id
        self.number = number
        self.seasonNumber = seasonNumber
        self.title = title
        self.overview = overview
        self.stillURL = stillURL
        self.airDate = airDate
        self.isLocked = isLocked
        self.aniListId = aniListId
        self.aniListEpisode = aniListEpisode
    }
}

struct MediaSeason: Identifiable, Hashable {
    let number: Int
    let title: String
    let aniListId: Int
    let episodes: [MediaEpisode]
    var id: Int { number }
}

struct MediaPlaybackRequest: Identifiable {
    let id = UUID()
    let item: MediaItem
    let season: Int?
    let episode: MediaEpisode?
}

struct MediaPlaybackResult {
    let servers: [PlayerServer]
    let subtitles: [PlayerSubtitleTrack]
    let diagnostics: [String]
}
