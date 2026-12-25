package com.affiliatehub

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaScannerConnection
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object MediaHelper {
    private val screenshotDir = File("/sdcard/Pictures/Screenshots")
    private val videoDirs = listOf(File("/sdcard/Download"), File("/sdcard/Movies"))
    private val imageExts = setOf("jpg", "jpeg", "png", "webp")
    private val videoExts = setOf("mp4", "mov", "mkv", "avi", "webm")

    // Only scan /sdcard/Pictures/Screenshots (ignore /sdcard/DCIM/Camera completely)
    fun scanScreenshots(): List<File> {
        if (!screenshotDir.exists() || !screenshotDir.isDirectory) return emptyList()
        return screenshotDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in imageExts && !it.name.startsWith(".") }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    // Group screenshots taken within 3 minutes of each other
    fun groupScreenshots(files: List<File>, windowMs: Long = 3 * 60 * 1000L): List<List<File>> {
        if (files.isEmpty()) return emptyList()
        val sorted = files.sortedByDescending { it.lastModified() }
        val groups = mutableListOf<MutableList<File>>()
        for (f in sorted) {
            val lastGroup = groups.lastOrNull()
            if (lastGroup == null || kotlin.math.abs(lastGroup.last().lastModified() - f.lastModified()) > windowMs) {
                groups.add(mutableListOf(f))
            } else {
                lastGroup.add(f)
            }
        }
        return groups
    }

    fun scanRecentVideos(limit: Int = 30): List<File> {
        val result = mutableListOf<File>()
        for (dir in videoDirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            dir.listFiles()
                ?.filter { it.isFile && it.extension.lowercase() in videoExts && !it.name.startsWith(".") }
                ?.let { result.addAll(it) }
        }
        return result.sortedByDescending { it.lastModified() }.take(limit)
    }

    fun moveFile(context: Context, src: File, destDir: File, prefix: String = ""): File? {
        if (!src.exists()) return null
        if (!destDir.exists()) destDir.mkdirs()
        val targetName = if (prefix.isNotEmpty()) "${prefix}_${src.name}" else src.name
        var dest = File(destDir, targetName)
        if (dest.exists()) {
            dest = File(destDir, "${prefix}${System.currentTimeMillis()}_${src.name}")
        }
        val moved = try {
            if (src.renameTo(dest)) {
                true
            } else {
                FileInputStream(src).use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                    }
                }
                src.delete()
            }
        } catch (_: Exception) {
            false
        }
        if (moved) {
            scanPaths(context, listOf(src.absolutePath, dest.absolutePath))
            return dest
        }
        return null
    }

    fun scanPaths(context: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
    }

    fun copyText(context: Context, label: String, text: String) {
        if (text.isBlank()) {
            Toast.makeText(context, "Chưa có nội dung để copy", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "Đã copy", Toast.LENGTH_SHORT).show()
    }

    fun getClipboardText(context: Context): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0).coerceToText(context)?.toString() ?: ""
    }
}
