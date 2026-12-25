package dev.astream

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Finished cards and banners, kept on the device so each one is only ever put together once. */
object Baked {
    private const val LIMIT = 40L shl 20
    private lateinit var dir: File
    private val background = CoroutineScope(Dispatchers.IO.limitedParallelism(2))

    fun init(c: Context) {
        dir = File(c.cacheDir, "baked").apply { mkdirs() }
        background.launch {
            // Oldest pictures go first once the folder is full.
            val files = dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }
            var total = 0L
            files.forEach { total += it.length(); if (total > LIMIT || it.name.endsWith(".part")) it.delete() }
        }
    }

    private fun file(name: String) = File(dir, name.hashCode().toUInt().toString(36) + "-" + name.length + "-" + name.takeLast(40).filter { it.isLetterOrDigit() } + ".jpg")

    fun find(name: String): File? = file(name).takeIf { it.exists() }

    fun keep(name: String, picture: Bitmap) {
        background.launch {
            val done = file(name)
            val part = File(dir, done.name + ".part")
            try {
                part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                part.renameTo(done)
            } catch (e: IOException) { part.delete() } // Out of space: it is simply built again next time.
        }
    }
}

/** The last Home page, so the app opens straight onto it instead of waiting for the network. */
object Snapshot {
    private lateinit var file: File

    fun init(c: Context) { file = File(c.filesDir, "home.json") }

    fun age() = System.currentTimeMillis() - file.lastModified()

    fun clear() { file.delete() }

    fun write(p: Page) {
        fun list(l: List<Title>) = JSONArray(l.map { it.json() })
        val o = JSONObject().put("hero", list(p.hero)).put("rows", JSONArray(p.rows.map { JSONObject().put("name", it.name).put("style", it.style.name).put("items", list(it.items)) }))
        try { file.writeText(o.toString()) } catch (e: IOException) { file.delete() }
    }

    fun read(): Page? = try {
        val o = JSONObject(file.readText())
        fun list(a: JSONArray) = a.objects().map(Title::from)
        Page(list(o.getJSONArray("hero")), o.getJSONArray("rows").objects().map { Row(it.getString("name"), list(it.getJSONArray("items")), Style.valueOf(it.getString("style"))) })
            .takeIf { it.hero.isNotEmpty() && it.rows.isNotEmpty() }
    } catch (e: Exception) { null } // Missing or from an older version: load it fresh.
}
