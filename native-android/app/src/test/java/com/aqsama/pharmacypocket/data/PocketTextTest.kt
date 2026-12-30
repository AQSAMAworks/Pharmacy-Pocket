package com.aqsama.pharmacypocket.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class PocketTextTest {
    private val today = LocalDate.of(2026, 12, 30)

    private val reply = """
        Here is your list:
        ```
        #pocket purchase
        name: Blue Store 101
        supplier: Blue Store
        number: 101
        date: 2026-12-29
        currency: IQD
        total: 41'160.5
        units: 23
        photos: 1, 3
        item | company | qty | bonus | price | total | expiry | produced | batch | strips | received | note
        Examplol 500 mg tab 2*10 | Example Pharma | 10 | 1 | 2365 | 23650 | 2028-05 | | L7 | | |
        سيرم تجريبي 100 ml | مصنع | 5 | | 1'517.1 | 7585.5 | 10/2029 | | | | |
        Crossed cap *30 | Example Pharma | 7 | | 1417.857 | 9925 | | | | | no |

        #pocket purchase
        supplier: Green Store
        number: 9
        date: 28/12/2026
        photos: 2
        item | qty | price | total | shelf
        Gauze | ٤٠ | ١٥٠ | ٦٬٠٠٠ | B2
        ```
    """.trimIndent()

    @Test fun readsAnAgentReplyWithSeveralInvoices() {
        val document = PocketText.parse(reply, today)
        assertEquals(emptyList<String>(), document.skipped)
        assertEquals(2, document.purchases.size)
        val (first, second) = document.purchases
        assertEquals(listOf(1, 3), first.photoNumbers); assertEquals(listOf(2), second.photoNumbers)
        assertEquals("Blue Store 101", first.list.name); assertEquals(LocalDate.of(2026, 12, 29), first.list.date)
        assertEquals(BigDecimal("41160.5"), first.list.printedTotal)
        val (pack, syrup, crossed) = first.list.lines
        assertEquals(10L, pack.quantity); assertEquals(1L, pack.bonus); assertEquals(2, pack.strips); assertEquals("L7", pack.batch); assertEquals("2028-05", pack.expiry)
        assertEquals(BigDecimal("1517.1"), syrup.price); assertEquals("2029-10", syrup.expiry)
        assertFalse(crossed.received)
        assertEquals("Green Store · 9", second.list.name); assertEquals(LocalDate.of(2026, 12, 28), second.list.date)
        val gauze = second.list.lines.single()
        assertEquals(40L, gauze.quantity); assertEquals(0, BigDecimal(6000).compareTo(gauze.total)); assertEquals(listOf("shelf" to "B2"), gauze.extras)
    }

    @Test fun whatIsSharedCanBeReadBack() {
        PocketText.parse(reply, today).purchases.forEach { (list) ->
            val copy = PocketText.parse(PocketText.encode(list), today).purchases.single().list
            assertEquals(list.copy(id = "", createdAt = 0, lines = list.lines.map { it.copy(id = "") }), copy.copy(id = "", createdAt = 0, lines = copy.lines.map { it.copy(id = "") }))
        }
    }

    @Test fun thePromptsOwnExampleIsValid() {
        val list = PocketText.parse(PocketText.agentPrompt.substringBefore("\nRules"), today).purchases.single()
        assertEquals("Examplol 500 mg tab 2*10", list.list.lines.single().name)
        val table = PocketText.parse(PocketText.medicinesPrompt.substringBefore("\nRules"), today).medicines.single()
        assertEquals(1500L, table.rows.single().price)
        assertEquals("980.5", table.rows.single().facts[ImportField.WHOLESALE_PRICE])
    }

    @Test fun readsRenderedTablesTabsAndSpreadsheets() {
        val markdown = "**Supplier:** Blue\n\n| Item | Qty | Price | Total |\n|:---|---:|---|---|\n| **Examplol** | 2 | 5 | 10 |\n"
        assertEquals("Examplol", PocketText.parse(markdown, today).purchases.single().list.lines.single().name)
        assertEquals("Blue", PocketText.parse(markdown, today).purchases.single().list.supplier)
        val tabs = "المادة\tالكمية\tالسعر\tالاجمالي\nدواء\t3\t1,250\t3,750"
        assertEquals(0, BigDecimal(1250).compareTo(PocketText.parse(tabs, today).purchases.single().list.lines.single().price))
        val csv = "item,qty,price,total\n\"Name, with comma\",1,\"1,500\",1500"
        assertEquals("Name, with comma", PocketText.parse(csv, today).purchases.single().list.lines.single().name)
    }

    @Test fun repeatedFreeRowsBecomeABonus() {
        val list = PocketText.parse("item | qty | price | total\nA 5 mg | 10 | 100 | 1000\nA 5 mg | 2 | 100 | \nB | 10+3 | 7 | 70", today).purchases.single().list
        assertEquals(2, list.lines.size)
        assertEquals(2L, list.lines[0].bonus); assertEquals(3L, list.lines[1].bonus)
        assertEquals(BigDecimal("83.33"), list.lines[0].netPrice)
    }

    @Test fun problemsAreReportedAndNothingIsInvented() {
        val document = PocketText.parse("item | qty | price | total\nA | two | 100 | 200\nB | 1 | 5 | 5 | extra\n | 1 | 2 | 2", today)
        assertNull(document.purchases.single().list.lines.single().quantity)
        assertEquals(3, document.skipped.size)
        assertThrows(IllegalArgumentException::class.java) { PocketText.parse("hello there", today) }
        assertFalse(PocketText.looksLikeTable("just a message, with commas")); assertTrue(PocketText.looksLikeTable(reply))
    }

    @Test fun medicineTablesChangeOnlyWhatTheyName() {
        val table = PocketText.parse("#pocket medicines\nname: Shelf\nitem | price | company\nExamplol 500 mg tab | 1,500 | Example", today).medicines.single()
        val existing = Medicine("m1", "tablets", "general", "examplol 500mg tablets", "keep me", official = 900, discounted = 800, createdAt = 5).withFact(ImportField.QUANTITY, "4")
        val (items) = tableToMedicines(table, listOf(existing), PharmacyDefaults.categories)
        val updated = items.single()
        assertEquals("m1", updated.id); assertEquals(1500L, updated.official); assertEquals(800L, updated.discounted)
        assertEquals("keep me", updated.note); assertEquals(4L, updated.quantity); assertEquals("Example", updated.fact(ImportField.MANUFACTURER))
        assertEquals(existing.revision + 1, updated.revision)
    }

    @Test fun medicineListsRoundTrip() {
        val item = Medicine("m1", "tablets", "general", "Examplol 500 mg", "two | parts", official = 1500, discounted = null, createdAt = 5)
            .withFact(ImportField.WHOLESALE_PRICE, "980.5").withFact(ImportField.EXPIRY, "2028-05").withFact(ImportField.STRIPS, "2")
        val back = tableToMedicines(PocketText.parse(PocketText.encode("Shelf", "IQD", listOf(item), PharmacyDefaults.categories), today).medicines.single(), emptyList(), PharmacyDefaults.categories).first.single()
        assertEquals("tablets", back.category); assertEquals(1500L, back.official); assertEquals(BigDecimal("980.5"), back.purchasePrice)
        assertEquals(YearMonth.of(2028, 5), back.expiry); assertEquals("two / parts", back.note); assertEquals(750L, back.stripPrice)
    }

    @Test fun looseValues() {
        mapOf("2'365" to "2365", "1,483.375" to "1483.375", "1,500" to "1500", "12,5" to "12.5", "٢٬٣٦٥" to "2365", "10472.35 IQD" to "10472.35", "1 200" to "1200").forEach { (raw, expected) ->
            assertEquals(raw, 0, BigDecimal(expected).compareTo(looseAmount(raw)))
        }
        assertNull(loosePrice("12.5")); assertNull(loosePrice("abc")); assertEquals(1500L, loosePrice("١٬٥٠٠"))
        listOf("2028-10", "10/2028", "2028/10/31", "31-10-2028", "10.28", "102028", "202810", "Oct 2028", "١٠/٢٠٢٨").forEach { assertEquals(it, YearMonth.of(2028, 10), looseMonth(it)) }
        assertNull(looseMonth("2028-13")); assertNull(looseMonth("soon"))
        assertEquals(2, stripsFromName("examplol tab 2*10")); assertNull(stripsFromName("relax cap *30")); assertNull(stripsFromName("fizz 1*6 tab")); assertNull(stripsFromName("plaster 2*10"))
    }

    @Test fun checksNameWhatToCompare() {
        val list = PocketText.parse("#pocket purchase\ntotal: 1000\nunits: 9\ndate: 2026-12-29\nitem | qty | price | total | expiry | received\nA | 2 | 100 | 300 | 2028-01 |\nB | 3 | 100 | 300 | 2200-01 | no\nC | 1 | 1 | 1 | 2026-11 |", today).purchases.single().list
        val warnings = checkPurchase(list).map { it.text }
        assertTrue(warnings.toString(), warnings.any { "601" in it && "1,000" in it && "399" in it && "missing" in it })
        assertTrue(warnings.any { "6 units" in it }); assertTrue(warnings.any { "still charged: 300" in it })
        assertTrue(warnings.any { it.startsWith("A:") && "200" in it }); assertTrue(warnings.any { it.startsWith("B:") && "2200" in it }); assertTrue(warnings.any { it.startsWith("C:") && "expired" in it })
    }
}
