package com.aqsama.pharmacypocket.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PurchaseStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = PurchaseStore(context)
    private fun photo(width: Int = 60, height: Int = 40): Uri {
        val file = File(context.cacheDir, "in-${System.nanoTime()}.png")
        file.outputStream().use { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }
    private fun sample(name: String = "Blue") = PurchaseList(name = name, supplier = "Store", date = LocalDate.of(2026, 12, 29), printedTotal = BigDecimal("12.5"),
        lines = listOf(PurchaseLine(name = "Examplol", quantity = 2, price = BigDecimal("6.25"), extras = listOf("shelf" to "B2")), PurchaseLine(name = "Other", received = false)))

    @Test fun keepsListsPhotosAndDeletionApart() = runBlocking {
        val list = sample(); store.save(list)
        assertEquals(2, store.addPhotos(list.id, listOf(photo(), photo())))
        val saved = store.lists().single()
        assertEquals(list, saved.copy(photos = emptyList())); assertEquals(2, saved.photos.size)
        val first = saved.photos.first().id
        store.rotatePhoto(first)
        val turned = android.graphics.BitmapFactory.decodeFile(store.photoFile(first).path)
        assertEquals(40, turned.width); assertEquals(60, turned.height); assertEquals(1, store.lists().single().photos.first().version)
        store.save(saved.copy(name = "Renamed", lines = saved.lines.take(1)))
        assertEquals("Photos survive an edit", 2, store.lists().single().photos.size)
        store.setDeleted(list.id, true); store.cleanUp()
        assertNotNull(store.lists().single().deletedAt); assertTrue(store.photoFile(first).isFile)
        store.setDeleted(list.id, false); assertEquals(null, store.lists().single().deletedAt)
        store.setDeleted(list.id, true); store.cleanUp(System.currentTimeMillis() + 31L * 86_400_000)
        assertTrue(store.lists().isEmpty()); assertFalse(store.photoFile(first).exists())
    }

    @Test fun photosFollowTheirInvoice() = runBlocking {
        val a = sample("A"); val b = sample("B"); store.saveAll(listOf(a, b)); store.addPhotos(a.id, listOf(photo(), photo(), photo()))
        val photos = store.lists().first { it.id == a.id }.photos
        store.movePhotos(listOf(photos[1].id), b.id)
        assertEquals(listOf(photos[1].id), store.lists().first { it.id == b.id }.photos.map { it.id }); assertEquals(2, store.lists().first { it.id == a.id }.photos.size)
    }

    @Test fun archiveBringsEverythingBack() = runBlocking {
        val list = sample(); store.save(list); store.addPhotos(list.id, listOf(photo()))
        val photo = store.lists().single().photos.single()
        val bytes = ByteArrayOutputStream().also { store.writeArchive(it, "{\"library\":1}", true) }.toByteArray()
        store.deleteForever(list.id); assertTrue(store.lists().isEmpty())
        val archive = store.openArchive(ByteArrayInputStream(bytes))
        assertEquals("{\"library\":1}", archive.libraryJson)
        store.restoreArchive(archive); store.restoreArchive(archive.also { assertTrue(it.lists.isNotEmpty()) }); archive.discard()
        assertEquals(list.copy(photos = listOf(photo)), store.lists().single()); assertTrue(store.photoFile(photo.id).isFile)
    }

    @Test fun refusesForeignArchives() {
        val foreign = ByteArrayOutputStream().also { out -> ZipOutputStream(out).use { it.putNextEntry(ZipEntry("../../evil.jpg")); it.write(1); it.closeEntry() } }.toByteArray()
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.openArchive(ByteArrayInputStream(foreign)) } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.addPhotos("00000000-0000-0000-0000-000000000000", listOf(photo())) } }
    }

    @Test fun aRemovedListCanComeBack() = runBlocking {
        val lists = ImportedListStore(context)
        val created = lists.createManual("Shelf")
        lists.setDeleted(created.id, true)
        assertTrue(lists.lists().none { it.id == created.id }); assertEquals(created.id, lists.deletedLists().single().id)
        lists.setDeleted(created.id, false); assertTrue(lists.lists().any { it.id == created.id })
    }

    @Test fun aBatchOfMedicinesCanBeTakenBack() = runBlocking {
        val repository = PharmacyRepository(context)
        repository.saveMedicine(Medicine("m1", "tablets", "general", "Examplol", "", official = 900, discounted = null, createdAt = 5))
        val before = repository.loadSnapshot().items
        val target = before.first { it.id == "m1" }; val created = target.copy(id = "med-new", name = "Brand new", codes = emptyList())
        val after = repository.saveMedicines(listOf(target.withFact(ImportField.WHOLESALE_PRICE, "12.5"), created))
        assertEquals(before.size + 1, after.items.size); assertEquals(BigDecimal("12.5"), after.items.first { it.id == target.id }.purchasePrice)
        assertEquals(before, repository.revertMedicines(listOf(target), listOf(created.id)).items)
        assertEquals("7", repository.setFact(target.id, ImportField.QUANTITY, "7").items.first { it.id == target.id }.fact(ImportField.QUANTITY))
    }
}
