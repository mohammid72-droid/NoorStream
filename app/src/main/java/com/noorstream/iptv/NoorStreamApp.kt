package com.noorstream.iptv

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.noorstream.iptv.data.AppPrefs
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class NoorStreamApp : Application(), ImageLoaderFactory {

    lateinit var okHttpClient: OkHttpClient
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        val prefs = AppPrefs(this)
        applyAppLocale(prefs.language)

        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    override fun newImageLoader(): ImageLoader {
        // Lightweight memory & disk cache tuned for budget phones / Android TV boxes
        return ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(32L * 1024 * 1024) // 32 MB cap
                    .build()
            }
            .allowRgb565(true)
            .crossfade(false)
            .build()
    }

    companion object {
        lateinit var instance: NoorStreamApp
            private set

        fun applyAppLocale(lang: String) {
            val locales = when (lang) {
                "ar" -> LocaleListCompat.forLanguageTags("ar")
                "en" -> LocaleListCompat.forLanguageTags("en")
                else -> LocaleListCompat.getEmptyLocaleList()
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }

        fun getHttpClient(context: Context): OkHttpClient {
            return (context.applicationContext as NoorStreamApp).okHttpClient
        }
    }
}
