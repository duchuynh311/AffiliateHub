package com.affiliatehub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Zero-dependency Gemini Vision helper using native HttpURLConnection + org.json.
 * Sends small compressed thumbnails (<= 512px) in a single request to accurately
 * group screenshots by actual product AND suggest short Vietnamese product names.
 */
object GeminiHelper {
    private const val PREFS_NAME = "affiliatehub_ai"
    private const val KEY_API = "gemini_api_key"
    private const val MODEL = "gemini-2.0-flash"

    data class AiGroup(
        val name: String,
        val files: List<File>
    )

    fun getApiKey(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_API, "")?.trim() ?: ""
    }

    fun setApiKey(context: Context, key: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_API, key.trim()).apply()
    }

    fun hasApiKey(context: Context): Boolean = getApiKey(context).isNotBlank()

    /**
     * Calls Gemini Vision to group up to 20 screenshots by actual product.
     * Throws Exception with a short Vietnamese message on failure.
     */
    fun groupScreenshotsWithAi(context: Context, files: List<File>): List<AiGroup> {
        val apiKey = getApiKey(context)
        if (apiKey.isBlank()) throw IllegalStateException("Chưa nhập Gemini API key")
        val target = files.take(20)
        if (target.isEmpty()) return emptyList()

        val parts = JSONArray()
        val prompt = """
            Bạn là trợ lý phân loại ảnh sản phẩm affiliate.
            Tôi gửi ${target.size} ảnh được đánh số từ 0 đến ${target.size - 1}.
            Hãy đọc nội dung từng ảnh và gom các ảnh CHỤP CÙNG MỘT SẢN PHẨM vào cùng 1 nhóm (dù khác góc chụp, khác ánh sáng hay có chữ UI khác nhau).
            Các sản phẩm KHÁC NHAU tuyệt đối phải tách nhóm riêng.
            Đặt tên ngắn gọn bằng tiếng Việt (3–6 từ) cho từng sản phẩm.

            Chỉ trả về JSON đúng cấu trúc sau, không giải thích thêm:
            {"groups":[{"name":"Tên sản phẩm ngắn","indices":[0,1]}]}
        """.trimIndent()
        parts.put(JSONObject().put("text", prompt))

        target.forEachIndexed { idx, file ->
            val b64 = encodeThumbBase64(file, 512) ?: return@forEachIndexed
            parts.put(JSONObject().put("text", "Ảnh $idx:"))
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)
                )
            )
        }

        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(JSONObject().put("parts", parts))
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.1)
                    .put("responseMimeType", "application/json")
            )

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent?key=$apiKey")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        }

        conn.outputStream.use { os ->
            os.write(body.toString().toByteArray(Charsets.UTF_8))
        }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val respText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
        conn.disconnect()

        if (code !in 200..299) {
            throw RuntimeException("Lỗi Gemini API ($code)")
        }

        val root = JSONObject(respText)
        val text = root
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val parsed = JSONObject(text)
        val groupsArr = parsed.getJSONArray("groups")
        val used = mutableSetOf<Int>()
        val result = mutableListOf<AiGroup>()

        for (i in 0 until groupsArr.length()) {
            val g = groupsArr.getJSONObject(i)
            val name = g.optString("name", "Sản phẩm ${i + 1}").trim().ifEmpty { "Sản phẩm ${i + 1}" }
            val idxArr = g.optJSONArray("indices") ?: JSONArray()
            val groupFiles = mutableListOf<File>()
            for (j in 0 until idxArr.length()) {
                val idx = idxArr.optInt(j, -1)
                if (idx in target.indices && used.add(idx)) {
                    groupFiles.add(target[idx])
                }
            }
            if (groupFiles.isNotEmpty()) {
                result.add(AiGroup(name, groupFiles))
            }
        }

        // Any leftover ungrouped images
        val leftover = target.filterIndexed { idx, _ -> idx !in used }
        for (f in leftover) {
            result.add(AiGroup("Ảnh chưa rõ nhóm", listOf(f)))
        }
        return result
    }

    private fun encodeThumbBase64(file: File, maxEdge: Int): String? {
        return try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, opts)
            var sample = 1
            val longest = maxOf(opts.outWidth, opts.outHeight)
            while (longest / sample > maxEdge) sample *= 2
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 72, out)
            bmp.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }
}
