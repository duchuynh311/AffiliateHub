package com.affiliatehub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

object ImageCache {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024).toInt()
    private val cacheSizeKb = (maxKb / 8).coerceAtLeast(4096)

    private val cache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun loadThumb(imageView: ImageView, path: String?, maxEdgePx: Int = 300) {
        imageView.tag = path
        if (path.isNullOrBlank()) {
            imageView.setImageDrawable(null)
            return
        }
        val key = "$path@$maxEdgePx"
        val cached = cache.get(key)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        imageView.setImageDrawable(null)
        executor.execute {
            val bmp = decodeSampled(path, maxEdgePx) ?: return@execute
            cache.put(key, bmp)
            mainHandler.post {
                if (imageView.tag == path) {
                    imageView.setImageBitmap(bmp)
                }
            }
        }
    }

    fun decodeSampled(path: String, maxEdgePx: Int): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var inSampleSize = 1
            val longest = maxOf(opts.outWidth, opts.outHeight)
            while (longest / inSampleSize > maxEdgePx) {
                inSampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, decodeOpts)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun removeFromCache(path: String) {
        val snapshot = cache.snapshot()
        for (k in snapshot.keys) {
            if (k.startsWith(path)) cache.remove(k)
        }
    }
}
