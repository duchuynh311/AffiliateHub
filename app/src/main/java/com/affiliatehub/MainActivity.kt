package com.affiliatehub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var layoutPermission: LinearLayout
    private lateinit var layoutContent: LinearLayout
    private lateinit var tabWorking: TextView
    private lateinit var tabDone: TextView
    private lateinit var bannerScreenshots: LinearLayout
    private lateinit var tvScreenshotCount: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var listProducts: ListView
    private lateinit var btnAddManual: Button

    private lateinit var adapter: ProductAdapter
    private var isDoneTab = false
    private var allProducts = mutableListOf<Product>()
    private var cachedScreenshots: List<File> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        layoutPermission = findViewById(R.id.layoutPermission)
        layoutContent = findViewById(R.id.layoutContent)
        tabWorking = findViewById(R.id.tabWorking)
        tabDone = findViewById(R.id.tabDone)
        bannerScreenshots = findViewById(R.id.bannerScreenshots)
        tvScreenshotCount = findViewById(R.id.tvScreenshotCount)
        tvEmpty = findViewById(R.id.tvEmpty)
        listProducts = findViewById(R.id.listProducts)
        btnAddManual = findViewById(R.id.btnAddManual)

        adapter = ProductAdapter(this, emptyList(), false)
        listProducts.adapter = adapter

        findViewById<Button>(R.id.btnGrantPermission).setOnClickListener {
            openAllFilesSettings()
        }

        tabWorking.setOnClickListener {
            if (isDoneTab) {
                isDoneTab = false
                updateTabs()
                renderList()
            }
        }

        tabDone.setOnClickListener {
            if (!isDoneTab) {
                isDoneTab = true
                updateTabs()
                renderList()
            }
        }

        bannerScreenshots.setOnClickListener {
            startActivity(Intent(this, InboxActivity::class.java))
        }
        btnAddManual.setOnClickListener {
            startActivity(Intent(this, InboxActivity::class.java))
        }

        listProducts.setOnItemClickListener { _, _, position, _ ->
            val product = adapter.getItem(position)
            val intent = Intent(this, DetailActivity::class.java)
            intent.putExtra(DetailActivity.EXTRA_PRODUCT_ID, product.id)
            startActivity(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasStoragePermission()) {
            layoutPermission.visibility = View.GONE
            layoutContent.visibility = View.VISIBLE
            btnAddManual.visibility = View.VISIBLE
            DataStore.ensureDirs()
            refreshAll()
        } else {
            layoutPermission.visibility = View.VISIBLE
            layoutContent.visibility = View.GONE
            btnAddManual.visibility = View.GONE
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    private fun openAllFilesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    private fun refreshAll() {
        allProducts = DataStore.loadProducts()
        cachedScreenshots = MediaHelper.scanScreenshots()
        updateTabs()
        renderList()
    }

    private fun updateTabs() {
        if (!isDoneTab) {
            tabWorking.setBackgroundResource(R.drawable.bg_tab_active)
            tabWorking.setTextColor(getColor(R.color.bg))
            tabDone.setBackgroundResource(R.drawable.bg_tab_inactive)
            tabDone.setTextColor(getColor(R.color.text_secondary))
        } else {
            tabDone.setBackgroundResource(R.drawable.bg_tab_active)
            tabDone.setTextColor(getColor(R.color.bg))
            tabWorking.setBackgroundResource(R.drawable.bg_tab_inactive)
            tabWorking.setTextColor(getColor(R.color.text_secondary))
        }
    }

    private fun renderList() {
        val targetStatus = if (isDoneTab) Product.STATUS_DONE else Product.STATUS_WORKING
        val filtered = allProducts.filter { it.status == targetStatus }
            .sortedByDescending { if (isDoneTab) it.doneAt else it.createdAt }

        if (!isDoneTab && cachedScreenshots.isNotEmpty()) {
            bannerScreenshots.visibility = View.VISIBLE
            tvScreenshotCount.text = "Ảnh màn hình mới (${cachedScreenshots.size})"
        } else {
            bannerScreenshots.visibility = View.GONE
        }

        tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
        tvEmpty.text = if (isDoneTab) "Chưa có cụm nào đã đăng." else "Chưa có cụm nào đang làm."
        adapter.updateData(filtered, isDoneTab)
    }

    private fun showScreenshotGroupsDialog() {
        val groups = MediaHelper.groupScreenshots(cachedScreenshots)
        if (groups.isEmpty()) {
            Toast.makeText(this, "Không có ảnh màn hình mới", Toast.LENGTH_SHORT).show()
            return
        }
        val timeFmt = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault())
        val labels = groups.mapIndexed { idx, g ->
            val time = timeFmt.format(Date(g.first().lastModified()))
            "Nhóm ${idx + 1}: ${g.size} ảnh ($time)"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Chọn nhóm ảnh màn hình (<3 phút)")
            .setItems(labels) { _, which ->
                createProductFromFiles(groups[which])
            }
            .setNeutralButton("Tự chọn lẻ") { _, _ ->
                showManualPickDialog()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showManualPickDialog() {
        val files = MediaHelper.scanScreenshots()
        if (files.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Tạo cụm trống?")
                .setMessage("Không thấy ảnh trong /sdcard/Pictures/Screenshots. Tạo cụm sản phẩm mới trống?")
                .setPositiveButton("Tạo") { _, _ ->
                    createProductFromFiles(emptyList())
                }
                .setNegativeButton("Hủy", null)
                .show()
            return
        }
        val names = files.map { it.name }.toTypedArray()
        val checked = BooleanArray(files.size)

        AlertDialog.Builder(this)
            .setTitle("Chọn ảnh màn hình")
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("Tạo cụm") { _, _ ->
                val selected = files.filterIndexed { index, _ -> checked[index] }
                createProductFromFiles(selected)
            }
            .setNeutralButton("Tạo trống") { _, _ ->
                createProductFromFiles(emptyList())
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun createProductFromFiles(files: List<File>) {
        val id = DataStore.nextProductId(allProducts)
        val destDir = DataStore.getProductDir(id)
        val movedPaths = mutableListOf<String>()

        for (file in files) {
            val moved = MediaHelper.moveFile(this, file, destDir)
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
        refreshAll()

        val intent = Intent(this, DetailActivity::class.java)
        intent.putExtra(DetailActivity.EXTRA_PRODUCT_ID, id)
        startActivity(intent)
    }
}
