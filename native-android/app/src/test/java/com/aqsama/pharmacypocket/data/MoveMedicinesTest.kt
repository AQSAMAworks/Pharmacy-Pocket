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
}
