package com.aqsama.pharmacypocket.data

import com.aqsama.pharmacypocket.ui.acceptPlan
import com.aqsama.pharmacypocket.ui.replaceItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

/** Mistakes an independent review found, each kept from coming back. */
class PurchaseReviewTest {
    private val day = LocalDate.of(2026, 12, 1)
    private fun line(name: String, quantity: Long = 10, price: String? = "500", total: String? = null, bonus: Long? = null) = PurchaseLine(name = name, quantity = quantity, bonus = bonus, price = price?.toBigDecimal(), total = total?.toBigDecimal())

    @Test fun aCorrectedNameIsNotAddedToStockTwice() {
        val old = PurchaseList(name = "One", date = day, lines = listOf(line("Exampol 500 tab").copy(medicineRef = "main::a", appliedAt = 5), line("Other syrup", 3)))
        val fixed = replaceItems(old, PurchaseList(name = "One", date = day, lines = listOf(line("Examplol 500 tab"), line("Other syrup", 3), line("Brand new cream", 10))))
        assertEquals(listOf("main::a", null, null), fixed.lines.map { it.medicineRef })
        // Same numbers alone prove nothing.
        assertNull(replaceItems(old, PurchaseList(name = "One", date = day, lines = listOf(line("Different 500 tab")))).lines.single().appliedAt)
    }

    @Test fun twoInvoicesOfTheSameNumberDoNotOverwriteEachOther() {
        val saved = PurchaseList(name = "Saved", supplier = "Dijla", number = "7", date = day, lines = listOf(line("A")))
        val drafts = List(2) { PurchaseDraft(PurchaseList(name = "Part $it", supplier = "Dijla", number = "7", date = day, lines = listOf(line("Row $it"))), emptyList()) }
        assertEquals(2, acceptPlan(drafts, null, listOf(saved)).map { it.list.id }.distinct().size)
    }

    @Test fun aRowWithOnlyATotalStillHasACost() {
        val row = line("A", quantity = 10, price = null, total = "5000", bonus = 2)
        assertEquals(0, "500".toBigDecimal().compareTo(unitCost(row, ApplyOptions(spreadBonus = false))))
        assertEquals("416.67".toBigDecimal(), unitCost(row, ApplyOptions(spreadBonus = true)))
        assertEquals(0, "500".toBigDecimal().compareTo(unitCost(row.copy(bonus = null), ApplyOptions(spreadBonus = true))))
    }
}
