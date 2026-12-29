package com.solo.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Small remote artwork loader for static, openly licensed Unsplash photographs.
 * Keeps a bounded in-memory cache and never blocks the Android main thread.
 */
object ArtworkLoader {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(3)
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    fun load(view: ImageView, url: String) {
        view.tag = url
        cache.get(url)?.let {
            view.setImageBitmap(it)
            return
        }
        executor.execute {
            val bitmap = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "SoloMusic/1.0 (Android artwork)")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("Artwork HTTP ${response.code}")
                    val bytes = response.body?.bytes() ?: error("Empty artwork")
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: error("Unsupported artwork image")
                }
            }.getOrNull()
            if (bitmap != null) {
                cache.put(url, bitmap)
                mainHandler.post {
                    if (view.tag == url) view.setImageBitmap(bitmap)
                }
            }
        }
    }
}
