package com.aqsama.pharmacypocket.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Purchase lists live apart from the medicine lists: their own database, and the original photos as files beside it.
 * Deleting is reversible for [KEEP_DELETED_DAYS] days.
 */
class PurchaseStore(context: Context) {
    private val context = context.applicationContext
    // One lock for the process: a recreated Activity shares the files with work that is still finishing.
    private companion object Shared { val mutex = Mutex() }
    private val databaseFile = File(this.context.filesDir, "SQLite/purchases.db")
    private val photoFolder = File(this.context.filesDir, "purchases")

    fun photoFile(id: String): File {
        require(Regex("[a-f0-9-]{36}").matches(id)) { "Invalid photo ID." }
        return File(photoFolder, "$id.jpg")
    }

    private fun open(): SQLiteDatabase {
        databaseFile.parentFile?.mkdirs()
        return SQLiteDatabase.openOrCreateDatabase(databaseFile, null).apply {
            try {
                val version = rawQuery("PRAGMA user_version", null).use { it.moveToFirst(); it.getInt(0) }
                require(version <= 1) { "These purchase lists were created by a newer Pharmacy Pocket version." }
                if (version == 0) {
                    beginTransaction()
                    try {
                        execSQL("CREATE TABLE IF NOT EXISTS lists (id TEXT PRIMARY KEY NOT NULL, data TEXT NOT NULL, bought_on TEXT NOT NULL, created_at INTEGER NOT NULL, deleted_at INTEGER)")
                        execSQL("CREATE TABLE IF NOT EXISTS lines (id TEXT NOT NULL, list_id TEXT NOT NULL, position INTEGER NOT NULL, data TEXT NOT NULL, PRIMARY KEY (list_id, id))")
                        execSQL("CREATE TABLE IF NOT EXISTS photos (id TEXT PRIMARY KEY NOT NULL, list_id TEXT NOT NULL, position INTEGER NOT NULL, version INTEGER NOT NULL DEFAULT 0)")
                        execSQL("CREATE INDEX IF NOT EXISTS photos_by_list ON photos(list_id, position)")
                        execSQL("PRAGMA user_version = 1")
                        setTransactionSuccessful()
                    } finally { endTransaction() }
                }
            } catch (error: Throwable) { close(); throw error }
        }
    }

    private suspend fun <T> access(block: (SQLiteDatabase) -> T): T = withContext(Dispatchers.IO) { mutex.withLock { open().use(block) } }
    private suspend fun <T> change(block: (SQLiteDatabase) -> T): T = access { db ->
        db.beginTransaction()
        try { block(db).also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }

    /** Newest purchase first; deleted lists included, marked by [PurchaseList.deletedAt]. */
    suspend fun lists(): List<PurchaseList> = access(::read)

    private fun read(db: SQLiteDatabase): List<PurchaseList> {
        val lines = hashMapOf<String, MutableList<PurchaseLine>>()
        db.rawQuery("SELECT list_id, data FROM lines ORDER BY position", null).use { cursor ->
            while (cursor.moveToNext()) lines.getOrPut(cursor.getString(0)) { mutableListOf() } += purchaseLineFromJson(JSONObject(cursor.getString(1)))
        }
        val photos = hashMapOf<String, MutableList<PurchasePhoto>>()
        db.rawQuery("SELECT list_id, id, version FROM photos ORDER BY position", null).use { cursor ->
            while (cursor.moveToNext()) photos.getOrPut(cursor.getString(0)) { mutableListOf() } += PurchasePhoto(cursor.getString(1), cursor.getInt(2))
        }
        return db.rawQuery("SELECT id, data, deleted_at FROM lists ORDER BY bought_on DESC, created_at DESC", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    add(purchaseHeaderFromJson(JSONObject(cursor.getString(1))).copy(deletedAt = if (cursor.isNull(2)) null else cursor.getLong(2),
                        lines = lines[id].orEmpty(), photos = photos[id].orEmpty()))
                }
            }
        }
    }

    /** Writes the heading and every row. Photos and the deleted mark have their own operations. */
    suspend fun save(list: PurchaseList) = change { write(it, list) }
    suspend fun saveAll(lists: List<PurchaseList>) = change { db -> lists.forEach { write(db, it) } }

    private fun write(db: SQLiteDatabase, list: PurchaseList) {
        require(list.name.trim().length in 1..100) { "Give this list a name of up to 100 characters." }
        require(list.lines.map { it.id }.distinct().size == list.lines.size) { "Two rows share an ID." }
        val header = purchaseHeaderFromJson(list.copy(name = list.name.trim()).headerJson()) // The same rules on the way in as on the way out.
        val values = ContentValues().apply { put("data", header.headerJson().toString()); put("bought_on", header.date.toString()); put("created_at", header.createdAt) }
        if (db.update("lists", values, "id = ?", arrayOf(header.id)) == 0) db.insertOrThrow("lists", null, values.apply { put("id", header.id) })
        db.delete("lines", "list_id = ?", arrayOf(header.id))
        list.lines.forEachIndexed { position, line ->
            val json = line.toJson()
            purchaseLineFromJson(json)
            db.insertOrThrow("lines", null, ContentValues().apply { put("id", line.id); put("list_id", header.id); put("position", position); put("data", json.toString()) })
        }
    }

    /** Purchases follow a medicine that moved to another list. Returns which rows changed and what they pointed at. */
    suspend fun followMedicines(refs: Map<String, String>): Map<String, String> = change { db ->
        val changed = hashMapOf<String, String>()
        read(db).forEach { list ->
            if (list.lines.any { it.medicineRef in refs }) write(db, list.copy(lines = list.lines.map { line ->
                refs[line.medicineRef]?.let { changed[line.id] = requireNotNull(line.medicineRef); line.copy(medicineRef = it) } ?: line
            }))
        }
        changed
    }

    suspend fun pointRowsAt(refs: Map<String, String>) = change { db ->
        read(db).forEach { list -> if (list.lines.any { it.id in refs }) write(db, list.copy(lines = list.lines.map { line -> refs[line.id]?.let { line.copy(medicineRef = it) } ?: line })) }
    }

    suspend fun setDeleted(id: String, deleted: Boolean) = change { db ->
        db.update("lists", ContentValues().apply { if (deleted) put("deleted_at", System.currentTimeMillis()) else putNull("deleted_at") }, "id = ?", arrayOf(id)); Unit
    }

    suspend fun deleteForever(id: String) = purge { "id = ?" to arrayOf(id) }
    /** Run at start: empties what was deleted long ago and photo files nothing points at. */
    suspend fun cleanUp(now: Long = System.currentTimeMillis()) =
        purge { "deleted_at IS NOT NULL AND deleted_at < ?" to arrayOf((now - KEEP_DELETED_DAYS * 86_400_000L).toString()) }

    private suspend fun purge(where: () -> Pair<String, Array<String>>) = access { db ->
        db.beginTransaction()
        try {
            val (clause, arguments) = where()
            val ids = db.rawQuery("SELECT id FROM lists WHERE $clause", arguments).use { buildList { while (it.moveToNext()) add(it.getString(0)) } }
            ids.forEach { id -> listOf("lines", "photos").forEach { db.delete(it, "list_id = ?", arrayOf(id)) }; db.delete("lists", "id = ?", arrayOf(id)) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        // Files go last: a row without its photo would be worse than a photo without its row.
        val kept = db.rawQuery("SELECT id FROM photos", null).use { buildSet { while (it.moveToNext()) add(it.getString(0) + ".jpg") } }
        photoFolder.listFiles()?.filter { it.name !in kept }?.forEach { it.delete() }
        Unit
    }

    suspend fun addPhotos(listId: String, sources: List<Uri>): Int = withContext(Dispatchers.IO) {
        require(sources.size <= MAX_PHOTOS) { "Add up to $MAX_PHOTOS photos at a time." }
        var failed: Throwable? = null
        val ready = sources.mapNotNull { uri ->
            val id = UUID.randomUUID().toString()
            val staging = File(context.cacheDir, "purchase-$id.jpg")
            try { encode(decode(uri), staging); id to staging } catch (error: Exception) { staging.delete(); failed = error; null }
        }
        if (ready.isEmpty() && failed != null) throw IllegalArgumentException("These photos could not be opened.", failed)
        change { db -> attach(db, listId, ready) }
        ready.size
    }

    private fun attach(db: SQLiteDatabase, listId: String, photos: List<Pair<String, File>>) {
        require(db.rawQuery("SELECT 1 FROM lists WHERE id = ?", arrayOf(listId)).use { it.moveToFirst() }) { "This purchase list is no longer available." }
        val first = db.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM photos WHERE list_id = ?", arrayOf(listId)).use { it.moveToFirst(); it.getInt(0) }
        photos.forEachIndexed { index, (id, staged) ->
            photoFolder.mkdirs()
            staged.copyTo(photoFile(id), overwrite = true); staged.delete()
            db.insertOrThrow("photos", null, ContentValues().apply { put("id", id); put("list_id", listId); put("position", first + index) })
        }
    }

    suspend fun removePhoto(id: String) { change { db -> db.delete("photos", "id = ?", arrayOf(id)) }; withContext(Dispatchers.IO) { photoFile(id).delete() } }

    /** Photos taken together often show several invoices: the agent says which belongs where. */
    suspend fun movePhotos(ids: List<String>, listId: String) = change { db ->
        val first = db.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM photos WHERE list_id = ?", arrayOf(listId)).use { it.moveToFirst(); it.getInt(0) }
        ids.forEachIndexed { index, id -> db.update("photos", ContentValues().apply { put("list_id", listId); put("position", first + index) }, "id = ?", arrayOf(id)) }
    }

    /** Invoices are photographed sideways. The turned picture replaces the file, so an agent gets it upright too. */
    suspend fun rotatePhoto(id: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val file = photoFile(id)
            val source = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
            val turned = Bitmap.createBitmap(source, 0, 0, source.width, source.height, Matrix().apply { postRotate(90f) }, true)
            val staging = File(context.cacheDir, "purchase-$id.jpg")
            encode(turned, staging, quality = 92)
            staging.copyTo(file, overwrite = true); staging.delete()
            open().use { it.execSQL("UPDATE photos SET version = version + 1 WHERE id = ?", arrayOf(id)) }
        }
    }

    private fun decode(uri: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > MAX_PIXELS) decoder.setTargetSize((info.size.width.toLong() * MAX_PIXELS / longest).toInt().coerceAtLeast(1), (info.size.height.toLong() * MAX_PIXELS / longest).toInt().coerceAtLeast(1))
    }

    private fun encode(bitmap: Bitmap, file: File, quality: Int = 86) {
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it)) { "Could not store this photo." } }
    }

    // Backup ---------------------------------------------------------------------------------------------------------

    /** A ZIP holds the medicine library as the JSON it always was, and beside it the purchases with their photo files. */
    suspend fun writeArchive(output: OutputStream, libraryJson: String?, photos: Boolean) = access { db ->
        ZipOutputStream(output.buffered()).use { zip ->
            fun entry(name: String, write: (OutputStream) -> Unit) { zip.putNextEntry(ZipEntry(name)); write(zip); zip.closeEntry() }
            libraryJson?.let { json -> entry(LIBRARY_ENTRY) { zip.write(json.toByteArray(Charsets.UTF_8)) } }
            val lists = read(db).filter { it.deletedAt == null }
            entry(PURCHASES_ENTRY) { stream ->
                stream.write(JSONObject().put("schema", ARCHIVE_SCHEMA).put("version", 1).put("lists", JSONArray().apply {
                    lists.forEach { list -> put(list.headerJson().put("lines", JSONArray().apply { list.lines.forEach { put(it.toJson()) } })
                        .put("photos", JSONArray(if (photos) list.photos.map { it.id }.filter { photoFile(it).isFile } else emptyList<String>()))) }
                }).toString().toByteArray(Charsets.UTF_8))
            }
            if (photos) lists.flatMap { it.photos }.map { photoFile(it.id) }.filter { it.isFile }.forEach { file ->
                entry("$PHOTO_ENTRY${file.name}") { stream -> file.inputStream().use { it.copyTo(stream) } }
            }
        }
    }

    /** Unpacks into the cache and checks everything; nothing changes until [restoreArchive]. */
    suspend fun openArchive(input: InputStream): PurchaseArchive = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "purchase-import-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            var library: String? = null; var purchases: String? = null; var total = 0L; var entries = 0
            fun read(zip: ZipInputStream, limit: Long, sink: OutputStream) {
                val buffer = ByteArray(16_384); var size = 0L
                while (true) {
                    val count = zip.read(buffer); if (count < 0) break
                    size += count; total += count
                    require(size <= limit && total <= MAX_ARCHIVE_BYTES) { "This backup is too large." }
                    sink.write(buffer, 0, count)
                }
            }
            fun text(zip: ZipInputStream) = java.io.ByteArrayOutputStream().also { read(zip, PharmacyDefaults.maxBackupBytes.toLong(), it) }.toString(Charsets.UTF_8.name())
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(++entries <= 20_000) { "This backup holds too many files." }
                    when {
                        entry.name == LIBRARY_ENTRY -> library = text(zip)
                        entry.name == PURCHASES_ENTRY -> purchases = text(zip)
                        // Only names this app writes: an entry can never choose its own path.
                        Regex("${PHOTO_ENTRY}[a-f0-9-]{36}\\.jpg").matches(entry.name) ->
                            File(folder, entry.name.removePrefix(PHOTO_ENTRY)).outputStream().use { read(zip, 32L * 1024 * 1024, it) }
                    }
                }
            }
            val lists = purchases?.let { raw ->
                val root = JSONObject(raw)
                require(root.optString("schema") == ARCHIVE_SCHEMA && root.optInt("version") == 1) { "These purchase lists come from an unsupported version." }
                val array = root.getJSONArray("lists")
                List(array.length()) { index ->
                    val obj = array.getJSONObject(index)
                    val rows = obj.getJSONArray("lines"); val images = obj.optJSONArray("photos") ?: JSONArray()
                    purchaseHeaderFromJson(obj).copy(lines = List(rows.length()) { purchaseLineFromJson(rows.getJSONObject(it)) },
                        photos = List(images.length()) { PurchasePhoto(images.getString(it)) }.filter { Regex("[a-f0-9-]{36}").matches(it.id) && File(folder, "${it.id}.jpg").isFile })
                }
            }
            require(library != null || lists != null) { "This ZIP is not a Pharmacy Pocket backup." }
            PurchaseArchive(library, lists.orEmpty(), folder)
        } catch (error: org.json.JSONException) { folder.deleteRecursively(); throw IllegalArgumentException("The purchase lists in this backup are damaged.", error)
        } catch (error: Throwable) { folder.deleteRecursively(); throw error }
    }

    /** Lists with the same ID are brought back to what the backup holds; every other list stays. */
    suspend fun restoreArchive(archive: PurchaseArchive) = change { db ->
        archive.lists.forEach { list ->
            write(db, list)
            db.update("lists", ContentValues().apply { putNull("deleted_at") }, "id = ?", arrayOf(list.id))
            val present = db.rawQuery("SELECT id FROM photos", null).use { buildSet { while (it.moveToNext()) add(it.getString(0)) } }
            attach(db, list.id, list.photos.filter { it.id !in present }.map { it.id to File(archive.folder, "${it.id}.jpg") })
        }
    }
}

const val KEEP_DELETED_DAYS = 30
const val MAX_PHOTOS = 30
private const val MAX_PIXELS = 2400
private const val MAX_ARCHIVE_BYTES = 2L * 1024 * 1024 * 1024
private const val ARCHIVE_SCHEMA = "pharmacy-pocket-purchases"
private const val LIBRARY_ENTRY = "library.json"
private const val PURCHASES_ENTRY = "purchases.json"
private const val PHOTO_ENTRY = "photos/"

class PurchaseArchive(val libraryJson: String?, val lists: List<PurchaseList>, internal val folder: File) {
    fun discard() { folder.deleteRecursively() }
}
