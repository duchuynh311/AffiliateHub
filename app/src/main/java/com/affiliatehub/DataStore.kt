package com.affiliatehub

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object DataStore {
    val rootDir = File("/sdcard/AffiliateHub")
    private val dataFile = File(rootDir, "data.json")
    private val nomediaFile = File(rootDir, ".nomedia")

    fun ensureDirs() {
        if (!rootDir.exists()) {
            rootDir.mkdirs()
        }
        // Only create .nomedia inside /sdcard/AffiliateHub/
        if (!nomediaFile.exists()) {
            try {
                nomediaFile.createNewFile()
            } catch (_: Exception) {
            }
        }
    }

    fun getProductDir(id: String): File {
        ensureDirs()
        val dir = File(rootDir, id)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun loadProducts(): MutableList<Product> {
        ensureDirs()
        val list = mutableListOf<Product>()
        if (!dataFile.exists()) return list
        return try {
            val json = JSONObject(dataFile.readText(Charsets.UTF_8))
            val arr = json.optJSONArray("products") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val imgs = mutableListOf<String>()
                val imgArr = o.optJSONArray("images") ?: JSONArray()
                for (j in 0 until imgArr.length()) {
                    imgs.add(imgArr.getString(j))
                }
                list.add(
                    Product(
                        id = o.optString("id"),
                        name = o.optString("name", o.optString("id")),
                        status = o.optString("status", Product.STATUS_WORKING),
                        images = imgs,
                        videoOrig = o.optString("videoOrig", ""),
                        videoX2 = o.optString("videoX2", ""),
                        prompt = o.optString("prompt", ""),
                        caption = o.optString("caption", ""),
                        hashtag = o.optString("hashtag", ""),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        doneAt = o.optLong("doneAt", 0L)
                    )
                )
            }
            list
        } catch (_: Exception) {
            list
        }
    }

    fun saveProducts(products: List<Product>) {
        ensureDirs()
        val arr = JSONArray()
        for (p in products) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("status", p.status)
            val imgArr = JSONArray()
            for (img in p.images) imgArr.put(img)
            o.put("images", imgArr)
            o.put("videoOrig", p.videoOrig)
            o.put("videoX2", p.videoX2)
            o.put("prompt", p.prompt)
            o.put("caption", p.caption)
            o.put("hashtag", p.hashtag)
            o.put("createdAt", p.createdAt)
            o.put("doneAt", p.doneAt)
            arr.put(o)
        }
        val root = JSONObject()
        root.put("products", arr)
        dataFile.writeText(root.toString(2), Charsets.UTF_8)
    }

    fun nextProductId(existing: List<Product>): String {
        var maxNum = 0
        for (p in existing) {
            val num = p.id.removePrefix("SP_").toIntOrNull() ?: 0
            if (num > maxNum) maxNum = num
        }
        return String.format("SP_%04d", maxNum + 1)
    }

    fun findById(id: String): Product? = loadProducts().firstOrNull { it.id == id }

    fun upsertProduct(product: Product) {
        val list = loadProducts()
        val idx = list.indexOfFirst { it.id == product.id }
        if (idx >= 0) {
            list[idx] = product
        } else {
            list.add(0, product)
        }
        saveProducts(list)
    }

    fun deleteProduct(id: String) {
        val list = loadProducts().filter { it.id != id }
        saveProducts(list)
    }
}
