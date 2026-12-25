package com.affiliatehub

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

class DetailActivity : Activity() {

    private lateinit var product: Product
    private lateinit var tvProductTitle: TextView
    private lateinit var btnToggleStatus: Button
    private lateinit var tvImageHeader: TextView
    private lateinit var layoutImages: LinearLayout
    private lateinit var tvVideoOrigName: TextView
    private lateinit var tvVideoX2Name: TextView
    private lateinit var btnPlayVideoOrig: Button
    private lateinit var btnPlayVideoX2: Button
    private lateinit var etPrompt: EditText
    private lateinit var etCaption: EditText
    private lateinit var etHashtag: EditText

    private var suppressWatch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)

        val id = intent.getStringExtra(EXTRA_PRODUCT_ID)
        val loaded = id?.let { DataStore.findById(it) }
        if (loaded == null) {
            Toast.makeText(this, "Không tìm thấy cụm sản phẩm", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        product = loaded

        tvProductTitle = findViewById(R.id.tvProductTitle)
        btnToggleStatus = findViewById(R.id.btnToggleStatus)
        tvImageHeader = findViewById(R.id.tvImageHeader)
        layoutImages = findViewById(R.id.layoutImages)
        tvVideoOrigName = findViewById(R.id.tvVideoOrigName)
        tvVideoX2Name = findViewById(R.id.tvVideoX2Name)
        btnPlayVideoOrig = findViewById(R.id.btnPlayVideoOrig)
        btnPlayVideoX2 = findViewById(R.id.btnPlayVideoX2)
        etPrompt = findViewById(R.id.etPrompt)
        etCaption = findViewById(R.id.etCaption)
        etHashtag = findViewById(R.id.etHashtag)

        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }
        tvProductTitle.setOnClickListener { showRenameDialog() }
        btnToggleStatus.setOnClickListener { toggleStatus() }
        findViewById<Button>(R.id.btnAddImage).setOnClickListener { showAddImageDialog() }
        findViewById<Button>(R.id.btnPickVideoOrig).setOnClickListener { showPickVideoDialog(isX2 = false) }
        findViewById<Button>(R.id.btnPickVideoX2).setOnClickListener { showPickVideoDialog(isX2 = true) }
        btnPlayVideoOrig.setOnClickListener { playVideo(product.videoOrig) }
        btnPlayVideoX2.setOnClickListener { playVideo(product.videoX2) }
        findViewById<Button>(R.id.btnPasteParse).setOnClickListener { pasteAndParse() }
        findViewById<Button>(R.id.btnCopyPrompt).setOnClickListener {
            MediaHelper.copyText(this, "Prompt", etPrompt.text.toString())
        }
        findViewById<Button>(R.id.btnCopyCapTag).setOnClickListener {
            product.caption = etCaption.text.toString()
            product.hashtag = etHashtag.text.toString()
            DataStore.upsertProduct(product)
            MediaHelper.copyText(this, "Cap+Tag", product.capTag())
        }
        findViewById<Button>(R.id.btnDeleteProduct).setOnClickListener { showDeleteConfirm() }

        bindUi()
        attachAutoSave()
    }

    private fun bindUi() {
        tvProductTitle.text = product.name
        updateStatusButton()
        renderImages()
        updateVideoUi()

        suppressWatch = true
        etPrompt.setText(product.prompt)
        etCaption.setText(product.caption)
        etHashtag.setText(product.hashtag)
        suppressWatch = false
    }

    private fun attachAutoSave() {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatch) return
                product.prompt = etPrompt.text.toString()
                product.caption = etCaption.text.toString()
                product.hashtag = etHashtag.text.toString()
                DataStore.upsertProduct(product)
            }
        }
        etPrompt.addTextChangedListener(watcher)
        etCaption.addTextChangedListener(watcher)
        etHashtag.addTextChangedListener(watcher)
    }

    private fun updateStatusButton() {
        val isDone = product.status == Product.STATUS_DONE
        btnToggleStatus.text = if (isDone) "Đã đăng" else "Đang làm"
        btnToggleStatus.setTextColor(getColor(if (isDone) R.color.text_primary else R.color.accent))
        btnToggleStatus.setBackgroundResource(if (isDone) R.drawable.bg_badge_on else R.drawable.bg_btn_secondary)
    }

    private fun toggleStatus() {
        if (product.status == Product.STATUS_WORKING) {
            product.status = Product.STATUS_DONE
            product.doneAt = System.currentTimeMillis()
        } else {
            product.status = Product.STATUS_WORKING
            product.doneAt = 0L
        }
        DataStore.upsertProduct(product)
        updateStatusButton()
        Toast.makeText(
            this,
            if (product.status == Product.STATUS_DONE) "Đã chuyển sang Đã đăng" else "Đã chuyển sang Đang làm",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showRenameDialog() {
        val input = EditText(this).apply {
            setText(product.name)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_secondary))
            setPadding(36, 24, 36, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Đổi tên cụm")
            .setView(input)
            .setPositiveButton("Lưu") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    product.name = newName
                    tvProductTitle.text = newName
                    DataStore.upsertProduct(product)
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun renderImages() {
        tvImageHeader.text = "Ảnh sản phẩm (${product.images.size})"
        layoutImages.removeAllViews()
        val sizePx = dp(96)
        val marginPx = dp(8)

        for (path in product.images) {
            val container = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginEnd = marginPx
                }
            }
            val iv = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(getColor(R.color.card_alt))
                setOnClickListener { showFullImage(path) }
            }
            ImageCache.loadThumb(iv, path, 300)

            val btnRemove = TextView(this).apply {
                text = "✕"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(0xAAEF4444.toInt())
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END)
                setOnClickListener { confirmRemoveImage(path) }
            }

            container.addView(iv)
            container.addView(btnRemove)
            layoutImages.addView(container)
        }
    }

    private fun showFullImage(path: String) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener { dialog.dismiss() }
        }
        ImageCache.loadThumb(iv, path, 1400)
        dialog.setContentView(iv)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        dialog.show()
    }

    private fun confirmRemoveImage(path: String) {
        AlertDialog.Builder(this)
            .setTitle("Xóa ảnh này?")
            .setMessage("Ảnh sẽ bị xóa khỏi thư mục ${product.id}.")
            .setPositiveButton("Xóa") { _, _ ->
                product.images.remove(path)
                ImageCache.removeFromCache(path)
                val f = File(path)
                if (f.exists()) f.delete()
                MediaHelper.scanPaths(this, listOf(path))
                DataStore.upsertProduct(product)
                renderImages()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAddImageDialog() {
        val files = MediaHelper.scanScreenshots()
        if (files.isEmpty()) {
            Toast.makeText(this, "Không có ảnh mới trong Screenshots", Toast.LENGTH_SHORT).show()
            return
        }
        val names = files.map { it.name }.toTypedArray()
        val checked = BooleanArray(files.size)
        AlertDialog.Builder(this)
            .setTitle("Thêm ảnh từ Screenshots")
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Thêm") { _, _ ->
                val destDir = DataStore.getProductDir(product.id)
                var count = 0
                files.forEachIndexed { idx, file ->
                    if (checked[idx]) {
                        val moved = MediaHelper.moveFile(this, file, destDir)
                        if (moved != null) {
                            product.images.add(moved.absolutePath)
                            count++
                        }
                    }
                }
                if (count > 0) {
                    DataStore.upsertProduct(product)
                    renderImages()
                    Toast.makeText(this, "Đã thêm $count ảnh", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showPickVideoDialog(isX2: Boolean) {
        val videos = MediaHelper.scanRecentVideos()
        if (videos.isEmpty()) {
            Toast.makeText(this, "Không thấy video trong Download/Movies", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = videos.map { "${it.name} (${it.parentFile?.name ?: ""})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(if (isX2) "Chọn Video x2 (20–30s)" else "Chọn Video gốc (10–15s)")
            .setItems(labels) { _, which ->
                val src = videos[which]
                val destDir = DataStore.getProductDir(product.id)
                val prefix = if (isX2) "x2" else "goc"
                val moved = MediaHelper.moveFile(this, src, destDir, prefix)
                if (moved != null) {
                    if (isX2) {
                        product.videoX2 = moved.absolutePath
                    } else {
                        product.videoOrig = moved.absolutePath
                    }
                    DataStore.upsertProduct(product)
                    updateVideoUi()
                    Toast.makeText(this, "Đã gắn video", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Không thể di chuyển video", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun updateVideoUi() {
        if (product.videoOrig.isNotBlank() && File(product.videoOrig).exists()) {
            tvVideoOrigName.text = File(product.videoOrig).name
            btnPlayVideoOrig.visibility = View.VISIBLE
        } else {
            tvVideoOrigName.text = "Chưa gắn video gốc"
            btnPlayVideoOrig.visibility = View.GONE
        }

        if (product.videoX2.isNotBlank() && File(product.videoX2).exists()) {
            tvVideoX2Name.text = File(product.videoX2).name
            btnPlayVideoX2.visibility = View.VISIBLE
        } else {
            tvVideoX2Name.text = "Chưa gắn video x2"
            btnPlayVideoX2.visibility = View.GONE
        }
    }

    private fun playVideo(path: String) {
        val file = File(path)
        if (!file.exists()) {
            Toast.makeText(this, "File video không tồn tại", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Không tìm thấy trình phát video", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pasteAndParse() {
        val raw = MediaHelper.getClipboardText(this).trim()
        if (raw.isEmpty()) {
            Toast.makeText(this, "Clipboard đang trống", Toast.LENGTH_SHORT).show()
            return
        }
        var parsedPrompt = ""
        var parsedCaption = ""
        val hashtags = mutableListOf<String>()

        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        var section = "caption"
        val promptBuf = mutableListOf<String>()
        val captionBuf = mutableListOf<String>()

        for (line in lines) {
            val lower = line.lowercase()
            when {
                lower.startsWith("prompt:") -> {
                    section = "prompt"
                    val rest = line.substringAfter(":").trim()
                    if (rest.isNotEmpty()) promptBuf.add(rest)
                }
                lower.startsWith("caption:") -> {
                    section = "caption"
                    val rest = line.substringAfter(":").trim()
                    if (rest.isNotEmpty()) captionBuf.add(rest)
                }
                lower.startsWith("hashtag:") || lower.startsWith("hashtags:") -> {
                    section = "hashtag"
                    val rest = line.substringAfter(":").trim()
                    if (rest.isNotEmpty()) hashtags.add(rest)
                }
                line.startsWith("#") -> {
                    hashtags.add(line)
                }
                section == "prompt" -> promptBuf.add(line)
                section == "hashtag" -> hashtags.add(line)
                else -> captionBuf.add(line)
            }
        }

        parsedPrompt = promptBuf.joinToString("\n")
        parsedCaption = captionBuf.joinToString("\n")
        val parsedTags = hashtags.joinToString(" ")

        suppressWatch = true
        if (parsedPrompt.isNotEmpty()) etPrompt.setText(parsedPrompt)
        if (parsedCaption.isNotEmpty()) etCaption.setText(parsedCaption)
        if (parsedTags.isNotEmpty()) etHashtag.setText(parsedTags)
        suppressWatch = false

        product.prompt = etPrompt.text.toString()
        product.caption = etCaption.text.toString()
        product.hashtag = etHashtag.text.toString()
        DataStore.upsertProduct(product)
        Toast.makeText(this, "Đã dán & tự tách nội dung", Toast.LENGTH_SHORT).show()
    }

    private fun showDeleteConfirm() {
        val imgCount = product.images.size
        val vidCount = (if (product.hasOrig()) 1 else 0) + (if (product.hasX2()) 1 else 0)
        AlertDialog.Builder(this)
            .setTitle("Xóa nguyên cụm ${product.id}?")
            .setMessage("Sẽ xóa vĩnh viễn $imgCount ảnh và $vidCount video trong /sdcard/AffiliateHub/${product.id}/.")
            .setPositiveButton("Xóa sạch") { _, _ ->
                val dir = File(DataStore.rootDir, product.id)
                val pathsToScan = mutableListOf<String>()
                if (dir.exists()) {
                    dir.walkBottomUp().forEach {
                        pathsToScan.add(it.absolutePath)
                        it.delete()
                    }
                }
                product.images.forEach { ImageCache.removeFromCache(it) }
                DataStore.deleteProduct(product.id)
                MediaHelper.scanPaths(this, pathsToScan)
                Toast.makeText(this, "Đã xóa sạch ${product.id}", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PRODUCT_ID = "product_id"
    }
}
