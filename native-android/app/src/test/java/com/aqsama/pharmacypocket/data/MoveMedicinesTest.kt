package com.aqsama.pharmacypocket.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.YearMonth
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoveMedicinesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun medicine(id: String, name: String, price: Long? = 1000, stock: Int? = null, code: String? = null) = Medicine(id, "tablets", "General", name, "", official = price, discounted = null,
        codes = listOfNotNull(code?.let { MedicineCode(CodeKind.QR, it) })).let { if (stock == null) it else it.withFact(ImportField.QUANTITY, stock.toString()) }
    private fun list() = PharmacyRepository(context, UUID.randomUUID().toString(), false)

    @Test fun joiningUpdatesPricesAndKeepsTheRest() {
        val old = medicine("old", "Mine", 1500, 3).copy(note = "Top shelf", favorite = true, discounted = 1400).withFact(ImportField.EXPIRY, YearMonth.now().plusMonths(8).toString()).withFact(ImportField.WHOLESALE_PRICE, "900")
        val new = medicine("new", "Theirs", 1300, 10).copy(note = "New").withFact(ImportField.EXPIRY, YearMonth.now().plusYears(2).toString()).withFact(ImportField.WHOLESALE_PRICE, "980.5").withFact(ImportField.MANUFACTURER, "Norvale")
        val joined = joinMedicine(old, new, "IQD", moved = true, takePrices = true)
        assertEquals(listOf("old", "Mine", "Top shelf", true), listOf(joined.id, joined.name, joined.note, joined.favorite))
        assertEquals(1300L, joined.official); assertEquals("A lower price that is no longer lower goes", null, joined.discounted)
        assertEquals("980.5".toBigDecimal(), joined.purchasePrice); assertEquals(13L, joined.quantity); assertEquals("Norvale", joined.fact(ImportField.MANUFACTURER))
        assertEquals("Older packs are sold first", YearMonth.now().plusMonths(8), joined.expiry)
        val kept = joinMedicine(old, new, "IQD", moved = false, takePrices = false)
        assertEquals(listOf(1500L, 1400L, 3L), listOf(kept.official, kept.discounted, kept.quantity))
        assertEquals("Without a new price the old one stays", 1500L, joinMedicine(old, new.copy(official = null), "IQD", true, true).official)
    }

    @Test fun aPackageCodeFindsTheMedicineEvenUnderAnotherName() {
        val there = listOf(medicine("a", "Examplol 500", code = "111"), medicine("b", "Samplex 10 mg tab"))
        val found = matchMedicines(listOf(medicine("x", "Another name", code = "111"), medicine("y", "SAMPLEX tab 10 mg"), medicine("z", "Brand new syrup")), there)
        assertEquals(mapOf("x" to LineChoice.Update("a"), "y" to LineChoice.Update("b"), "z" to LineChoice.Create), found)
    }

    @Test fun manyMoveTogetherAndComeBackAsTheyWere() = runBlocking {
        val from = list(); val to = list()
        try {
            val photo = byteArrayOf(1, 2, 3)
            from.saveMedicine(medicine("x", "Examplol", 1750, 10), photo); from.saveMedicine(medicine("y", "Fresh one", 500, 4), photo)
            to.saveMedicine(medicine("a", "Examplol", 1500, 2))
            val before = to.loadSnapshot().items
            val result = from.moveMedicines(listOf(MedicineMove("x", "a"), MedicineMove("y", null)), to, removeSource = true, takePrices = true)
            assertEquals(0, result.source.items.size)
            val after = to.loadSnapshot().items
            assertEquals(listOf(1750L to 12L, 500L to 4L), after.map { it.official to it.quantity })
            assertEquals("a", result.arrived["x"]); assertArrayEquals(photo, to.loadPhoto(requireNotNull(result.arrived["y"]))); assertArrayEquals(photo, to.loadPhoto("a"))
            to.revertMedicines(result.previous, result.created, result.photosAdded); from.setTrashed(listOf("x", "y"), false)
            val restored = to.loadSnapshot().items.single()
            assertEquals(before.single().copy(revision = restored.revision), restored); assertEquals(null, to.loadPhoto("a"))
            assertEquals(2, from.loadSnapshot().items.size)
        } finally { from.close(); to.close() }
    }

    @Test fun oneThatCannotArriveStopsThemAll() = runBlocking {
        val from = list(); val to = list()
        try {
            from.saveMedicine(medicine("x", "First")); from.saveMedicine(medicine("y", "Second", code = "777"))
            to.saveMedicine(medicine("a", "Owner of the code", code = "777"))
            assertThrows(IllegalArgumentException::class.java) { runBlocking { from.moveMedicines(listOf(MedicineMove("x", null), MedicineMove("y", null)), to, true, true) } }
            assertEquals(2, from.loadSnapshot().items.size); assertEquals(1, to.loadSnapshot().items.size)
        } finally { from.close(); to.close() }
    }

    private fun sheetRow(quantity: String) = Medicine("import-1", "tablets", "General", "Examplol", "", official = 2000, discounted = 1200, imported = true, importedFields = listOf(
        ImportedField("column-2", "Qty", quantity, ImportField.QUANTITY, true), ImportedField("column-3", "Pharmacy price", "1200", ImportField.WHOLESALE_PRICE, true)))

    @Test fun aSupplierRowKeepsNotesAndNeverTurnsACostIntoASellingPrice() {
        val shelf = medicine("a", "Examplol", 1500, 5).copy(note = "Top shelf", description = "Mine", discounted = 1400)
        val moved = joinMedicine(shelf, sheetRow("10"), "IQD", moved = true, takePrices = true)
        assertEquals(listOf("Top shelf", "Mine"), listOf(moved.note, moved.description))
        assertEquals(listOf(2000L, 1400L, 15L), listOf(moved.official, moved.discounted, moved.quantity))
        assertEquals("1200".toBigDecimal(), moved.purchasePrice)
        assertEquals("A copy makes no packs", 5L, joinMedicine(shelf, sheetRow("10"), "IQD", moved = false, takePrices = true).quantity)
    }

    @Test fun aCountThatCameFromASheetIsNotOverwrittenByTheNextOne() {
        val here = medicine("a", "Examplol").copy(importedFields = sourceDetailFields(sheetRow("10"), "IQD")).withFact(ImportField.QUANTITY, "4")
        assertEquals(4L, joinMedicine(here, sheetRow("10"), "IQD", moved = false, takePrices = false).quantity)
        // Another supplier's second column is something else entirely.
        val other = sheetRow("10").copy(importedFields = listOf(ImportedField("column-2", "Shelf", "B7", ImportField.CUSTOM, false)))
        val joined = mergeMedicationDetails(here, other, "IQD")
        assertEquals(4L, joined.quantity); assertEquals("B7", joined.importedFields.single { it.label == "Shelf" }.value)
    }

    @Test fun restoringEverythingLeavesMovedMedicinesWhereTheyWent() = runBlocking {
        val from = list(); val to = list()
        try {
            from.saveMedicine(medicine("x", "Moved", 100, 3)); from.saveMedicine(medicine("y", "Thrown away"))
            from.moveMedicines(listOf(MedicineMove("x", null)), to, removeSource = true, takePrices = true); from.moveMedicineToTrash("y")
            assertEquals(mapOf("x" to true, "y" to false), from.loadTrash().associate { it.medicine.id to it.moved })
            assertEquals(listOf("Thrown away"), from.restoreAllTrash().items.map { it.name })
            from.restoreMedicine("x"); assertEquals(0, from.loadTrash().size)
        } finally { from.close(); to.close() }
    }

    @Test fun undoRefusesOnceTrashWasEmptied() = runBlocking {
        val from = list()
        try {
            from.saveMedicine(medicine("x", "One")); from.setTrashed(listOf("x"), true); from.emptyTrash()
            assertThrows(IllegalStateException::class.java) { runBlocking { from.setTrashed(listOf("x"), false) } }
            Unit
        } finally { from.close() }
    }

    @Test fun pricingShowsWhatTheOtherListsAsk() {
        val fresh = listOf(medicine("n", "Examplol 500 mg tab", null), medicine("m", "Unknown syrup", null))
        val old = medicine("a", "Examplol 500 mg tab", 1500).copy(createdAt = 10).withFact(ImportField.WHOLESALE_PRICE, "980")
        val newer = medicine("b", "Examplol 500 mg tab", 1750).copy(createdAt = 20)
        val near = medicine("c", "Unknown syrop", 9)
        val found = priceReferences(fresh, listOf("Old" to listOf(old, near), "Second" to listOf(newer)))
        assertEquals(setOf("n"), found.keys); assertEquals(1750L, found["n"]?.price); assertEquals("Second", found["n"]?.listName)
    }

    @Test fun oneThrownAwayAfterItCameBackIsNotTakenForAMovedOne() = runBlocking {
        val from = list(); val to = list()
        try {
            from.saveMedicine(medicine("x", "Moved", 100, 3))
            from.moveMedicines(listOf(MedicineMove("x", null)), to, removeSource = true, takePrices = true)
            // A backup brings it back without clearing the mark.
            from.saveMedicine(medicine("x", "Moved", 100, 3)); from.moveMedicineToTrash("x")
            assertEquals(false, from.loadTrash().single().moved); assertEquals(1, from.restoreAllTrash().items.size)
        } finally { from.close(); to.close() }
    }

    /** Every spreadsheet calls its third column "column-3". */
    @Test fun anotherSheetsColumnWithTheSameNumberErasesNothing() {
        fun column(number: Int, label: String, value: String, role: ImportField = ImportField.CUSTOM) = ImportedField("column-$number", label, value, role, false)
        val mine = medicine("a", "Mine").copy(importedFields = listOf(column(3, "Cost", "1500", ImportField.WHOLESALE_PRICE), column(4, "Scientific", "Exampline", ImportField.SCIENTIFIC), column(5, "Shelf", "B2")))
        val theirs = medicine("b", "Theirs").copy(imported = true, importedFields = listOf(column(3, "Origin", "Italy"), column(4, "Shelf no", "12"), column(5, "Shelf", "C3")))
        val once = mergeMedicationDetails(mine, theirs, "IQD"); val twice = mergeMedicationDetails(once, theirs, "IQD")
        for (merged in listOf(once, twice)) {
            assertEquals("1500".toBigDecimal(), merged.purchasePrice); assertEquals("Exampline", merged.fact(ImportField.SCIENTIFIC))
            assertEquals(listOf("Italy", "12", "C3"), listOf("Origin", "Shelf no", "Shelf").map { label -> merged.importedFields.single { it.label == label }.value })
        }
        val joined = joinMedicine(mine, theirs.copy(imported = false), "IQD", moved = true, takePrices = true)
        assertEquals("Italy", joined.importedFields.single { it.label == "Origin" }.value); assertEquals("B2", joined.importedFields.single { it.label == "Shelf" }.value)
        assertEquals("1500".toBigDecimal(), joined.purchasePrice)
    }

    @Test fun aLongManualListCanBeRestoredFromItsBackup() {
        val items = List(5_200) { medicine("m$it", "Medicine $it") }
        val raw = BackupCodec.encode(items, "IQD", PharmacyDefaults.categories)
        assertEquals(5_200, BackupCodec.parse(raw).medicines.size)
    }

    /** A whole shelf moves into another: seconds would look like a frozen app. */
    @Test fun matchingLongListsTakesNoTime() {
        val brands = List(700) { index -> "${"bcdfghklmnprstvz"[index % 16]}${"aeiou"[index % 5]}${"lmnrst"[index % 6]}${('a' + index % 26)}${('a' + index / 26)}ex" }
        val there = List(10_000) { medicine("t$it", "${brands[it % 700]} ${it % 90 + 5} mg tab ${it % 3 + 1}*10") }
        val items = List(3_000) { medicine("i$it", "${brands[it % 700]} ${it % 90 + 500} mg tab") }
        val start = System.nanoTime(); assertEquals(3_000, matchMedicines(items, there).size)
        val took = (System.nanoTime() - start) / 1_000_000
        assertEquals("Took $took ms", true, took < 5_000)
    }
}
