package com.affiliatehub

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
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

        loadAndAnalyze()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun loadAndAnalyze() {
        tvSubtitle.text = "Đang so khớp sản phẩm bằng AI mini..."
        layoutGroups.removeAllViews()
        tileBadges.clear()
        tileContainers.clear()
        selectedPaths.clear()
        updateSelectionUi()

        executor.execute {
            val screenshots = MediaHelper.scanScreenshots()
            val groups = ImageMatcher.groupByVisualSimilarity(screenshots)
            mainHandler.post {
                currentGroups = groups
                renderGroups(groups, screenshots.size)
            }
        }
    }

    private fun renderGroups(groups: List<ImageMatcher.SuggestedGroup>, totalFiles: Int) {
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

        tvSubtitle.text = "$totalFiles ảnh → tự tách thành ${groups.size} nhóm gợi ý"
        val timeFmt = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())

        groups.forEachIndexed { idx, group ->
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

            val firstTime = timeFmt.format(Date(group.files.first().lastModified()))
            val title = if (group.files.size > 1) {
                "Nhóm ${idx + 1} · ${group.files.size} ảnh (${group.avgSimilarity}% giống)"
            } else {
                "Ảnh lẻ ${idx + 1} · $firstTime"
            }

            val tvTitle = TextView(this).apply {
                text = title
                setTextColor(getColor(R.color.text_primary))
                textSize = 13f
                setTypeface(null, android.graphics.Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            header.addView(tvTitle)

            if (group.files.size > 1) {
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
                        group.files.forEach { selectedPaths.add(it.absolutePath) }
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

            for (file in group.files) {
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
