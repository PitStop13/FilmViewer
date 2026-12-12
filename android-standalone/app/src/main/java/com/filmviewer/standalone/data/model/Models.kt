package com.filmviewer.standalone.data.model

data class Profile(
    val id: Long,
    val name: String,
    val avatarColor: String,
    val isAdmin: Boolean,
    val theme: String = "default",
    val parentalControl: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class TitleSummary(
    val id: Long,
    val slug: String,
    val name: String,
    val type: String, // "movie" or "tv"
    val score: String = "",
    val year: String = "",
    val quality: String = "",
    val age: Int? = null,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val coverUrl: String = "",
    val plot: String = "",
    val genres: List<String> = emptyList(),
    val lastAirDate: String = "",
    val seasonsCount: Int = 0
) {
    val isTv: Boolean get() = type == "tv" || type == "series"
    val displayImage: String get() = posterUrl.ifBlank { coverUrl.ifBlank { backdropUrl } }
    val heroImage: String get() = backdropUrl.ifBlank { coverUrl.ifBlank { posterUrl } }
}

data class Shelf(
    val key: String,
    val label: String,
    val items: List<TitleSummary>
)

data class HomeData(
    val domain: String,
    val featured: TitleSummary?,
    val shelves: List<Shelf>
)

data class SearchResult(
    val items: List<TitleSummary>,
    val currentPage: Int,
    val lastPage: Int,
    val total: Int
)

data class SeasonInfo(
    val id: Long,
    val number: Int,
    val name: String,
    val episodesCount: Int
)

data class EpisodeInfo(
    val id: Long,
    val number: Int,
    val season: Int,
    val name: String,
    val plot: String = "",
    val durationMin: Int = 0,
    val coverUrl: String = "",
    val positionSec: Long = 0L,
    val durationSec: Long = 0L
) {
    val progressRatio: Float
        get() = if (durationSec > 0L) (positionSec.toFloat() / durationSec.toFloat()).coerceIn(0f, 1f) else 0f
}

data class TitleDetail(
    val id: Long,
    val slug: String,
    val name: String,
    val originalName: String = "",
    val type: String,
    val plot: String = "",
    val score: String = "",
    val runtimeMin: Int? = null,
    val year: String = "",
    val quality: String = "",
    val age: Int? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val trailerUrl: String? = null,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val logoUrl: String = "",
    val seasons: List<SeasonInfo> = emptyList(),
    val related: List<TitleSummary> = emptyList()
) {
    val isTv: Boolean get() = type == "tv" || type == "series"
}

data class ContinueItem(
    val profileId: Long,
    val titleId: Long,
    val slug: String,
    val titleName: String,
    val mediaType: String,
    val episodeId: Long = 0L,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeName: String = "",
    val posterUrl: String = "",
    val positionSec: Long = 0L,
    val durationSec: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progressRatio: Float
        get() = if (durationSec > 0L) (positionSec.toFloat() / durationSec.toFloat()).coerceIn(0f, 1f) else 0f
}

data class SeriesWatch(
    val profileId: Long,
    val titleId: Long,
    val slug: String,
    val name: String,
    val posterUrl: String = "",
    val lastSeason: Int = 0,
    val lastEpisode: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

data class AppNotification(
    val id: Long,
    val profileId: Long,
    val titleId: Long,
    val slug: String,
    val titleName: String,
    val message: String,
    val isRead: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

data class ResolvedStream(
    val playlistUrl: String,
    val referer: String,
    val userAgent: String,
    val titleId: Long,
    val slug: String,
    val titleName: String,
    val mediaType: String,
    val episodeId: Long = 0L,
    val season: Int = 0,
    val episode: Int = 0,
    val episodeName: String = "",
    val posterUrl: String = "",
    val nextEpisodeId: Long? = null,
    val nextSeason: Int? = null,
    val nextEpisodeNumber: Int? = null,
    val nextEpisodeName: String? = null
)

data class DomainVerificationResult(
    val ok: Boolean,
    val domain: String,
    val version: String = "",
    val error: String = ""
)
