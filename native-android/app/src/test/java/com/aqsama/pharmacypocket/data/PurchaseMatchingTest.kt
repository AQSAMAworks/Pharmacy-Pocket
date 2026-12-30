package com.aqsama.pharmacypocket.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class PurchaseMatchingTest {
    private fun medicine(id: String, name: String, official: Long? = 1000) = Medicine(id, "tablets", "general", name, "my note", official = official, discounted = null, createdAt = 1)
    private fun line(name: String, quantity: Long = 10, price: String = "500", company: String = "", bonus: Long? = null, expiry: String = "") =
        PurchaseLine(name = name, quantity = quantity, price = BigDecimal(price), company = company, bonus = bonus, expiry = expiry)
    private fun list(vararg lines: PurchaseLine) = PurchaseList(name = "Test", date = LocalDate.of(2026, 12, 29), lines = lines.toList())

    @Test fun matchesTheSameProductAndAsksAboutNearOnes() {
        val medicines = listOf(medicine("a", "Examplol 500mg Tablets"), medicine("b", "Examplol 250 mg tab"), medicine("c", "Zentest syrup 100 ml"))
        val lines = listOf(line("examplol 500 mg tab"), line("examplol 750 mg tab"), line("zentist 100 ml syr"), line("Newdrug 5 mg"), line("examplol tab 500 mg pioneer", company = "Pioneer"), line("[unreadable] 5 mg"))
        val choices = matchLines(lines, medicines)
        assertEquals(LineChoice.Update("a"), choices[lines[0].id])
        assertEquals("Another strength is another product", LineChoice.Create, choices[lines[1].id])
        assertEquals(LineChoice.Ask(listOf("c")), choices[lines[2].id])
        assertEquals(LineChoice.Create, choices[lines[3].id])
        assertEquals(LineChoice.Update("a"), choices[lines[4].id])
        assertEquals(LineChoice.Skip, choices[lines[5].id])
    }

    @Test fun rememberedPairsAreNotAskedAgain() {
        val medicines = listOf(medicine("c", "Zentest syrup 100 ml"))
        val old = list(line("zentist 100 ml syr").copy(medicineRef = "main::c", appliedAt = 5))
        val next = line("Zentist 100 ml syrup")
        assertEquals(LineChoice.Update("c"), matchLines(listOf(next), medicines, rememberedMatches(listOf(old), "main"))[next.id])
        assertTrue(rememberedMatches(listOf(old), "other").isEmpty())
    }

    @Test fun appliesCostStockAndTheNearestExpiry() {
        val shelf = medicine("a", "Examplol 500 mg").withFact(ImportField.QUANTITY, "4").withFact(ImportField.EXPIRY, "2027-03").withFact(ImportField.WHOLESALE_PRICE, "450")
        val bought = line("Examplol 500 mg", bonus = 2, expiry = "2028-05", company = "Example")
        val updated = applyLine(bought, shelf, ApplyOptions())
        assertEquals(BigDecimal("500"), updated.purchasePrice); assertEquals(16L, updated.quantity)
        assertEquals("Old packs are still on the shelf", YearMonth.of(2027, 3), updated.expiry)
        assertEquals("Example", updated.fact(ImportField.MANUFACTURER)); assertEquals(1000L, updated.official); assertEquals("my note", updated.note)
        assertEquals(YearMonth.of(2028, 5), applyLine(bought, shelf.withFact(ImportField.QUANTITY, "0"), ApplyOptions()).expiry)
        val spread = applyLine(bought, shelf, ApplyOptions(addQuantity = false, spreadBonus = true))
        assertEquals(BigDecimal("416.67"), spread.purchasePrice); assertEquals(4L, spread.quantity)
    }

    @Test fun theSameItemTwiceAddsUpInOneMedicine() {
        val lines = arrayOf(line("Fizz 1*6", 5), line("Fizz 1*6", 10), line("Examplol", 1), line("Crossed").copy(received = false))
        val purchase = list(*lines)
        val medicines = listOf(medicine("a", "Examplol").withFact(ImportField.QUANTITY, "2"))
        val plan = planPurchase(purchase, matchLines(purchase.lines, medicines), medicines, ApplyOptions())
        assertEquals(2, plan.saved.size); assertEquals(1, plan.created.size)
        assertEquals(15L, plan.saved.first { it.id in plan.created }.quantity)
        assertNull(plan.saved.first { it.id in plan.created }.official)
        assertEquals(3L, plan.saved.first { it.id == "a" }.quantity); assertEquals(1L, plan.saved.first { it.id == "a" }.revision.toLong())
        assertEquals(listOf("a"), plan.previous.map { it.id }); assertEquals(lines.take(3).map { it.id }.toSet(), plan.medicineOfLine.keys)
    }

    @Test fun aStripKeepsItsOwnPriceAndOtherwiseTakesItsShare() {
        val pack = Medicine("m", "tablets", "General", "Test", "", official = 1000, discounted = null).withFact(ImportField.STRIPS, "3")
        assertEquals(334L, pack.stripPrice)
        assertEquals(400L, pack.withFact(ImportField.STRIP_PRICE, "400").stripPrice)
        assertEquals(400L, pack.withFact(ImportField.STRIPS, "").withFact(ImportField.STRIP_PRICE, "400").stripPrice)
    }

    @Test fun onlyPricesThatMovedAreLogged() {
        val before = Medicine("m", "tablets", "General", "Test", "", official = 1000, discounted = null).withFact(ImportField.WHOLESALE_PRICE, "700.0")
        assertEquals(emptyList<PriceChange>(), nextPriceLog(before, before.copy(name = "Renamed").withFact(ImportField.WHOLESALE_PRICE, "700"), 5))
        val log = nextPriceLog(before, before.copy(official = 1250).withFact(ImportField.WHOLESALE_PRICE, "").withFact(ImportField.STRIP_PRICE, "500"), 9)
        assertEquals(listOf(PriceKind.PACK, PriceKind.STRIP, PriceKind.COST), log.map { it.kind })
        assertEquals("700.0".toBigDecimal(), log.last().from); assertNull(log.last().to)
    }

    @Test fun aRowThatExplainsTheWholeDifferenceIsOneProblemWithAnAnswer() {
        val wrong = line("Sorbamint", quantity = 8, price = "2500").copy(total = BigDecimal("21000"))
        val list = PurchaseList(name = "Invoice", date = java.time.LocalDate.of(2026, 12, 27), printedTotal = BigDecimal("25000"), lines = listOf(line("Other"), wrong))
        val warning = checkPurchase(list).single()
        assertEquals(BigDecimal("20000"), warning.fix?.total)
        assertEquals(emptyList<PurchaseWarning>(), checkPurchase(list.copy(lines = listOf(list.lines[0], requireNotNull(warning.fix)))))
        // Without that proof, both are still told, and nothing is offered.
        assertEquals(listOf(null, null), checkPurchase(list.copy(printedTotal = BigDecimal("31000"))).map { it.fix })
    }

    @Test fun anUncountedMedicineKeepsItsEarlierDate() {
        val shelf = Medicine("m", "tablets", "General", "Examplol", "", official = 1000, discounted = null).withFact(ImportField.EXPIRY, YearMonth.now().plusMonths(3).toString())
        val later = line("Examplol", expiry = YearMonth.now().plusYears(2).toString())
        assertEquals(YearMonth.now().plusMonths(3), applyLine(later, shelf, ApplyOptions()).expiry)
        val sooner = line("Examplol", expiry = YearMonth.now().plusMonths(1).toString())
        assertEquals(YearMonth.now().plusMonths(1), applyLine(sooner, shelf, ApplyOptions()).expiry)
    }

    @Test fun aPriceChosenDuringThePurchaseIsTheOnlyOneThatChanges() {
        val medicines = listOf("A one", "B two").mapIndexed { index, name -> Medicine("m$index", "tablets", "General", name, "", official = 1000, discounted = null) }
        val purchase = PurchaseList(name = "Invoice", date = java.time.LocalDate.now(), lines = medicines.map { line(it.name) })
        val plan = planPurchase(purchase, matchLines(purchase.lines, medicines), medicines, ApplyOptions(), mapOf(purchase.lines[0].id to 1250L))
        assertEquals(listOf(1250L, 1000L), plan.saved.map { it.official })
    }

    @Test fun theSuggestedPriceKeepsTheMargin() {
        assertEquals(1750L, priceKeepingMargin(1500, BigDecimal("980"), BigDecimal("1050"), "IQD"))
        assertEquals(1608L, priceKeepingMargin(1500, BigDecimal("980"), BigDecimal("1050"), "USD"))
        assertEquals(null, priceKeepingMargin(900, BigDecimal("980"), BigDecimal("1050"), "IQD"))
        assertEquals(null, priceKeepingMargin(null, BigDecimal("980"), BigDecimal("1050"), "IQD"))
    }

    @Test fun aCostIsReadBackAsItWasBoughtWhateverFormatItsFieldHad() {
        val shelf = Medicine("m", "tablets", "General", "Examplol", "", official = 1000, discounted = null,
            importedFields = listOf(ImportedField("col-3", "Cost", "1.234,50", ImportField.WHOLESALE_PRICE, true, priceFormat = PriceFormat.COMMA_DECIMAL)))
        assertEquals(BigDecimal("1234.50"), shelf.purchasePrice)
        for (cost in listOf("980.5", "12.345")) assertEquals(0, BigDecimal(cost).compareTo(applyLine(line("Examplol", price = cost), shelf, ApplyOptions()).purchasePrice))
    }
}
