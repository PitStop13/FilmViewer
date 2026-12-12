package com.filmviewer.standalone.data.network

import android.content.Context
import android.graphics.Bitmap
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

object FilmImageLoader {
    @Volatile
    var currentDomain: String = ""

    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader {
        return instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }
    }

    private fun build(context: Context): ImageLoader {
        val ok = SharedNetwork.baseClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val orig = chain.request()
                val domainRef = currentDomain.ifBlank { orig.url.host.removePrefix("cdn.") }
                val withHeaders: Request = orig.newBuilder()
                    .header("User-Agent", DomainRecoveryService.DESKTOP_USER_AGENT)
                    .header("Referer", "https://$domainRef/")
                    .build()
                val resp = chain.proceed(withHeaders)
                if (!resp.isSuccessful && orig.url.host.startsWith("cdn.")) {
                    resp.close()
                    val fallbackUrl = orig.url.newBuilder()
                        .host(orig.url.host.removePrefix("cdn."))
                        .build()
                    val retryReq = withHeaders.newBuilder().url(fallbackUrl).build()
                    chain.proceed(retryReq)
                } else {
                    resp
                }
            }
            .build()

        return ImageLoader.Builder(context)
            .okHttpClient(ok)
            .allowRgb565(false)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .memoryCache {
                MemoryCache.Builder(context)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(160L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}
