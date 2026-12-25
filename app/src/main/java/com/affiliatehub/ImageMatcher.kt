package com.affiliatehub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import java.io.File
import kotlin.math.abs
import kotlin.math.min

/**
 * 100% Local / Offline visual similarity engine (no API key, no internet, 0 KB model bloat).
 * Focuses on the center product region (ignoring status bar / nav bar / app chrome)
 * and combines:
 *  - HSV color histogram (40%)
 *  - 3x3 spatial color layout grid (35%) — distinguishes same-color different products
 *  - Perceptual difference hash dHash (25%) — captures angle & silhouette
 */
object ImageMatcher {

    data class Signature(
        val file: File,
        val dHash: Long,
        val hist: FloatArray,
        val grid: FloatArray // 3x3 cells x 3 HSV channels = 27 floats
    )

    data class SuggestedGroup(
        val files: List<File>,
        val avgSimilarity: Int // 0..100
    )

    private const val HIST_BINS = 48
    private const val GRID_SIZE = 3
    private const val GRID_LEN = GRID_SIZE * GRID_SIZE * 3
    private const val DEFAULT_THRESHOLD = 0.72f

    fun computeSignature(file: File): Signature? {
        if (!file.exists()) return null
        val bmp = decodeSmall(file.absolutePath, 160) ?: return null
        return try {
            val xStart = (bmp.width * 0.12f).toInt()
            val yStart = (bmp.height * 0.16f).toInt()
            val cw = (bmp.width * 0.76f).toInt().coerceAtLeast(16)
            val ch = (bmp.height * 0.62f).toInt().coerceAtLeast(16)
            val cropped = Bitmap.createBitmap(
                bmp,
                xStart.coerceIn(0, bmp.width - 1),
                yStart.coerceIn(0, bmp.height - 1),
                min(cw, bmp.width - xStart.coerceIn(0, bmp.width - 1)),
                min(ch, bmp.height - yStart.coerceIn(0, bmp.height - 1))
            )

            val dHash = computeDHash(cropped)
            val hist = computeHsvHist(cropped)
            val grid = computeSpatialGrid(cropped)
            if (cropped != bmp) cropped.recycle()
            bmp.recycle()
            Signature(file, dHash, hist, grid)
        } catch (_: Exception) {
            try {
                bmp.recycle()
            } catch (_: Exception) {
            }
            null
        }
    }

    fun similarity(a: Signature, b: Signature): Float {
        // 1. HSV histogram intersection
        var inter = 0f
        for (i in 0 until HIST_BINS) {
            inter += min(a.hist[i], b.hist[i])
        }
        val histSim = (inter / 3f).coerceIn(0f, 1f)

        // 2. 3x3 spatial color layout similarity
        var gridDiff = 0f
        for (i in 0 until GRID_LEN) {
            gridDiff += abs(a.grid[i] - b.grid[i])
        }
        val gridSim = (1f - (gridDiff / GRID_LEN)).coerceIn(0f, 1f)

        // 3. dHash similarity
        val dist = java.lang.Long.bitCount(a.dHash xor b.dHash)
        val hashSim = (1f - dist / 64f).coerceIn(0f, 1f)

        return (histSim * 0.40f + gridSim * 0.35f + hashSim * 0.25f).coerceIn(0f, 1f)
    }

    fun groupByVisualSimilarity(
        files: List<File>,
        threshold: Float = DEFAULT_THRESHOLD
    ): List<SuggestedGroup> {
        if (files.isEmpty()) return emptyList()
        val sigs = files.mapNotNull { computeSignature(it) }
        if (sigs.isEmpty()) return emptyList()

        val used = BooleanArray(sigs.size)
        val groups = mutableListOf<SuggestedGroup>()

        for (i in sigs.indices) {
            if (used[i]) continue
            used[i] = true
            val members = mutableListOf(sigs[i].file)
            val scores = mutableListOf<Float>()

            for (j in i + 1 until sigs.size) {
                if (used[j]) continue
                val sim = similarity(sigs[i], sigs[j])
                if (sim >= threshold) {
                    used[j] = true
                    members.add(sigs[j].file)
                    scores.add(sim)
                }
            }
            val avg = if (scores.isEmpty()) 100 else (scores.average() * 100).toInt()
            groups.add(SuggestedGroup(members, avg))
        }
        return groups
    }

    private fun computeSpatialGrid(bmp: Bitmap): FloatArray {
        val grid = FloatArray(GRID_LEN)
        val small = Bitmap.createScaledBitmap(bmp, GRID_SIZE, GRID_SIZE, true)
        val hsv = FloatArray(3)
        var idx = 0
        for (y in 0 until GRID_SIZE) {
            for (x in 0 until GRID_SIZE) {
                Color.colorToHSV(small.getPixel(x, y), hsv)
                grid[idx++] = hsv[0] / 360f
                grid[idx++] = hsv[1]
                grid[idx++] = hsv[2]
            }
        }
        small.recycle()
        return grid
    }

    private fun computeDHash(bmp: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = gray(scaled.getPixel(x, y))
                val right = gray(scaled.getPixel(x + 1, y))
                if (left > right) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        scaled.recycle()
        return hash
    }

    private fun computeHsvHist(bmp: Bitmap): FloatArray {
        val hist = FloatArray(HIST_BINS)
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        val hsv = FloatArray(3)
        var count = 0

        val step = if (pixels.size > 16000) 2 else 1
        var idx = 0
        while (idx < pixels.size) {
            Color.colorToHSV(pixels[idx], hsv)
            val hBin = ((hsv[0] / 360f) * 16f).toInt().coerceIn(0, 15)
            val sBin = (hsv[1] * 16f).toInt().coerceIn(0, 15)
            val vBin = (hsv[2] * 16f).toInt().coerceIn(0, 15)
            hist[hBin] += 1f
            hist[16 + sBin] += 1f
            hist[32 + vBin] += 1f
            count++
            idx += step
        }
        if (count > 0) {
            val inv = 1f / count
            for (i in hist.indices) hist[i] *= inv
        }
        return hist
    }

    private fun gray(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (r * 30 + g * 59 + b * 11) / 100
    }

    private fun decodeSmall(path: String, maxEdge: Int): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var sample = 1
            val longest = maxOf(opts.outWidth, opts.outHeight)
            while (longest / sample > maxEdge) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(path, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }
}
