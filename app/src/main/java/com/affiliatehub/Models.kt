package com.affiliatehub

data class Product(
    val id: String,
    var name: String,
    var status: String = STATUS_WORKING,
    var images: MutableList<String> = mutableListOf(),
    var videoOrig: String = "",
    var videoX2: String = "",
    var prompt: String = "",
    var caption: String = "",
    var hashtag: String = "",
    var createdAt: Long = System.currentTimeMillis(),
    var doneAt: Long = 0L
) {
    fun hasPrompt(): Boolean = prompt.isNotBlank()
    fun hasOrig(): Boolean = videoOrig.isNotBlank()
    fun hasX2(): Boolean = videoX2.isNotBlank()
    fun capTag(): String = listOf(caption.trim(), hashtag.trim())
        .filter { it.isNotEmpty() }
        .joinToString("\n\n")

    companion object {
        const val STATUS_WORKING = "working"
        const val STATUS_DONE = "done"
    }
}
