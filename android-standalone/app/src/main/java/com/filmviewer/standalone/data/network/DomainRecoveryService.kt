package com.filmviewer.standalone.data.network

import android.content.Context
import android.util.Log
import com.filmviewer.standalone.data.model.DomainVerificationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

object DomainRecoveryService {

    private const val TAG = "FilmViewerDomain"
    const val CANDIDATES_URL = "https://t.me/s/Streaming_community_sito"
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val HOST_LINK_REGEX = Regex("""https?://([^/"'\s<)\]]+)""", RegexOption.IGNORE_CASE)
    private val TOKEN_REGEX = Regex("""(?i)\b(streaming(?:community|unity)[a-z0-9-]{0,12}\.[a-z]{2,12})\b""")
    private val NAME_PATTERN = Regex("""^streaming(?:community|unity)[a-z0-9-]{0,12}$""")
    private val TLD_PATTERN = Regex("""^[a-z]{2,12}$""")

    private val client = SharedNetwork.baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    fun extractCandidatesFromHtml(html: String): List<String> {
        val seen = linkedSetOf<String>()

        fun consider(rawHost: String?) {
            val host = normalizeDomain(rawHost ?: return) ?: return
            if (isValidCandidateShape(host)) seen.add(host)
        }

        val doc = Jsoup.parse(html)
        doc.select(".tgme_widget_message_text a[href], a[href]").forEach { el ->
            val href = el.attr("href")
            HOST_LINK_REGEX.find(href)?.let { consider(it.groupValues[1]) }
            consider(el.text())
        }
        doc.select("code, strong, b, .tgme_widget_message_text").forEach { el ->
            TOKEN_REGEX.findAll(el.text()).forEach { m ->
                consider(m.groupValues[1])
            }
        }
        HOST_LINK_REGEX.findAll(html).forEach { m ->
            consider(m.groupValues[1])
        }
        return seen.toList()
    }

    fun normalizeDomain(raw: String): String? {
        var s = raw.trim().lowercase()
        if (s.isEmpty()) return null
        s = s.removePrefix("https://").removePrefix("http://")
        s = s.substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
        s = s.trim('.').removePrefix("www.")
        return s.ifBlank { null }
    }

    fun isValidCandidateShape(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 2) return false
        return NAME_PATTERN.matches(parts[0]) && TLD_PATTERN.matches(parts[1])
    }

    fun extractInertiaVersion(html: String): String {
        val doc = Jsoup.parse(html)
        val app = doc.selectFirst("#app[data-page]") ?: return ""
        val raw = app.attr("data-page")
        if (raw.isBlank()) return ""
        return runCatching {
            JSONObject(raw).optString("version", "")
        }.getOrDefault("")
    }

    private fun resolvesPublicViaDohOrSystem(host: String): Boolean {
        return runCatching {
            DohDns.lookup(host).any { DohDns.isPublicIp(it) }
        }.onFailure {
            Log.w(TAG, "DNS lookup failed for $host: ${it.message}")
        }.getOrDefault(false)
    }

    suspend fun verifyDomain(rawDomain: String, context: Context? = null): DomainVerificationResult = withContext(Dispatchers.IO) {
        val domain = normalizeDomain(rawDomain)
            ?: return@withContext DomainVerificationResult(false, "", error = "Dominio non valido")

        val reqBuilder = Request.Builder()
            .url("https://$domain/it")
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "it-IT,it;q=0.9,en-US;q=0.8")
        val cookies = CloudflareCookieHelper.getCookieHeader("https://$domain/it")
        if (cookies.isNotBlank()) reqBuilder.header("Cookie", cookies)

        runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                var code = resp.code
                val finalHost = normalizeDomain(resp.request.url.host) ?: domain
                var html = resp.body?.string().orEmpty()

                if ((code == 403 || html.contains("Just a moment", ignoreCase = true)) && context != null) {
                    Log.i(TAG, "Cloudflare challenge on https://$domain/it, solving via WebView...")
                    val solved = CloudflareCookieHelper.solveChallenge(context, "https://$domain/it", "")
                    if (solved != null && solved.html.isNotBlank()) {
                        html = solved.html
                        code = 200
                    }
                }

                if (code !in 200..299) {
                    Log.w(TAG, "verifyDomain($domain) -> HTTP $code")
                    return@withContext DomainVerificationResult(
                        ok = false,
                        domain = finalHost,
                        error = "HTTP $code"
                    )
                }

                val version = extractInertiaVersion(html)
                if (version.isBlank()) {
                    Log.w(TAG, "verifyDomain($domain) missing Inertia version (len=${html.length})")
                    DomainVerificationResult(false, finalHost, error = "Pagina non riconosciuta (versione assente)")
                } else {
                    Log.i(TAG, "verifyDomain($finalHost) OK version=$version")
                    DomainVerificationResult(true, finalHost, version = version)
                }
            }
        }.getOrElse { ex ->
            Log.w(TAG, "verifyDomain($domain) exception: ${ex.message}")
            DomainVerificationResult(false, domain, error = ex.message ?: "Errore di connessione")
        }
    }

    suspend fun fetchCandidates(): List<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(CANDIDATES_URL)
            .header("User-Agent", DESKTOP_USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml")
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val html = resp.body?.string().orEmpty()
                extractCandidatesFromHtml(html)
            }
        }.onFailure {
            Log.w(TAG, "fetchCandidates failed: ${it.message}")
        }.getOrDefault(emptyList())
    }

    suspend fun discoverWorkingDomain(currentDomain: String = "", context: Context? = null): DomainVerificationResult = withContext(Dispatchers.IO) {
        if (currentDomain.isNotBlank()) {
            val currentCheck = verifyDomain(currentDomain, context)
            if (currentCheck.ok) return@withContext currentCheck
        }

        val candidates = fetchCandidates()
        val errors = mutableListOf<String>()
        for (candidate in candidates) {
            if (!resolvesPublicViaDohOrSystem(candidate)) {
                errors += "$candidate (DNS)"
                continue
            }
            val res = verifyDomain(candidate, context)
            if (res.ok) return@withContext res
            errors += "$candidate (${res.error})"
        }

        DomainVerificationResult(
            ok = false,
            domain = currentDomain,
            error = if (candidates.isEmpty()) {
                "Impossibile scaricare la lista domini da Telegram"
            } else {
                "Nessun dominio candidato risulta raggiungibile (${errors.joinToString(", ")})"
            }
        )
    }

    fun decodeCookieValue(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
}
