package com.aqsama.pharmacypocket.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** Owns the purchase lists across rotation: a save that started finishes even when the screen is rebuilt. */
internal class PurchasesModel(context: Context) : ViewModel() {
    val store = PurchaseStore(context)
    /** Null until the first read. */
    var all by mutableStateOf<List<PurchaseList>?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null)
    private val order = Mutex()

    val active: List<PurchaseList> get() = all.orEmpty().filter { it.deletedAt == null }
    val deleted: List<PurchaseList> get() = all.orEmpty().filter { it.deletedAt != null }.sortedByDescending { it.deletedAt }
    fun find(id: String): PurchaseList? = all?.firstOrNull { it.id == id }

    init { run { store.cleanUp() } }

    suspend fun reload() { all = store.lists() }

    /** One change after another, then a fresh read. Failures become a message, never a crash. */
    fun run(done: () -> Unit = {}, work: suspend () -> Unit) {
        viewModelScope.launch { if (attempt(work)) done() }
    }

    suspend fun attempt(work: suspend () -> Unit): Boolean = order.withLock {
        busy = true
        try { work(); true } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "This could not be saved."; false }
        finally {
            try { runCatching { reload() }.onFailure { if (it is CancellationException) throw it; error = it.message; if (all == null) all = emptyList() } }
            finally { busy = false }
        }
    }

    /** Edits show at once; the write follows. */
    fun save(list: PurchaseList, done: () -> Unit = {}) {
        all = all?.map { if (it.id == list.id) list.copy(photos = it.photos, deletedAt = it.deletedAt) else it }
        run(done) { store.save(list) }
    }

    fun createFromPhotos(uris: List<Uri>, onCreated: (String) -> Unit) {
        val today = LocalDate.now()
        val list = PurchaseList(name = "Purchase ${formatDay(today)}", date = today)
        run({ onCreated(list.id) }) {
            store.save(list)
            try { store.addPhotos(list.id, uris) } catch (failure: Exception) { store.deleteForever(list.id); throw failure }
        }
    }

    /**
     * Writes what an agent sent back. The first list goes into [into] when that one still waits for its items or is being
     * read again; photos taken together move to the list they show.
     */
    fun accept(plan: List<AcceptedDraft>, into: PurchaseList? = null, onSaved: (List<String>) -> Unit) {
        run({ onSaved(plan.map { it.list.id }) }) {
            store.saveAll(plan.map { it.list })
            plan.forEach { if (it.movePhotos.isNotEmpty()) store.movePhotos(it.movePhotos, it.list.id) }
            // Every photo and row went to an invoice that was already here: nothing is left to keep.
            into?.let { from -> store.lists().firstOrNull { it.id == from.id }?.takeIf { it.lines.isEmpty() && it.photos.isEmpty() }?.let { store.deleteForever(it.id) } }
        }
    }

    // Pictures: a small shared cache, so scrolling a long list doesn't decode the same invoice twice.
    private val thumbnails = object : LruCache<String, Bitmap>(24 * 1024) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024 }
    fun cached(photo: PurchasePhoto, size: Int): Bitmap? = thumbnails.get("${photo.id}:${photo.version}:$size")
    suspend fun picture(photo: PurchasePhoto, size: Int): Bitmap? = cached(photo, size) ?: withContext(Dispatchers.IO) {
        runCatching { decode(store.photoFile(photo.id), size) }.getOrNull()?.also { if (size <= 600) thumbnails.put("${photo.id}:${photo.version}:$size", it) }
    }
    private fun decode(file: File, size: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
        val longest = maxOf(info.size.width, info.size.height)
        if (longest > size) decoder.setTargetSize((info.size.width * size / longest).coerceAtLeast(1), (info.size.height * size / longest).coerceAtLeast(1))
    }
}

internal data class AcceptedDraft(val list: PurchaseList, val movePhotos: List<String> = emptyList())

/** The same invoice pasted again: same number, date and supplier. */
internal fun sameInvoice(draft: PurchaseList, lists: List<PurchaseList>): PurchaseList? = lists.firstOrNull {
    it.deletedAt == null && it.lines.isNotEmpty() && draft.number.isNotBlank() && it.number == draft.number && it.date == draft.date && normalizeSearch(it.supplier) == normalizeSearch(draft.supplier)
}

/** New rows for a list that exists: photos, notes and what was already added to medicines stay with it. */
internal fun replaceItems(old: PurchaseList, draft: PurchaseList): PurchaseList {
    val applied = old.lines.filter { it.appliedAt != null }.groupBy { productKey(it.name, it.company) }.mapValues { it.value.toMutableList() }
    val paired = draft.lines.map { line -> line to applied[productKey(line.name, line.company)]?.let { matches -> (matches.firstOrNull { it.quantity == line.quantity } ?: matches.firstOrNull())?.also(matches::remove) } }
    // A corrected name is still the row that is already in stock when its numbers agree; asked again, it would be added twice.
    val left = applied.values.flatten().toMutableList()
    fun corrected(line: PurchaseLine) = left.filter { it.quantity == line.quantity && it.bonus == line.bonus && (it.paidPrice ?: java.math.BigDecimal.ZERO).compareTo(line.paidPrice ?: java.math.BigDecimal.ZERO) == 0 }
        .maxByOrNull { productSimilarity(it.name, line.name) }?.takeIf { productSimilarity(it.name, line.name) >= 0.6 }?.also(left::remove)
    return draft.copy(id = old.id, createdAt = old.createdAt, photos = old.photos, note = draft.note.ifBlank { old.note }, lines = paired.map { (line, exact) ->
        val before = exact ?: corrected(line)
        if (before == null) line else line.copy(medicineRef = before.medicineRef, appliedAt = before.appliedAt)
    })
}

internal fun acceptPlan(drafts: List<PurchaseDraft>, into: PurchaseList?, existing: List<PurchaseList>): List<AcceptedDraft> {
    // Photos an agent assigned to a later list leave; whatever it didn't mention stays where it was taken.
    val claimed = drafts.map { draft -> draft.photoNumbers.mapNotNull { into?.photos?.getOrNull(it - 1)?.id } }
    var intoUsed = false
    val taken = hashSetOf<String>()
    return drafts.mapIndexed { index, draft ->
        val target = sameInvoice(draft.list, existing.filter { it.id != into?.id && it.id !in taken })?.also { taken += it.id } ?: into?.takeIf { !intoUsed }?.also { intoUsed = true }
        val list = if (target == null) draft.list else replaceItems(target, draft.list)
        AcceptedDraft(list, if (into == null || target?.id == into.id) emptyList() else claimed[index].filter { id -> claimed.take(index).none { id in it } })
    }
}
