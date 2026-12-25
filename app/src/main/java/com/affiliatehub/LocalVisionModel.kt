package com.affiliatehub

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.util.Collections
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 100% Local / Offline deep-learning visual embedding matcher powered by ONNX Runtime.
 * Uses DINOv2-base (~346 MB ONNX) stored at /sdcard/AffiliateHub/models/dinov2_base.onnx.
 * No API key, no internet required after the one-time model download.
 */
object LocalVisionModel {
    val modelDir = File(DataStore.rootDir, "models")
    val modelFile = File(modelDir, "dinov2_base.onnx")

    // Public Hugging Face ONNX export of facebook/dinov2-base (gold standard for same-object matching)
    const val DEFAULT_MODEL_URL =
        "https://huggingface.co/Xenova/dinov2-base/resolve/main/onnx/model.onnx"

    private const val INPUT_SIZE = 224
    private const val SIMILARITY_THRESHOLD = 0.78f

    private val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val std = floatArrayOf(0.229f, 0.224f, 0.225f)

    @Volatile
    private var env: OrtEnvironment? = null

    @Volatile
    private var session: OrtSession? = null

    data class EmbeddedFile(
        val file: File,
        val embedding: FloatArray
    )

    data class Group(
        val files: List<File>,
        val avgSimilarity: Int
    )

    fun isModelReady(): Boolean = modelFile.exists() && modelFile.length() > 10_000_000L

    fun getModelSizeMb(): Long = if (modelFile.exists()) modelFile.length() / (1024 * 1024) else 0L

    fun downloadModel(
        urlStr: String = DEFAULT_MODEL_URL,
        onProgress: (percent: Int, downloadedMb: Long, totalMb: Long) -> Unit
    ) {
        if (!modelDir.exists()) modelDir.mkdirs()
        val tempFile = File(modelDir, "dinov2_base.onnx.part")
        if (tempFile.exists()) tempFile.delete()

        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw RuntimeException("HTTP $code")
        }

        val totalBytes = conn.contentLengthLong
        val totalMb = if (totalBytes > 0) totalBytes / (1024 * 1024) else 0L
        var downloaded = 0L
        var lastPct = -1

        conn.inputStream.use { input ->
            FileOutputStream(tempFile).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    val pct = if (totalBytes > 0) ((downloaded * 100) / totalBytes).toInt() else 0
                    if (pct != lastPct) {
                        lastPct = pct
                        onProgress(pct, downloaded / (1024 * 1024), totalMb)
                    }
                }
            }
        }
        conn.disconnect()

        if (modelFile.exists()) modelFile.delete()
        if (!tempFile.renameTo(modelFile)) {
            throw RuntimeException("Không thể lưu file model")
        }
        // Reset cached session so next run loads the new model
        close()
    }

    @Synchronized
    private fun getSession(): OrtSession {
        session?.let { return it }
        val e = env ?: OrtEnvironment.getEnvironment().also { env = it }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val s = e.createSession(modelFile.absolutePath, opts)
        session = s
        return s
    }

    fun groupByEmbeddings(
        files: List<File>,
        threshold: Float = SIMILARITY_THRESHOLD,
        onStep: ((done: Int, total: Int) -> Unit)? = null
    ): List<Group> {
        if (files.isEmpty()) return emptyList()
        val e = OrtEnvironment.getEnvironment()
        val s = getSession()
        val inputName = s.inputNames.iterator().next()

        val embedded = mutableListOf<EmbeddedFile>()
        files.forEachIndexed { idx, file ->
            val vec = extractEmbedding(e, s, inputName, file)
            if (vec != null) {
                embedded.add(EmbeddedFile(file, vec))
            }
            onStep?.invoke(idx + 1, files.size)
        }

        val used = BooleanArray(embedded.size)
        val groups = mutableListOf<Group>()

        for (i in embedded.indices) {
            if (used[i]) continue
            used[i] = true
            val members = mutableListOf(embedded[i].file)
            val scores = mutableListOf<Float>()

            for (j in i + 1 until embedded.size) {
                if (used[j]) continue
                val sim = cosineSimilarity(embedded[i].embedding, embedded[j].embedding)
                if (sim >= threshold) {
                    used[j] = true
                    members.add(embedded[j].file)
                    scores.add(sim)
                }
            }
            val avg = if (scores.isEmpty()) 100 else (scores.average() * 100).toInt()
            groups.add(Group(members, avg))
        }
        return groups
    }

    private fun extractEmbedding(
        e: OrtEnvironment,
        s: OrtSession,
        inputName: String,
        file: File
    ): FloatArray? {
        val raw = decodeSmall(file.absolutePath, 448) ?: return null
        return try {
            // Center-crop to focus on the product, ignoring status bar / nav bar
            val xStart = (raw.width * 0.08f).toInt()
            val yStart = (raw.height * 0.14f).toInt()
            val cw = (raw.width * 0.84f).toInt().coerceAtLeast(32)
            val ch = (raw.height * 0.66f).toInt().coerceAtLeast(32)
            val cropped = Bitmap.createBitmap(
                raw,
                xStart.coerceIn(0, raw.width - 1),
                yStart.coerceIn(0, raw.height - 1),
                min(cw, raw.width - xStart.coerceIn(0, raw.width - 1)),
                min(ch, raw.height - yStart.coerceIn(0, raw.height - 1))
            )
            val scaled = Bitmap.createScaledBitmap(cropped, INPUT_SIZE, INPUT_SIZE, true)
            if (cropped != raw) cropped.recycle()
            raw.recycle()

            val buffer = FloatBuffer.allocate(1 * 3 * INPUT_SIZE * INPUT_SIZE)
            val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
            scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            scaled.recycle()

            // NCHW layout normalized with ImageNet mean/std
            for (c in 0..2) {
                for (i in pixels.indices) {
                    val p = pixels[i]
                    val v = when (c) {
                        0 -> ((p shr 16) and 0xFF) / 255f
                        1 -> ((p shr 8) and 0xFF) / 255f
                        else -> (p and 0xFF) / 255f
                    }
                    buffer.put((v - mean[c]) / std[c])
                }
            }
            buffer.rewind()

            val shape = longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            val tensor = OnnxTensor.createTensor(e, buffer, shape)
            val result = s.run(Collections.singletonMap(inputName, tensor))
            val outTensor = result[0] as OnnxTensor
            val floatBuf = outTensor.floatBuffer
            val total = floatBuf.remaining()

            // DINOv2 outputs [1, seq_len, hidden] or [1, hidden] — take CLS token (first 768 floats)
            val hidden = min(768, total)
            val vec = FloatArray(hidden)
            floatBuf.get(vec, 0, hidden)

            tensor.close()
            result.close()
            l2Normalize(vec)
        } catch (_: Exception) {
            try {
                raw.recycle()
            } catch (_: Exception) {
            }
            null
        }
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var sumSq = 0f
        for (v in vec) sumSq += v * v
        val norm = sqrt(sumSq).coerceAtLeast(1e-8f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        val n = min(a.size, b.size)
        var dot = 0f
        for (i in 0 until n) dot += a[i] * b[i]
        return dot.coerceIn(-1f, 1f)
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
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, decodeOpts)
        } catch (_: Exception) {
            null
        }
    }

    fun close() {
        try {
            session?.close()
        } catch (_: Exception) {
        }
        session = null
    }
}
