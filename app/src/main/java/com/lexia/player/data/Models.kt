package com.lexia.player.data

enum class ContentType { LIVE, MOVIE, SERIES }

data class Category(
    val id: String,
    val name: String,
    /** « Tous mes comptes » : la même catégorie chez chaque compte. */
    val origins: List<Origin> = emptyList(),
) {
    data class Origin(val account: String, val id: String)
}

/** Une chaîne, un film, une série ou un épisode. [url] est null pour une série dont il faut charger les épisodes. */
data class Content(
    val id: String,
    val name: String,
    val logo: String?,
    val categoryId: String,
    val type: ContentType,
    val url: String?,
    /** Épisode de podcast : lecteur adapté (±30 s, vitesse, pochette, marqué écouté). */
    val podcast: Boolean = false,
    /** Identifiant de la chaîne dans le guide (playlist M3U). */
    val tvgId: String? = null,
    /** Pays annoncé par la playlist (tvg-country). */
    val country: String? = null,
    /** Signalé « pour adultes » par le fournisseur. */
    val adult: Boolean = false,
    /** « Tous mes comptes » : ce contenu chez chacun des comptes, dans l'ordre où les essayer (voir Reunion.kt). */
    val variants: List<Variant> = emptyList(),
)

/** Fiche d'un film. */
data class MovieInfo(val plot: String?, val genre: String?, val year: String?, val duration: String?, val rating: String?, val cast: String?)

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val number: Int,
    val url: String,
    val cover: String?,
    val plot: String?,
) {
    fun toContent(series: Content) = Content(
        id = id,
        name = "${series.name} – S${season}E$number",
        logo = cover ?: series.logo,
        categoryId = series.categoryId,
        type = ContentType.SERIES,
        url = url,
    )
}

data class SeriesDetails(val plot: String?, val cover: String?, val seasons: Map<Int, List<Episode>>)

/** Une émission du guide des programmes. Heures en millisecondes. */
data class EpgEntry(val title: String, val description: String?, val start: Long, val end: Long)

data class AccountInfo(
    val username: String,
    val status: String?,
    val expiry: Long?,
    val activeConnections: String?,
    val maxConnections: String?,
    /** « Tous mes comptes » : noms de ceux qui ne répondent pas. */
    val missing: List<String> = emptyList(),
)

interface IptvProvider {
    suspend fun accountInfo(): AccountInfo
    suspend fun categories(type: ContentType): List<Category>
    suspend fun items(type: ContentType): List<Content>
    suspend fun seriesDetails(series: Content): SeriesDetails

    /** « Tous mes comptes » : noms de ceux dont la liste n'a pas pu être lue. */
    suspend fun missing(type: ContentType): List<String> = emptyList()

    /** true si la source fournit un guide des programmes. */
    val hasGuide: Boolean get() = false

    /** Programme de toutes les chaînes, à lire avec [GuideStore.entries]. */
    suspend fun fullGuide(): Map<String, List<EpgEntry>> = emptyMap()

    /** Guide plus récent que celui de [fullGuide], s'il était relu sur l'appareil : attend la fin du téléchargement. Null : rien de plus récent. */
    suspend fun newerGuide(): Map<String, List<EpgEntry>>? = null

    /** true si la source fournit une fiche pour les films. */
    val hasMovieInfo: Boolean get() = false

    /** Résumé, genre, année… d'un film (null : non fourni). */
    suspend fun movieInfo(movie: Content): MovieInfo? = null

    /** Programme en cours et suivants d'une chaîne (vide si le fournisseur n'a pas de guide). */
    suspend fun shortEpg(channel: Content): List<EpgEntry> = emptyList()
}

fun favoriteKey(item: Content) = "${item.type}:${item.id}"
