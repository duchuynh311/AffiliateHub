package com.affiliatehub

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.widget.EditText
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class InboxActivity : Activity() {

    private lateinit var tvSubtitle: TextView
    private lateinit var layoutGroups: LinearLayout
    private lateinit var btnCreateCluster: Button
    private lateinit var btnClearSelection: Button

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val selectedPaths = linkedSetOf<String>()
    private val tileBadges = mutableMapOf<String, TextView>()
    private val tileContainers = mutableMapOf<String, FrameLayout>()
    private var currentGroups: List<ImageMatcher.SuggestedGroup> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_inbox)

        tvSubtitle = findViewById(R.id.tvInboxSubtitle)
        layoutGroups = findViewById(R.id.layoutGroups)
        btnCreateCluster = findViewById(R.id.btnCreateCluster)
        btnClearSelection = findViewById(R.id.btnClearSelection)

        findViewById<Button>(R.id.btnInboxBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnAiKey).setOnClickListener { showAiKeyDialog() }
        findViewById<Button>(R.id.btnRescan).setOnClickListener { loadAndAnalyze() }

        btnClearSelection.setOnClickListener {
            selectedPaths.clear()
            updateSelectionUi()
        }

        btnCreateCluster.setOnClickListener {
            if (selectedPaths.isEmpty()) {
                Toast.makeText(this, "Hãy chạm chọn ít nhất 1 ảnh", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            createProductFromSelected()
        }

        updateAiButtonLabel()
        loadAndAnalyze()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun updateAiButtonLabel() {
        val btn = findViewById<Button>(R.id.btnAiKey)
        if (LocalVisionModel.isModelReady()) {
            btn.text = "DINOv2 ✓"
            btn.setTextColor(getColor(R.color.accent))
        } else {
            btn.text = "Tải AI"
            btn.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun showAiKeyDialog() {
        val ready = LocalVisionModel.isModelReady()
        val msg = if (ready) {
            "Model AI Local DINOv2-base (${LocalVisionModel.getModelSizeMb()} MB) đã sẵn sàng tại /sdcard/AffiliateHub/models/.\n\nChạy 100% offline, không cần API key."
        } else {
            "Tải model AI Local mạnh facebook/dinov2-base (~346 MB ONNX) về máy 1 lần để phân loại chính xác cùng sản phẩm dù khác góc chụp.\n\nChạy 100% offline, không cần API key."
        }

        val builder = AlertDialog.Builder(this)
            .setTitle("AI Local (DINOv2-base)")
            .setMessage(msg)
            .setNegativeButton("Đóng", null)

        if (ready) {
            builder.setPositiveButton("Quét bằng DINOv2") { _, _ -> loadAndAnalyze() }
            builder.setNeutralButton("Xóa model") { _, _ ->
                LocalVisionModel.close()
                LocalVisionModel.modelFile.delete()
                updateAiButtonLabel()
                Toast.makeText(this, "Đã xóa file model", Toast.LENGTH_SHORT).show()
            }
        } else {
            builder.setPositiveButton("Tải ngay (~346 MB)") { _, _ ->
                startModelDownload()
            }
        }
        builder.show()
    }

    private fun startModelDownload() {
        tvSubtitle.text = "Đang tải DINOv2-base... 0%"
        val btn = findViewById<Button>(R.id.btnAiKey)
        btn.isEnabled = false
        Toast.makeText(this, "Bắt đầu tải model AI Local (~346 MB)...", Toast.LENGTH_SHORT).show()

        executor.execute {
            try {
                LocalVisionModel.downloadModel { pct, downMb, totalMb ->
                    mainHandler.post {
                        tvSubtitle.text = if (totalMb > 0) {
                            "Đang tải DINOv2: $pct% ($downMb/$totalMb MB)"
                        } else {
                            "Đang tải DINOv2: $downMb MB"
                        }
                    }
                }
                mainHandler.post {
                    btn.isEnabled = true
                    updateAiButtonLabel()
                    Toast.makeText(this, "Tải xong DINOv2-base!", Toast.LENGTH_SHORT).show()
                    loadAndAnalyze()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    btn.isEnabled = true
                    tvSubtitle.text = "Tải lỗi: ${e.message}"
                    Toast.makeText(this, "Lỗi tải model: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun loadAndAnalyze() {
        val useDino = LocalVisionModel.isModelReady()
        tvSubtitle.text = if (useDino) "DINOv2 đang đọc ảnh..." else "Đang so khớp local..."
        layoutGroups.removeAllViews()
        tileBadges.clear()
        tileContainers.clear()
        selectedPaths.clear()
        updateSelectionUi()

        executor.execute {
            val screenshots = MediaHelper.scanScreenshots()
            var modeLabel = "Local"
            val groups: List<Pair<String, List<File>>> = if (useDino && screenshots.isNotEmpty()) {
                try {
                    val dinoGroups = LocalVisionModel.groupByEmbeddings(screenshots) { done, total ->
                        mainHandler.post {
                            tvSubtitle.text = "DINOv2 đang phân tích $done/$total ảnh..."
                        }
                    }
                    modeLabel = "DINOv2 AI"
                    dinoGroups.mapIndexed { i, g ->
                        val title = if (g.files.size > 1) "Nhóm ${i + 1} (${g.avgSimilarity}% giống)" else "Ảnh lẻ ${i + 1}"
                        title to g.files
                    }
                } catch (e: Exception) {
                    mainHandler.post {
                        Toast.makeText(
                            this,
                            "DINOv2 lỗi (${e.message}), dùng bộ local nhẹ",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    ImageMatcher.groupByVisualSimilarity(screenshots).mapIndexed { i, g ->
                        val title = if (g.files.size > 1) "Nhóm ${i + 1} (${g.avgSimilarity}% giống)" else "Ảnh lẻ ${i + 1}"
                        title to g.files
                    }
                }
            } else {
                ImageMatcher.groupByVisualSimilarity(screenshots).mapIndexed { i, g ->
                    val title = if (g.files.size > 1) "Nhóm ${i + 1} (${g.avgSimilarity}% giống)" else "Ảnh lẻ ${i + 1}"
                    title to g.files
                }
            }
            mainHandler.post {
                renderNamedGroups(groups, screenshots.size, modeLabel)
            }
        }
    }

    private fun renderNamedGroups(
        groups: List<Pair<String, List<File>>>,
        totalFiles: Int,
        modeLabel: String
    ) {
        layoutGroups.removeAllViews()
        tileBadges.clear()
        tileContainers.clear()

        if (totalFiles == 0) {
            tvSubtitle.text = "Không có ảnh màn hình mới"
            val empty = TextView(this).apply {
                text = "Thư mục /sdcard/Pictures/Screenshots đang trống.\nChụp ảnh sản phẩm rồi bấm Quét lại."
                setTextColor(getColor(R.color.text_secondary))
                gravity = Gravity.CENTER
                textSize = 14f
                setPadding(dp(16), dp(48), dp(16), dp(16))
            }
            layoutGroups.addView(empty)
            return
        }

        tvSubtitle.text = "$modeLabel · $totalFiles ảnh → ${groups.size} nhóm sản phẩm"

        groups.forEach { (groupName, groupFiles) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(10)
                }
            }

            // Group header
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val tvTitle = TextView(this).apply {
                text = "$groupName · ${groupFiles.size} ảnh"
                setTextColor(getColor(R.color.text_primary))
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            header.addView(tvTitle)

            if (groupFiles.size > 1) {
                val btnPickGroup = Button(this).apply {
                    text = "Chọn nhóm"
                    isAllCaps = false
                    textSize = 11f
                    setTextColor(getColor(R.color.bg))
                    setBackgroundResource(R.drawable.bg_btn_primary)
                    setPadding(dp(10), 0, dp(10), 0)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        dp(30)
                    )
                    setOnClickListener {
                        selectedPaths.clear()
                        groupFiles.forEach { selectedPaths.add(it.absolutePath) }
                        updateSelectionUi()
                    }
                }
                header.addView(btnPickGroup)
            }
            card.addView(header)

            val hint = TextView(this).apply {
                text = "Chạm để chọn · Giữ lâu để xem phóng to"
                setTextColor(getColor(R.color.text_secondary))
                textSize = 11f
                setPadding(0, dp(2), 0, dp(8))
            }
            card.addView(hint)

            // Horizontal thumbnail strip
            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            for (file in groupFiles) {
                val path = file.absolutePath
                val container = FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(108), dp(140)).apply {
                        marginEnd = dp(8)
                    }
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    setOnClickListener { toggleSelect(path) }
                    setOnLongClickListener {
                        showFullPreview(path)
                        true
                    }
                }

                val iv = ImageView(this).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(getColor(R.color.card_alt))
                }
                ImageCache.loadThumb(iv, path, 320)

                val badge = TextView(this).apply {
                    text = ""
                    textSize = 12f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(getColor(R.color.bg))
                    layoutParams = FrameLayout.LayoutParams(
                        dp(24),
                        dp(24),
                        Gravity.TOP or Gravity.END
                    ).apply {
                        topMargin = dp(4)
                        marginEnd = dp(4)
                    }
                }

                container.addView(iv)
                container.addView(badge)
                row.addView(container)

                tileBadges[path] = badge
                tileContainers[path] = container
            }

            hScroll.addView(row)
            card.addView(hScroll)
            layoutGroups.addView(card)
        }

        updateSelectionUi()
    }

    private fun toggleSelect(path: String) {
        if (!selectedPaths.add(path)) {
            selectedPaths.remove(path)
        }
        updateSelectionUi()
    }

    private fun updateSelectionUi() {
        val count = selectedPaths.size
        btnCreateCluster.text = if (count > 0) {
            "Tạo cụm SP ($count ảnh)"
        } else {
            "Chọn ảnh để tạo cụm"
        }
        btnCreateCluster.alpha = if (count > 0) 1f else 0.6f
        btnClearSelection.isEnabled = count > 0
        btnClearSelection.alpha = if (count > 0) 1f else 0.5f

        val selectedOrder = selectedPaths.toList()
        for ((path, container) in tileContainers) {
            val idx = selectedOrder.indexOf(path)
            val isSel = idx >= 0
            val border = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(8).toFloat()
                setStroke(
                    if (isSel) dp(3) else dp(1),
                    if (isSel) getColor(R.color.accent) else getColor(R.color.border)
                )
            }
            container.background = border

            val badge = tileBadges[path] ?: continue
            if (isSel) {
                badge.text = "${idx + 1}"
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(getColor(R.color.accent))
                }
                badge.background = bg
            } else {
                badge.text = ""
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x66000000)
                    setStroke(dp(1), Color.WHITE)
                }
                badge.background = bg
            }
        }
    }

    private fun showFullPreview(path: String) {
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

    private fun createProductFromSelected() {
        val allProducts = DataStore.loadProducts()
        val id = DataStore.nextProductId(allProducts)
        val destDir = DataStore.getProductDir(id)
        val movedPaths = mutableListOf<String>()

        for (path in selectedPaths) {
            val moved = MediaHelper.moveFile(this, File(path), destDir)
            if (moved != null) movedPaths.add(moved.absolutePath)
        }

        val product = Product(
            id = id,
            name = id,
            status = Product.STATUS_WORKING,
            images = movedPaths
        )
        DataStore.upsertProduct(product)
        Toast.makeText(this, "Đã tạo $id (${movedPaths.size} ảnh)", Toast.LENGTH_SHORT).show()

        // If no more screenshots remain, jump straight to the new product; otherwise refresh inbox
        val remaining = MediaHelper.scanScreenshots()
        if (remaining.isEmpty()) {
            val intent = Intent(this, DetailActivity::class.java)
            intent.putExtra(DetailActivity.EXTRA_PRODUCT_ID, id)
            startActivity(intent)
            finish()
        } else {
            loadAndAnalyze()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
