package com.filmviewer.standalone.data.network

import android.util.Log
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Resilient DNS resolver for StreamingCommunity / VixCloud domains:
 * 1. Tries system DNS first for normal hosts.
 * 2. For streaming hosts, queries Cloudflare (1.1.1.1) and Google (8.8.8.8) DoH in parallel
 *    over HTTPS by IP (fast 1.5s timeout, 30m cache) and falls back to system DNS.
 */
object DohDns : Dns {
    private const val TAG = "FilmViewerDNS"
    private const val CACHE_TTL_MS = 30 * 60 * 1000L

    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()
    private val dohPool = Executors.newCachedThreadPool()

    private val bootstrapClient = OkHttpClient.Builder()
        .connectTimeout(1500, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .build()

    fun prewarm(vararg hosts: String) {
        hosts.forEach { host ->
            val clean = host.trim()
            if (clean.isNotBlank()) {
                dohPool.execute {
                    runCatching { lookup(clean) }
                }
            }
        }
    }

    fun isPublicIp(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) return false
        if (addr is Inet4Address) {
            val b0 = addr.address[0].toInt() and 0xFF
            val b1 = addr.address[1].toInt() and 0xFF
            if (b0 == 0 || b0 == 10 || b0 == 127) return false
            if (b0 == 100 && b1 in 64..127) return false // CGNAT sinkhole
            if (b0 == 192 && b1 == 168) return false
            if (b0 == 172 && b1 in 16..31) return false
        }
        return true
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val now = System.currentTimeMillis()
        cache[hostname]?.let { (ts, addrs) ->
            if (now - ts < CACHE_TTL_MS && addrs.isNotEmpty()) return addrs
        }

        // Try DoH first if streaming domain (prevents ISP sinkholes returning fake 200 block pages!)
        val isStreamingHost = hostname.contains("streamingcommunity", ignoreCase = true) ||
            hostname.contains("streamingunity", ignoreCase = true) ||
            hostname.contains("vixcloud", ignoreCase = true)

        if (!isStreamingHost) {
            val sys = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull()
            if (!sys.isNullOrEmpty()) {
                cache[hostname] = now to sys
                return sys
            }
        }

        val doh = queryDoh(hostname)
        if (doh.isNotEmpty()) {
            cache[hostname] = now to doh
            return doh
        }

        val fallbackSys = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull().orEmpty()
        if (fallbackSys.isNotEmpty()) {
            cache[hostname] = now to fallbackSys
            return fallbackSys
        }

        throw UnknownHostException("Unable to resolve host $hostname via system DNS or DoH")
    }

    private fun querySingleDoh(url: String, hostname: String): List<InetAddress> {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .build()
            bootstrapClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList<InetAddress>()
                val json = JSONObject(resp.body?.string().orEmpty())
                val ans = json.optJSONArray("Answer") ?: return@use emptyList()
                val out = mutableListOf<InetAddress>()
                for (i in 0 until ans.length()) {
                    val entry = ans.optJSONObject(i) ?: continue
                    if (entry.optInt("type", 0) == 1) {
                        val ip = entry.optString("data", "")
                        if (ip.isNotBlank()) {
                            val parsed = InetAddress.getByName(ip)
                            if (isPublicIp(parsed)) out += parsed
                        }
                    }
                }
                out
            }
        }.onFailure {
            Log.w(TAG, "DoH lookup failed at $url for $hostname: ${it.message}")
        }.getOrDefault(emptyList())
    }

    private fun queryDoh(hostname: String): List<InetAddress> {
        val primaryEndpoints = listOf(
            "https://1.1.1.1/dns-query?name=$hostname&type=A",
            "https://8.8.8.8/resolve?name=$hostname&type=A"
        )
        val winner = AtomicReference<List<InetAddress>?>(null)
        val latch = CountDownLatch(primaryEndpoints.size)
        for (url in primaryEndpoints) {
            dohPool.execute {
                try {
                    val res = querySingleDoh(url, hostname)
                    if (res.isNotEmpty()) {
                        winner.compareAndSet(null, res)
                    }
                } finally {
                    latch.countDown()
                }
            }
        }
        val deadlineMs = System.currentTimeMillis() + 1800L
        while (winner.get() == null && latch.count > 0) {
            val remaining = deadlineMs - System.currentTimeMillis()
            if (remaining <= 0L) break
            latch.await(minOf(remaining, 120L), TimeUnit.MILLISECONDS)
        }
        winner.get()?.let { if (it.isNotEmpty()) return it }

        val backup = querySingleDoh("https://1.0.0.1/dns-query?name=$hostname&type=A", hostname)
        return if (backup.isNotEmpty()) backup else emptyList()
    }
}
