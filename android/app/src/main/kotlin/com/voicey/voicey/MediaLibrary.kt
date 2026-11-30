package com.voicey.voicey

import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

internal data class MediaItem(val id: String, val label: String, val kind: String, val mime: String) {
    fun payload() = mapOf("id" to id, "label" to label, "kind" to kind, "mime" to mime)
}

internal class MediaLibrary(private val context: Context) {
    private val prefs = context.getSharedPreferences("voicey_media", Context.MODE_PRIVATE)
    private val folder = File(context.filesDir, "expressions")

    fun list(): List<MediaItem> = synchronized(lock) {
        val rows = JSONArray(prefs.getString("items", "[]"))
        (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            MediaItem(row.getString("id"), row.getString("label"), row.getString("kind"), row.getString("mime"))
        }.filter { file(it.id).isFile }
    }

    private fun save(items: List<MediaItem>) {
        val rows = JSONArray()
        items.forEach { rows.put(JSONObject(it.payload())) }
        check(prefs.edit().putString("items", rows.toString()).commit()) { "Could not update the library." }
    }

    fun import(uri: Uri, kind: String): MediaItem {
        val resolver = context.contentResolver
        val type = resolver.getType(uri)
        require(type in setOf("image/png", "image/jpeg", "image/webp", "image/gif")) { "Choose a PNG, JPEG, WebP or GIF." }
        require(kind in listOf("Sticker", "GIF", "Avatar") && (kind != "GIF" || type == "image/gif")) { "Choose a GIF file for this category." }
        val label = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.take(100) else null
        } ?: kind
        val item = MediaItem(UUID.randomUUID().toString(), label, kind, type!!)
        val path = file(item.id)
        val generation = synchronized(lock) { clearGeneration }
        folder.mkdirs()
        try {
            val input = resolver.openInputStream(uri) ?: error("Could not open that image.")
            input.use {
                path.outputStream().use { output ->
                    val bytes = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val read = input.read(bytes)
                        if (read < 0) break
                        total += read
                        require(total <= MAX_SIZE) { "Choose an image smaller than 5 MiB." }
                        output.write(bytes, 0, read)
                    }
                    require(total > 0) { "The image is empty." }
                }
            }
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path.path, bounds)
            require(bounds.outMimeType == type && bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048) {
                "Choose a valid image up to 2048 by 2048 pixels."
            }
            synchronized(lock) {
                check(generation == clearGeneration) { "The library was cleared during import." }
                val items = list()
                require(items.size < 24) { "The library is full. Remove an image to add another." }
                save(items + item)
            }
        } catch (failure: Exception) {
            path.delete()
            throw failure
        }
        return item
    }

    fun rename(id: String, label: String) = synchronized(lock) {
        require(label.isNotBlank() && label.length <= 100) { "Enter a name of up to 100 characters." }
        save(list().map { if (it.id == id) it.copy(label = label.trim()) else it })
    }
    fun delete(id: String?) = synchronized(lock) {
        if (id == null) clearGeneration++
        val items = list()
        save(if (id == null) emptyList() else items.filterNot { it.id == id })
        items.filter { id == null || it.id == id }.forEach {
            context.revokeUriPermission(uri(it.id), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            file(it.id).delete()
        }
        if (id == null) folder.listFiles()?.filter(File::isFile)?.forEach { it.delete() }
    }

    fun file(id: String) = File(folder, UUID.fromString(id).toString())
    fun uri(id: String): Uri = Uri.Builder().scheme("content").authority(context.packageName + ".media").appendPath(id).build()
    fun share(item: MediaItem) {
        val uri = uri(item.id)
        val send = Intent(Intent.ACTION_SEND).setType(item.mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newUri(context.contentResolver, item.label, uri) }
        context.startActivity(Intent.createChooser(send, "Share " + item.label).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        private const val MAX_SIZE = 5 * 1024 * 1024
        private val lock = Any()
        private var clearGeneration = 0
    }
}

class MediaProvider : ContentProvider() {
    override fun onCreate() = true
    private fun library() = MediaLibrary(checkNotNull(context))
    private fun item(uri: Uri): MediaItem? = library().list().firstOrNull { it.id == uri.lastPathSegment }
    override fun getType(uri: Uri) = item(uri)?.mime
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val item = item(uri) ?: throw FileNotFoundException()
        if (mode != "r") throw FileNotFoundException()
        return ParcelFileDescriptor.open(library().file(item.id), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
        sortOrder: String?): Cursor? {
        val item = item(uri) ?: return null
        val columns = projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns.toTypedArray()).apply { addRow(columns.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> item.label
                OpenableColumns.SIZE -> library().file(item.id).length()
                else -> null
            }
        }) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}

