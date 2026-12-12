package com.filmviewer.standalone.data.network

import android.content.Context
import com.filmviewer.standalone.data.model.EpisodeInfo
import com.filmviewer.standalone.data.model.HomeData
import com.filmviewer.standalone.data.model.ResolvedStream
import com.filmviewer.standalone.data.model.SearchResult
import com.filmviewer.standalone.data.model.SeasonInfo
import com.filmviewer.standalone.data.model.Shelf
import com.filmviewer.standalone.data.model.TitleDetail
import com.filmviewer.standalone.data.model.TitleSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val list = store.getOrPut(url.host) { mutableListOf() }
        synchronized(list) {
            cookies.forEach { incoming ->
                list.removeAll { it.name == incoming.name && it.path == incoming.path }
                list.add(incoming)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val result = mutableListOf<Cookie>()
        store.entries.forEach { (host, list) ->
            if (url.host == host || url.host.endsWith(".$host")) {
                synchronized(list) {
                    list.removeAll { it.expiresAt < now }
                    result.addAll(list)
                }
            }
        }
        return result
    }

    fun getCookieValue(host: String, name: String): String? {
        return store.entries
            .firstOrNull { host == it.key || host.endsWith(".${it.key}") }
            ?.value
            ?.firstOrNull { it.name == name }
            ?.value
            ?.let { DomainRecoveryService.decodeCookieValue(it) }
    }
}

class StreamingClient(private val appContext: Context? = null) {

    val cookieJar = InMemoryCookieJar()

    val httpClient: OkHttpClient = SharedNetwork.baseClient.newBuilder()
        .cookieJar(cookieJar)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    @Volatile
    var cachedVersion: String = ""

    private val detailCache = ConcurrentHashMap<String, Pair<Long, TitleDetail>>()
    private val seasonCache = ConcurrentHashMap<String, Pair<Long, List<EpisodeInfo>>>()
    private val iframeEmbedCache = ConcurrentHashMap<String, Pair<Long, String>>()
    private val streamCache = ConcurrentHashMap<String, Pair<Long, ResolvedStream>>()

    companion object {
        private val MOVIE_GENRES = listOf(
            "movie_scifi" to Pair("Fantascienza & Futuro", 10),
            "movie_thriller" to Pair("Thriller & Suspense", 5),
            "movie_action" to Pair("Film d'Azione", 4),
            "movie_comedy" to Pair("Commedie & Risate", 12),
            "movie_animation" to Pair("Animazione", 19),
            "movie_crime" to Pair("Crime & Gangster", 2),
            "movie_drama" to Pair("Film Drammatici", 1),
            "movie_fantasy" to Pair("Fantasy", 8),
            "movie_horror" to Pair("Film Horror", 7),
            "movie_adventure" to Pair("Avventura", 11),
            "movie_mystery" to Pair("Mistero", 6),
            "movie_history" to Pair("Guerra & Storici", 9),
            "movie_western" to Pair("Western", 20),
            "movie_doc" to Pair("Documentari", 24),
            "movie_romance" to Pair("Film Romantici", 15)
        )

        private val TV_GENRES = listOf(
            "tv_scifi" to Pair("Serie Sci-Fi & Fantasy", 3),
            "tv_crime" to Pair("Serie Crime & Poliziesche", 2),
            "tv_action" to Pair("Serie Azione & Avventura", 13),
            "tv_drama" to Pair("Serie Drammatiche", 1),
            "tv_comedy" to Pair("Serie Commedia & Sitcom", 12),
            "tv_animation" to Pair("Serie Animate & Anime", 19),
            "tv_mystery" to Pair("Serie Mistero & Thriller", 6),
            "tv_kdrama" to Pair("K-Drama & Serie Coreane", 26),
            "tv_doc" to Pair("Docuserie & Inchieste", 24),
            "tv_reality" to Pair("Reality & Show TV", 18)
        )

        private val SHELF_LABELS = mapOf(
            "trending" to "I titoli del momento",
            "latest" to "Aggiunti di recente",
            "top10" to "La Top 10 di oggi",
            "upcoming" to "In arrivo",
            "tv" to "Serie TV",
            "movie" to "Film"
        )

        fun buildImageUrl(domain: String, filename: String): String {
            if (filename.isBlank()) return ""
            if (filename.startsWith("http://") || filename.startsWith("https://")) return filename
            val clean = filename.trimStart('/')
            return "https://cdn.$domain/images/$clean"
        }

        fun extractInertiaProps(html: String): Pair<String, JSONObject>? {
            val doc = Jsoup.parse(html)
            val app = doc.selectFirst("#app[data-page]") ?: return null
            val raw = app.attr("data-page")
            if (raw.isBlank()) return null
            val obj = JSONObject(raw)
            val version = obj.optString("version", "")
            val props = obj.optJSONObject("props") ?: JSONObject()
            return version to props
        }

        fun parseTitleSummary(raw: JSONObject, domain: String): TitleSummary? {
            val id = raw.optLong("id", 0L)
            if (id <= 0L) return null
            val slug = raw.optString("slug", "").ifBlank { "title-$id" }
            val name = raw.optString("name", "").ifBlank { raw.optString("title", "Senza titolo") }
            val type = raw.optString("type", "movie").lowercase().let {
                if (it == "tv" || it == "series") "tv" else "movie"
            }

            var posterFile = ""
            var backdropFile = ""
            var coverFile = ""
            var mobileCoverFile = ""
            val images = raw.optJSONArray("images")
            if (images != null) {
                for (i in 0 until images.length()) {
                    val img = images.optJSONObject(i) ?: continue
                    val filename = img.optString("filename", "")
                    if (filename.isBlank()) continue
                    when (img.optString("type", "").lowercase()) {
                        "poster" -> if (posterFile.isBlank()) posterFile = filename
                        "background" -> if (backdropFile.isBlank()) backdropFile = filename
                        "cover" -> if (coverFile.isBlank()) coverFile = filename
                        "cover_mobile" -> if (mobileCoverFile.isBlank()) mobileCoverFile = filename
                    }
                }
            }
            if (coverFile.isBlank()) coverFile = mobileCoverFile
            if (posterFile.isBlank()) posterFile = raw.optString("poster", "")
            if (backdropFile.isBlank()) backdropFile = raw.optString("backdrop", "")
            if (coverFile.isBlank()) coverFile = raw.optString("cover", "")

            val genres = mutableListOf<String>()
            val genresArr = raw.optJSONArray("genres")
            if (genresArr != null) {
                for (i in 0 until genresArr.length()) {
                    val g = genresArr.optJSONObject(i)?.optString("name", "") ?: ""
                    if (g.isNotBlank()) genres.add(g)
                }
            }

            val releaseDate = raw.optString("release_date", raw.optString("last_air_date", ""))
            val year = if (releaseDate.length >= 4) releaseDate.substring(0, 4) else ""

            return TitleSummary(
                id = id,
                slug = slug,
                name = name,
                type = type,
                score = raw.optString("score", "").takeIf { it != "null" }.orEmpty(),
                year = year,
                quality = raw.optString("quality", "").takeIf { it != "null" }.orEmpty(),
                age = if (raw.isNull("age")) null else raw.optInt("age").takeIf { it > 0 },
                posterUrl = buildImageUrl(domain, posterFile),
                backdropUrl = buildImageUrl(domain, backdropFile),
                coverUrl = buildImageUrl(domain, coverFile),
                plot = raw.optString("plot", "").takeIf { it != "null" }.orEmpty(),
                genres = genres,
                lastAirDate = raw.optString("last_air_date", ""),
                seasonsCount = raw.optInt("seasons_count", 0)
            )
        }

        fun parseVixCloudEmbed(embedHtml: String, embedUrl: String, addB1: Boolean = false): String {
            val videoIdMatch = Regex("""window\.video\s*=\s*\{[^}]*?\bid\s*:\s*['"]?(\d+)['"]?""", RegexOption.DOT_MATCHES_ALL)
                .find(embedHtml)
                ?: throw IllegalStateException("Impossibile trovare video ID nella pagina embed")
            val videoId = videoIdMatch.groupValues[1]

            val parsedEmbed = embedUrl.toHttpUrlOrNull()
            var baseHostUrl = parsedEmbed?.let { "${it.scheme}://${it.host}" } ?: "https://vixcloud.co"

            val masterMatch = Regex("""masterPlaylist\s*=.*?url\s*:\s*['"]([^'"]+)['"]""", RegexOption.DOT_MATCHES_ALL)
                .find(embedHtml)
                ?: Regex("""['"](https?://[^'"]+/playlist/\d+)['"]""").find(embedHtml)

            var playlistBase = masterMatch?.groupValues?.get(1)?.replace("\\/", "/")
                ?: "$baseHostUrl/playlist/$videoId"

            val paramMatch = Regex("""params\s*:\s*\{([^}]*)\}""", RegexOption.DOT_MATCHES_ALL)
                .find(embedHtml)
                ?: throw IllegalStateException("Impossibile trovare params token/expires nell'embed")

            val jsonParamsRaw = ("{" + paramMatch.groupValues[1].trim() + "}")
                .replace(Regex(",\\s*\\}"), "}")
                .replace("'", "\"")
            val paramsObj = JSONObject(jsonParamsRaw)
            val token = paramsObj.getString("token")
            val expires = paramsObj.get("expires").toString()

            val canPlayFhd = parsedEmbed?.queryParameter("canPlayFHD") != null ||
                Regex("""canPlayFHD\s*[:=]\s*(true|1|['"]1['"])""", RegexOption.IGNORE_CASE).containsMatchIn(embedHtml)
            val scz = parsedEmbed?.queryParameter("scz") != null
            val lang = parsedEmbed?.queryParameter("lang")?.ifBlank { "it" } ?: "it"

            val urlBuilder = (playlistBase.toHttpUrlOrNull() ?: "$baseHostUrl/playlist/$videoId".toHttpUrlOrNull()!!)
                .newBuilder()
            if (addB1 && urlBuilder.build().queryParameter("b") == null) {
                urlBuilder.addQueryParameter("b", "1")
            }
            urlBuilder.setQueryParameter("token", token)
            urlBuilder.setQueryParameter("expires", expires)
            if (canPlayFhd) urlBuilder.setQueryParameter("h", "1")
            if (scz) urlBuilder.setQueryParameter("scz", "1")
            urlBuilder.setQueryParameter("lang", lang)
            return urlBuilder.build().toString()
        }
    }

    private fun getString(
        url: String,
        referer: String = "",
        extraHeaders: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", DomainRecoveryService.DESKTOP_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "it-IT,it;q=0.9,en-US;q=0.8")
        if (referer.isNotBlank()) builder.header("Referer", referer)
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        val webCookies = CloudflareCookieHelper.getCookieHeader(url)
        if (webCookies.isNotBlank() && extraHeaders.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            builder.header("Cookie", webCookies)
        }

        httpClient.newCall(builder.build()).execute().use { resp ->
            return resp.code to (resp.body?.string().orEmpty())
        }
    }

    private fun ensureVersion(domain: String): String {
        if (cachedVersion.isNotBlank()) return cachedVersion
        val (_, html) = getString("https://$domain/it")
        val extracted = extractInertiaProps(html)?.first.orEmpty()
        if (extracted.isNotBlank()) cachedVersion = extracted
        return cachedVersion
    }

    suspend fun fetchHome(
        domain: String,
        mediaTypeFilter: String = "all",
        recommendationSeeds: List<TitleSummary> = emptyList()
    ): HomeData = withContext(Dispatchers.IO) {
        DohDns.prewarm(domain, "cdn.$domain", "vixcloud.co")
        val candidatePaths = when (mediaTypeFilter) {
            "movie" -> listOf("https://$domain/it/movies", "https://$domain/it")
            "tv" -> listOf("https://$domain/it/tv-shows", "https://$domain/it")
            else -> listOf("https://$domain/it")
        }

        var props: JSONObject? = null
        var lastCode = 0
        for (path in candidatePaths) {
            val (code, html) = getString(path)
            lastCode = code
            if (code in 200..299) {
                val parsed = extractInertiaProps(html)
                if (parsed != null) {
                    if (parsed.first.isNotBlank()) cachedVersion = parsed.first
                    props = parsed.second
                    break
                }
            }
        }
        val safeProps = props ?: throw IOException("Impossibile caricare la home (HTTP $lastCode)")

        val shelves = mutableListOf<Shelf>()
        var featured: TitleSummary? = null

        val sliders = safeProps.optJSONArray("sliders") ?: JSONArray()
        for (i in 0 until sliders.length()) {
            val s = sliders.optJSONObject(i) ?: continue
            val key = s.optString("name", "").ifBlank { "slider_$i" }
            if (key == "continua" || key == "continue") continue
            val rawLabel = s.optString("label", "")
            val baseLabel = SHELF_LABELS[key] ?: rawLabel.ifBlank { key.replaceFirstChar { it.uppercase() } }
            val label = when {
                mediaTypeFilter == "tv" && key == "trending" -> "Serie TV del momento"
                mediaTypeFilter == "tv" && key == "latest" -> "Nuove serie TV aggiunte"
                mediaTypeFilter == "movie" && key == "trending" -> "Film del momento"
                mediaTypeFilter == "movie" && key == "latest" -> "Nuovi film aggiunti"
                else -> baseLabel
            }
            val titlesArr = s.optJSONArray("titles") ?: continue
            val items = mutableListOf<TitleSummary>()
            for (j in 0 until titlesArr.length()) {
                val obj = titlesArr.optJSONObject(j) ?: continue
                val parsed = parseTitleSummary(obj, domain) ?: continue
                if (mediaTypeFilter == "movie" && parsed.isTv) continue
                if (mediaTypeFilter == "tv" && !parsed.isTv) continue
                items += parsed
            }
            if (items.isNotEmpty()) {
                shelves += Shelf(key = "${mediaTypeFilter}_$key", label = label, items = items)
                if (featured == null) featured = items.firstOrNull { it.heroImage.isNotBlank() } ?: items.first()
            }
        }

        // Add core archive + randomized genre shelves in parallel for rich discovery
        val archiveJobs = mutableListOf<Pair<String, Pair<String, Pair<String, Int?>>>>()
        when (mediaTypeFilter) {
            "tv" -> {
                archiveJobs += "tv_views" to ("Serie TV più viste" to ("tv" to null))
                TV_GENRES.shuffled().take(3).forEach { (k, info) ->
                    archiveJobs += k to (info.first to ("tv" to info.second))
                }
            }
            "movie" -> {
                archiveJobs += "movie_views" to ("Film più visti" to ("movie" to null))
                MOVIE_GENRES.shuffled().take(3).forEach { (k, info) ->
                    archiveJobs += k to (info.first to ("movie" to info.second))
                }
            }
            else -> {
                archiveJobs += "movie_views" to ("Film più visti" to ("movie" to null))
                archiveJobs += "tv_views" to ("Serie TV più viste" to ("tv" to null))
                MOVIE_GENRES.shuffled().take(2).forEach { (k, info) ->
                    archiveJobs += k to (info.first to ("movie" to info.second))
                }
                TV_GENRES.shuffled().take(1).forEach { (k, info) ->
                    archiveJobs += k to (info.first to ("tv" to info.second))
                }
            }
        }

        coroutineScope {
            val extra = archiveJobs.map { (key, spec) ->
                val (shelfLabel, typeAndGenre) = spec
                val (archiveType, genreId) = typeAndGenre
                async {
                    runCatching {
                        val res = browseArchive(domain, type = archiveType, genreId = genreId, page = 1)
                        val filteredItems = res.items.filter {
                            mediaTypeFilter == "all" || (mediaTypeFilter == "tv") == it.isTv
                        }
                        if (filteredItems.isNotEmpty()) Shelf(key, shelfLabel, filteredItems.take(24)) else null
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull()
            shelves += extra

            // Recommendation shelf ("Perché hai guardato X")
            val seed = recommendationSeeds.firstOrNull {
                mediaTypeFilter == "all" || (mediaTypeFilter == "tv") == it.isTv
            } ?: recommendationSeeds.firstOrNull()
            if (seed != null) {
                runCatching {
                    val detail = fetchTitleDetail(domain, seed.id, seed.slug)
                    if (detail.related.isNotEmpty()) {
                        val filtered = detail.related.filter {
                            mediaTypeFilter == "all" || (mediaTypeFilter == "tv") == it.isTv
                        }
                        if (filtered.isNotEmpty()) {
                            shelves.add(
                                index = minOf(2, shelves.size),
                                element = Shelf(
                                    key = "because_${seed.id}",
                                    label = "Perché hai guardato ${seed.name}",
                                    items = filtered.take(18)
                                )
                            )
                        }
                    }
                }
            }
        }

        if (featured == null) featured = shelves.firstOrNull()?.items?.firstOrNull()
        HomeData(domain = domain, featured = featured, shelves = shelves)
    }

    suspend fun search(
        domain: String,
        query: String,
        page: Int = 1,
        typeFilter: String = "all"
    ): SearchResult = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext SearchResult(emptyList(), 1, 1, 0)
        val url = "https://$domain/it/search".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("q", clean)
            .addQueryParameter("page", page.toString())
            .build()
            .toString()

        val (code, html) = getString(url, referer = "https://$domain/it")
        if (code !in 200..299) throw IOException("Errore ricerca (HTTP $code)")
        val (version, props) = extractInertiaProps(html)
            ?: throw IOException("Risposta ricerca non valida")
        if (version.isNotBlank()) cachedVersion = version

        val titlesObj = props.optJSONObject("titles")
        val dataArr = titlesObj?.optJSONArray("data") ?: props.optJSONArray("titles") ?: JSONArray()
        val items = mutableListOf<TitleSummary>()
        for (i in 0 until dataArr.length()) {
            val obj = dataArr.optJSONObject(i) ?: continue
            val parsed = parseTitleSummary(obj, domain) ?: continue
            if (typeFilter == "movie" && parsed.isTv) continue
            if (typeFilter == "tv" && !parsed.isTv) continue
            items += parsed
        }
        val totalCount = props.optInt("totalCount", titlesObj?.optInt("total", items.size) ?: items.size)
        val currentPage = titlesObj?.optInt("current_page", page) ?: page
        val lastPage = titlesObj?.optInt("last_page", page)
            ?: if (dataArr.length() >= 60 && page * 60 < totalCount) page + 1 else page

        SearchResult(
            items = items,
            currentPage = currentPage,
            lastPage = lastPage,
            total = totalCount
        )
    }

    suspend fun browseArchive(
        domain: String,
        type: String = "movie",
        sort: String = "views",
        genreId: Int? = null,
        page: Int = 1
    ): SearchResult = withContext(Dispatchers.IO) {
        val b = "https://$domain/it/archive".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("sort", sort)
            .addQueryParameter("type", type)
        if (genreId != null) b.addQueryParameter("genre[0]", genreId.toString())

        val (code, html) = getString(b.build().toString(), referer = "https://$domain/it")
        if (code !in 200..299) throw IOException("Errore archivio (HTTP $code)")
        val (_, props) = extractInertiaProps(html) ?: return@withContext SearchResult(emptyList(), 1, 1, 0)

        val titlesObj = props.optJSONObject("titles")
        val dataArr = props.optJSONArray("titles") ?: titlesObj?.optJSONArray("data") ?: JSONArray()
        val items = mutableListOf<TitleSummary>()
        for (i in 0 until dataArr.length()) {
            val obj = dataArr.optJSONObject(i) ?: continue
            parseTitleSummary(obj, domain)?.let { items += it }
        }
        val totalCount = props.optInt("totalCount", titlesObj?.optInt("total", items.size) ?: items.size)
        val currentPage = titlesObj?.optInt("current_page", page) ?: page
        val lastPage = titlesObj?.optInt("last_page", page)
            ?: if (dataArr.length() >= 60 && page * 60 < totalCount) page + 1 else page

        SearchResult(
            items = items,
            currentPage = currentPage,
            lastPage = lastPage,
            total = totalCount
        )
    }

    suspend fun fetchTitleDetail(domain: String, id: Long, slug: String): TitleDetail = withContext(Dispatchers.IO) {
        val cacheKey = "$domain:$id"
        val now = System.currentTimeMillis()
        detailCache[cacheKey]?.let { (exp, cached) ->
            if (exp > now) return@withContext cached
        }
        val url = "https://$domain/it/titles/$id-$slug"
        val (code, html) = getString(url, referer = "https://$domain/it")
        if (code !in 200..299) throw IOException("Impossibile aprire la scheda titolo (HTTP $code)")
        val (version, props) = extractInertiaProps(html)
            ?: throw IOException("Scheda titolo non valida")
        if (version.isNotBlank()) cachedVersion = version

        val title = props.optJSONObject("title") ?: JSONObject()
        val summary = parseTitleSummary(title, domain)
            ?: TitleSummary(id = id, slug = slug, name = title.optString("name", "Titolo"), type = "movie")

        var logoUrl = ""
        val imgs = title.optJSONArray("images")
        if (imgs != null) {
            for (i in 0 until imgs.length()) {
                val img = imgs.optJSONObject(i) ?: continue
                if (img.optString("type").equals("logo", true)) {
                    logoUrl = buildImageUrl(domain, img.optString("filename", ""))
                    break
                }
            }
        }

        val trailersArr = title.optJSONArray("trailers")
        var trailerUrl: String? = null
        if (trailersArr != null && trailersArr.length() > 0) {
            val ytId = trailersArr.optJSONObject(0)?.optString("youtube_id", "").orEmpty()
            if (ytId.isNotBlank()) trailerUrl = "https://www.youtube.com/watch?v=$ytId"
        }

        val cast = mutableListOf<String>()
        val mainActors = title.optJSONArray("main_actors")
        if (mainActors != null) {
            for (i in 0 until mainActors.length()) {
                val n = mainActors.optJSONObject(i)?.optString("name", "").orEmpty()
                if (n.isNotBlank()) cast += n
            }
        }

        val directors = mutableListOf<String>()
        val mainDirectors = title.optJSONArray("main_directors")
        if (mainDirectors != null) {
            for (i in 0 until mainDirectors.length()) {
                val n = mainDirectors.optJSONObject(i)?.optString("name", "").orEmpty()
                if (n.isNotBlank()) directors += n
            }
        }

        val seasons = mutableListOf<SeasonInfo>()
        val seasonsArr = title.optJSONArray("seasons")
        if (seasonsArr != null) {
            for (i in 0 until seasonsArr.length()) {
                val sObj = seasonsArr.optJSONObject(i) ?: continue
                val num = sObj.optInt("number", i + 1)
                seasons += SeasonInfo(
                    id = sObj.optLong("id", num.toLong()),
                    number = num,
                    name = sObj.optString("name", "").ifBlank { "Stagione $num" },
                    episodesCount = sObj.optInt("episodes_count", 0)
                )
            }
        }

        val related = mutableListOf<TitleSummary>()
        val sliders = props.optJSONArray("sliders")
        if (sliders != null) {
            for (i in 0 until sliders.length()) {
                val arr = sliders.optJSONObject(i)?.optJSONArray("titles") ?: continue
                for (j in 0 until arr.length()) {
                    parseTitleSummary(arr.optJSONObject(j) ?: continue, domain)?.let { related += it }
                }
            }
        }

        val result = TitleDetail(
            id = summary.id,
            slug = summary.slug,
            name = summary.name,
            originalName = title.optString("original_name", "").takeIf { it != "null" }.orEmpty(),
            type = summary.type,
            plot = summary.plot,
            score = summary.score,
            runtimeMin = if (title.isNull("runtime")) null else title.optInt("runtime").takeIf { it > 0 },
            year = summary.year,
            quality = summary.quality,
            age = summary.age,
            genres = summary.genres,
            cast = cast.distinct(),
            directors = directors.distinct(),
            trailerUrl = trailerUrl,
            posterUrl = summary.posterUrl.ifBlank { summary.coverUrl },
            backdropUrl = summary.heroImage,
            logoUrl = logoUrl,
            seasons = seasons.sortedBy { it.number },
            related = related.distinctBy { it.id }
        )
        detailCache["$domain:$id"] = (System.currentTimeMillis() + 10 * 60 * 1000L) to result
        result
    }

    suspend fun fetchSeasonEpisodes(
        domain: String,
        tvId: Long,
        slug: String,
        seasonNumber: Int
    ): List<EpisodeInfo> = withContext(Dispatchers.IO) {
        val cacheKey = "$domain:$tvId:$seasonNumber"
        val now = System.currentTimeMillis()
        seasonCache[cacheKey]?.let { (exp, cached) ->
            if (exp > now) return@withContext cached
        }
        val version = ensureVersion(domain)
        if (cookieJar.getCookieValue(domain, "XSRF-TOKEN").isNullOrBlank()) {
            val watchUrl = "https://$domain/it/watch/$tvId"
            getString(watchUrl, referer = "https://$domain/it/titles/$tvId-$slug")
        }
        val xsrf = cookieJar.getCookieValue(domain, "XSRF-TOKEN").orEmpty()

        val seasonUrl = "https://$domain/it/titles/$tvId-$slug/season-$seasonNumber"
        val headers = mutableMapOf(
            "X-Inertia" to "true",
            "X-Inertia-Version" to version
        )
        if (xsrf.isNotBlank()) headers["X-XSRF-TOKEN"] = xsrf

        val (code, body) = getString(
            url = seasonUrl,
            referer = "https://$domain/it/titles/$tvId-$slug",
            extraHeaders = headers
        )
        if (code !in 200..299) throw IOException("Errore caricamento stagione $seasonNumber (HTTP $code)")

        val root = if (body.trimStart().startsWith("{")) {
            JSONObject(body).optJSONObject("props") ?: JSONObject()
        } else {
            extractInertiaProps(body)?.second ?: JSONObject()
        }

        val loadedSeason = root.optJSONObject("loadedSeason") ?: return@withContext emptyList()
        val episodesArr = loadedSeason.optJSONArray("episodes") ?: return@withContext emptyList()

        val out = mutableListOf<EpisodeInfo>()
        for (i in 0 until episodesArr.length()) {
            val ep = episodesArr.optJSONObject(i) ?: continue
            val epId = ep.optLong("id", 0L)
            if (epId <= 0L) continue
            var coverFilename = ""
            var fallbackFilename = ""
            val imgs = ep.optJSONArray("images")
            if (imgs != null) {
                for (j in 0 until imgs.length()) {
                    val img = imgs.optJSONObject(j) ?: continue
                    val fn = img.optString("filename", "")
                    if (fn.isBlank()) continue
                    val type = img.optString("type", "").lowercase()
                    if (type == "cover" || type == "background") {
                        coverFilename = fn
                        break
                    }
                    if (fallbackFilename.isBlank()) fallbackFilename = fn
                }
            }
            if (coverFilename.isBlank()) coverFilename = fallbackFilename
            out += EpisodeInfo(
                id = epId,
                number = ep.optInt("number", i + 1),
                season = seasonNumber,
                name = ep.optString("name", "").ifBlank { "Episodio ${ep.optInt("number", i + 1)}" },
                plot = ep.optString("plot", "").takeIf { it != "null" }.orEmpty(),
                durationMin = ep.optInt("duration", 0),
                coverUrl = buildImageUrl(domain, coverFilename)
            )
        }
        val sorted = out.sortedBy { it.number }
        seasonCache["$domain:$tvId:$seasonNumber"] = (System.currentTimeMillis() + 10 * 60 * 1000L) to sorted
        sorted
    }

    suspend fun resolveNextEpisode(
        domain: String,
        titleId: Long,
        slug: String,
        currentSeason: Int,
        currentEpisodeId: Long
    ): EpisodeInfo? = withContext(Dispatchers.IO) {
        if (currentSeason <= 0 || currentEpisodeId <= 0L) return@withContext null
        runCatching {
            val eps = fetchSeasonEpisodes(domain, titleId, slug, currentSeason)
            val idx = eps.indexOfFirst { it.id == currentEpisodeId }
            if (idx >= 0 && idx + 1 < eps.size) {
                return@runCatching eps[idx + 1]
            }
            val detail = fetchTitleDetail(domain, titleId, slug)
            val nextSeasonInfo = detail.seasons.firstOrNull { it.number > currentSeason } ?: return@runCatching null
            fetchSeasonEpisodes(domain, titleId, slug, nextSeasonInfo.number).firstOrNull()
        }.getOrNull()
    }

    suspend fun resolveStream(
        domain: String,
        titleId: Long,
        slug: String,
        titleName: String,
        mediaType: String,
        episodeId: Long = 0L,
        season: Int = 0,
        episode: Int = 0,
        episodeName: String = "",
        posterUrl: String = ""
    ): ResolvedStream = withContext(Dispatchers.IO) {
        val isTv = mediaType == "tv" || mediaType == "series"
        var resolvedEpId = episodeId
        var resolvedSeason = season
        var resolvedEpNum = episode
        var resolvedEpName = episodeName

        var nextEpId: Long? = null
        var nextSeason: Int? = null
        var nextEpNum: Int? = null
        var nextEpName: String? = null

        if (isTv && (resolvedEpId <= 0L || resolvedSeason <= 0)) {
            val targetSeason = resolvedSeason.takeIf { it > 0 } ?: 1
            val eps = runCatching { fetchSeasonEpisodes(domain, titleId, slug, targetSeason) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: run {
                    val detail = fetchTitleDetail(domain, titleId, slug)
                    val s = detail.seasons.firstOrNull()?.number ?: 1
                    fetchSeasonEpisodes(domain, titleId, slug, s)
                }
            val firstEp = eps.firstOrNull()
                ?: throw IOException("Nessun episodio trovato per $titleName")
            resolvedEpId = firstEp.id
            resolvedSeason = firstEp.season
            resolvedEpNum = firstEp.number
            resolvedEpName = firstEp.name
            val next = eps.getOrNull(1)
            if (next != null) {
                nextEpId = next.id
                nextSeason = next.season
                nextEpNum = next.number
                nextEpName = next.name
            }
        }

        val now = System.currentTimeMillis()
        val streamKey = "$domain:$titleId:$resolvedEpId"
        streamCache[streamKey]?.let { (exp, cached) ->
            if (exp > now) return@withContext cached
        }

        val embedCacheKey = "$domain:$titleId:$resolvedEpId"
        var embedUrl = iframeEmbedCache[embedCacheKey]?.let { (exp, u) ->
            if (exp > now) u else null
        }.orEmpty()

        if (embedUrl.isBlank()) {
            val iframeUrl = if (isTv) {
                "https://$domain/it/iframe/$titleId?episode_id=$resolvedEpId&next_episode=1"
            } else {
                "https://$domain/it/iframe/$titleId"
            }
            val iframeReferer = if (isTv) {
                "https://$domain/it/watch/$titleId?e=$resolvedEpId"
            } else {
                "https://$domain/it/titles/$titleId-$slug"
            }

            if (isTv && cookieJar.getCookieValue(domain, "XSRF-TOKEN").isNullOrBlank()) {
                runCatching {
                    getString("https://$domain/it/watch/$titleId?e=$resolvedEpId", referer = "https://$domain/it/titles/$titleId-$slug")
                }
            }

            var (ifCode, iframeHtml) = getString(iframeUrl, referer = iframeReferer)
            var parsedEmbedUrl = if (ifCode in 200..299) {
                Jsoup.parse(iframeHtml).selectFirst("iframe")?.attr("src").orEmpty().trim()
            } else ""

            if (parsedEmbedUrl.isBlank() && isTv) {
                runCatching {
                    getString("https://$domain/it/watch/$titleId?e=$resolvedEpId", referer = "https://$domain/it/titles/$titleId-$slug")
                }
                val retry = getString(iframeUrl, referer = iframeReferer)
                ifCode = retry.first
                iframeHtml = retry.second
                if (ifCode in 200..299) {
                    parsedEmbedUrl = Jsoup.parse(iframeHtml).selectFirst("iframe")?.attr("src").orEmpty().trim()
                }
            }

            if (ifCode !in 200..299 && parsedEmbedUrl.isBlank()) {
                throw IOException("Impossibile aprire il player iframe (HTTP $ifCode)")
            }
            if (parsedEmbedUrl.isBlank()) {
                throw IOException("Iframe VixCloud non trovato nella risposta")
            }
            if (parsedEmbedUrl.startsWith("//")) parsedEmbedUrl = "https:$parsedEmbedUrl"
            embedUrl = parsedEmbedUrl
            iframeEmbedCache[embedCacheKey] = (System.currentTimeMillis() + 15 * 60 * 1000L) to embedUrl
        }

        val siteReferer = "https://$domain/"
        val embedHeaders = mapOf(
            "Sec-Fetch-Dest" to "iframe",
            "Sec-Fetch-Mode" to "navigate",
            "Sec-Fetch-Site" to "cross-site",
            "Upgrade-Insecure-Requests" to "1"
        )
        var (embCode, embedHtml) = getString(embedUrl, referer = siteReferer, extraHeaders = embedHeaders)

        // Cloudflare challenge fallback via offscreen WebView if needed
        if ((embCode == 403 || embedHtml.contains("Just a moment", ignoreCase = true)) && appContext != null) {
            val solved = CloudflareCookieHelper.solveChallenge(appContext, embedUrl, siteReferer)
            if (solved != null) {
                if (solved.html.contains("window.video") || solved.html.contains("masterPlaylist")) {
                    embedHtml = solved.html
                    embCode = 200
                } else {
                    val retry = getString(embedUrl, referer = siteReferer, extraHeaders = embedHeaders)
                    embCode = retry.first
                    embedHtml = retry.second
                }
            }
        }

        if (embCode !in 200..299 && !embedHtml.contains("window.video")) {
            iframeEmbedCache.remove(embedCacheKey)
            throw IOException("Embed VixCloud bloccato (HTTP $embCode)")
        }

        val playlistUrl = parseVixCloudEmbed(embedHtml, embedUrl, addB1 = false)
        val resolved = ResolvedStream(
            playlistUrl = playlistUrl,
            referer = embedUrl,
            userAgent = DomainRecoveryService.DESKTOP_USER_AGENT,
            titleId = titleId,
            slug = slug,
            titleName = titleName,
            mediaType = if (isTv) "tv" else "movie",
            episodeId = resolvedEpId,
            season = resolvedSeason,
            episode = resolvedEpNum,
            episodeName = resolvedEpName,
            posterUrl = posterUrl,
            nextEpisodeId = nextEpId,
            nextSeason = nextSeason,
            nextEpisodeNumber = nextEpNum,
            nextEpisodeName = nextEpName
        )
        streamCache[streamKey] = (System.currentTimeMillis() + 3 * 60 * 1000L) to resolved
        resolved
    }

    /**
     * Checks followed series for newly published episodes compared to saved watermarks.
     * Returns list of (titleId, slug, name, newSeason, newEpisode) updates found.
     */
    suspend fun checkSeriesUpdates(
        domain: String,
        watches: List<com.filmviewer.standalone.data.model.SeriesWatch>
    ): List<Triple<com.filmviewer.standalone.data.model.SeriesWatch, Int, Int>> = withContext(Dispatchers.IO) {
        val updates = mutableListOf<Triple<com.filmviewer.standalone.data.model.SeriesWatch, Int, Int>>()
        for (watch in watches) {
            runCatching {
                val detail = fetchTitleDetail(domain, watch.titleId, watch.slug)
                val latestSeason = detail.seasons.maxOfOrNull { it.number } ?: return@runCatching
                val eps = fetchSeasonEpisodes(domain, watch.titleId, watch.slug, latestSeason)
                val latestEp = eps.maxOfOrNull { it.number } ?: return@runCatching
                if (latestSeason > watch.lastSeason ||
                    (latestSeason == watch.lastSeason && latestEp > watch.lastEpisode)
                ) {
                    updates += Triple(watch, latestSeason, latestEp)
                }
            }
        }
        updates
    }
}
