package com.aqsama.pharmacypocket.data

import java.math.BigDecimal
import java.util.UUID

/** What a purchase row will do to the medicine list. */
sealed interface LineChoice {
    data object Skip : LineChoice
    data object Create : LineChoice
    data class Update(val medicineId: String) : LineChoice
    /** Similar, not the same: the pharmacist decides. A guess here would put one drug's cost on another. */
    data class Ask(val suggestions: List<String>) : LineChoice
}

private val unitWords = mapOf("tablets" to "tab", "tablet" to "tab", "tabs" to "tab", "capsules" to "cap", "capsule" to "cap", "caps" to "cap", "syrup" to "syr", "suspension" to "susp",
    "ampoule" to "amp", "ampoules" to "amp", "amps" to "amp", "ointment" to "oint", "injection" to "inj", "drops" to "drop", "gm" to "g", "gram" to "g", "suppository" to "supp", "suppositories" to "supp",
    "mcg" to "ug", "µg" to "ug", "μg" to "ug", "ملغم" to "mg", "ملغ" to "mg", "مل" to "ml", "غم" to "g")

private val wordPattern = Regex("[a-z\\u00b5\\u03bc]+|[\\u0621-\\u064a]+|\\d+(?:[.,]\\d+)*")
private fun words(name: String): List<String> = wordPattern.findAll(normalizeSearch(name)).map { unitWords[it.value] ?: it.value }.toList()

/** The same product however it was typed: order, case, spacing and the maker's name don't count. Every number does. */
fun productKey(name: String, company: String = ""): String = productKey(words(name), company)

private fun productKey(all: List<String>, company: String): String {
    val maker = if (company.isBlank()) emptySet() else words(company).toSet()
    val kept = if (maker.isEmpty()) all else all.filterIndexed { index, word -> index == 0 || word !in maker }
    return kept.sorted().joinToString(" ")
}

/** A name taken apart once, because a long list compares it thousands of times. */
private class NameParts(val words: List<String>) {
    val first = words.firstOrNull().orEmpty()
    val numbers = words.filter { it[0].isDigit() }.sorted()
    val letters = words.filterNot { it[0].isDigit() }.toSet()
}

/** A brand misread by one letter should still be offered. */
private fun nearFirst(a: String, b: String) = a == b || editDistance(a, b) <= 1 + a.length / 6

/** 0 when any strength or pack size differs: a near name with another number is another product. */
fun productSimilarity(left: String, right: String): Double = similarity(NameParts(words(left)), NameParts(words(right)))

private fun similarity(a: NameParts, b: NameParts): Double {
    if (a.letters.isEmpty() || b.letters.isEmpty()) return 0.0
    val shorter = if (a.numbers.size <= b.numbers.size) a.numbers else b.numbers
    val longer = (if (a.numbers.size <= b.numbers.size) b.numbers else a.numbers).toMutableList()
    if (!shorter.all { longer.remove(it) } || !nearFirst(a.first, b.first)) return 0.0
    val base = a.letters.count { it in b.letters }.toDouble() / minOf(a.letters.size, b.letters.size)
    return if (a.first == b.first) (0.5 + base / 2) else 0.4 + base / 2
}

private fun editDistance(a: String, b: String): Int {
    if (kotlin.math.abs(a.length - b.length) > 3) return 9
    var row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val next = IntArray(b.length + 1); next[0] = i
        for (j in 1..b.length) next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        row = next
    }
    return row[b.length]
}

/**
 * [remembered] maps the product key of earlier purchases to the medicine they were added to, so a pairing the pharmacist
 * made once is not asked again. Without [near] only the same product is looked for; [onEach] may stop a long search by throwing.
 */
fun matchLines(lines: List<PurchaseLine>, medicines: List<Medicine>, remembered: Map<String, String> = emptyMap(), near: Boolean = true, onEach: () -> Unit = {}): Map<String, LineChoice> {
    val byId = medicines.associateBy { it.id }
    val parts = medicines.map { it to NameParts(words(it.name)) }
    val byKey = parts.groupBy({ (item, name) -> productKey(name.words, item.fact(ImportField.MANUFACTURER)) }, { it.first })
    // By first letter, then by first word: whole families are passed over with one comparison.
    val families = if (near) parts.groupBy { it.second.first }.entries.groupBy { it.key.take(1) } else emptyMap()
    return lines.associate { line ->
        onEach()
        val name = NameParts(words(line.name))
        val key = productKey(name.words, line.company)
        val same = byKey[key].orEmpty()
        val choice = when {
            !line.received || line.name.contains("[unreadable]", ignoreCase = true) -> LineChoice.Skip
            remembered[key]?.let { it in byId } == true -> LineChoice.Update(requireNotNull(remembered[key]))
            same.size == 1 -> LineChoice.Update(same.single().id)
            same.size > 1 -> LineChoice.Ask(same.map { it.id }.take(4))
            else -> families[name.first.take(1)].orEmpty().filter { nearFirst(name.first, it.key) }.flatMap { it.value }
                .map { (item, other) -> item.id to similarity(name, other) }.filter { it.second >= 0.7 }.sortedByDescending { it.second }.take(3).map { it.first }
                .let { if (it.isEmpty()) LineChoice.Create else LineChoice.Ask(it) }
        }
        line.id to choice
    }
}

data class ApplyOptions(val addQuantity: Boolean = true, val spreadBonus: Boolean = false)

fun unitCost(line: PurchaseLine, options: ApplyOptions): BigDecimal? =
    if (options.spreadBonus) line.netPrice else line.paidPrice ?: line.netPrice

/** The medicine after this purchase. Selling prices, names, categories and everything else the pharmacist wrote stay. */
fun applyLine(line: PurchaseLine, existing: Medicine?, options: ApplyOptions, category: String = categoryFromName(line.name)): Medicine {
    var item = existing ?: Medicine(id = "med-${UUID.randomUUID()}", category = category, subcategory = PharmacyDefaults.generalSubcategory, name = line.name.trim(),
        note = line.note, official = line.sellingPrice, discounted = null, createdAt = System.currentTimeMillis())
    fun fact(field: ImportField, value: String, replace: Boolean = true) {
        if (value.isNotBlank() && (replace || item.fact(field).isBlank())) item = item.withFact(field, value)
    }
    val stockBefore = existing?.quantity
    unitCost(line, options)?.let { fact(ImportField.WHOLESALE_PRICE, plainAmount(it)) }
    if (options.addQuantity && line.units > 0) fact(ImportField.QUANTITY, ((stockBefore ?: 0) + line.units).toString())
    line.strips?.takeIf { it > 1 }?.let { fact(ImportField.STRIPS, it.toString(), replace = false) }
    fact(ImportField.MANUFACTURER, line.company, replace = false)
    val expiry = looseMonth(line.expiry)
    if (expiry != null && arrivingDateWins(existing, expiry)) {
        fact(ImportField.EXPIRY, expiry.toString()); fact(ImportField.PRODUCED, line.produced); fact(ImportField.BATCH, line.batch)
    }
    if (item.official == null && line.sellingPrice != null) item = item.copy(official = line.sellingPrice)
    val known = item.importedFields.mapTo(hashSetOf()) { normalizeSearch(it.label) }
    val extras = line.extras.filter { it.second.isNotBlank() && normalizeSearch(it.first) !in known }
        .map { ImportedField("custom-${UUID.randomUUID()}", it.first.trim().ifEmpty { "Info" }, it.second, ImportField.CUSTOM, onCard = false) }
    item = item.copy(importedFields = (item.importedFields + extras).take(SpreadsheetLimits.maxFields))
    return item.copy(revision = (existing?.revision ?: -1) + 1)
}

/** Every purchase of one medicine, newest first. */
data class PurchaseRecord(val list: PurchaseList, val line: PurchaseLine)
fun purchaseHistory(lists: List<PurchaseList>, listKey: String, medicineId: String): List<PurchaseRecord> {
    val ref = ListMedicineRef(listKey, medicineId).encode()
    return lists.filter { it.deletedAt == null }.flatMap { list -> list.lines.filter { it.medicineRef == ref }.map { PurchaseRecord(list, it) } }.sortedByDescending { it.list.date }
}

fun rememberedMatches(lists: List<PurchaseList>, listKey: String): Map<String, String> = buildMap {
    lists.sortedBy { it.date }.forEach { list -> list.lines.forEach { line ->
        line.medicineRef?.takeIf { it.startsWith("$listKey::") }?.let { put(productKey(line.name, line.company), ListMedicineRef.decode(it).medicineId) }
    } }
}

/** A shared medicine table turned into medicines for a new or an existing list. Columns the table lacks change nothing. */
fun tableToMedicines(table: MedicineTable, existing: List<Medicine>, categories: List<Category>): Pair<List<Medicine>, List<Category>> {
    val byKey = existing.filter { !it.imported }.groupBy { productKey(it.name, it.fact(ImportField.MANUFACTURER)) }
    val owned = existing.flatMap { item -> item.codes.map { it.value to item.id } }.toMap()
    val known = categories.toMutableList()
    val used = hashSetOf<String>()
    val now = System.currentTimeMillis()
    val items = table.rows.mapIndexed { index, row ->
        val match = byKey[productKey(row.name, row.facts[ImportField.MANUFACTURER].orEmpty())]?.singleOrNull()?.takeIf { used.add(it.id) }
        val category = row.category?.let { title ->
            val wanted = normalizeSearch(title.trim())
            known.firstOrNull { it.id != "all" && wanted in listOf(normalizeSearch(it.id), normalizeSearch(it.label), normalizeSearch(it.arabic)) }?.id
                ?: Category("category-${UUID.randomUUID()}", title.trim().take(80), title.trim().take(80), "#758790").also { known += it }.id
        }
        var item = match ?: Medicine("med-${UUID.randomUUID()}", category ?: categoryFromName(row.name), PharmacyDefaults.generalSubcategory, row.name, "", official = null, discounted = null, createdAt = now - index)
        item = item.copy(category = category ?: item.category, subcategory = row.subcategory ?: item.subcategory, official = row.price ?: item.official, discounted = row.asked ?: item.discounted,
            note = row.note?.takeIf { it.isNotBlank() } ?: item.note, description = row.description?.takeIf { it.isNotBlank() } ?: item.description, revision = item.revision + if (match != null) 1 else 0,
            codes = (item.codes + row.codes.filter { code -> owned[code.value].let { it == null || it == item.id } }).distinctBy { it.value }.take(20))
        row.facts.forEach { (field, value) -> if (value.isNotBlank()) item = item.withFact(field, value) }
        row.extras.forEach { (label, value) ->
            val current = item.importedFields.firstOrNull { it.label == label }
            item = item.copy(importedFields = if (current != null) item.importedFields.map { if (it.key == current.key) it.copy(value = value) else it }
            else (item.importedFields + ImportedField("custom-${UUID.randomUUID()}", label, value, ImportField.CUSTOM, onCard = false)).take(SpreadsheetLimits.maxFields))
        }
        item
    }
    return items to known
}

class ApplyPlan(val saved: List<Medicine>, val previous: List<Medicine>, val created: List<String>, val medicineOfLine: Map<String, String>)

/** A price that keeps the share of profit the old one had, rounded up to what people pay with. */
fun priceKeepingMargin(price: Long?, oldCost: BigDecimal?, newCost: BigDecimal?, currency: String): Long? {
    if (price == null || price <= 0 || oldCost == null || newCost == null || oldCost.signum() <= 0 || BigDecimal(price) <= oldCost || newCost.compareTo(oldCost) == 0) return null
    val step = BigDecimal(if (currency == "IQD") 250 else 1)
    val wanted = BigDecimal(price).multiply(newCost).divide(oldCost, 6, java.math.RoundingMode.HALF_UP)
    return wanted.divide(step, 0, java.math.RoundingMode.CEILING).multiply(step).toLong().takeIf { it != price }
}

/** Rows are applied one after another: the same item twice on an invoice adds up in one medicine. */
fun planPurchase(list: PurchaseList, choices: Map<String, LineChoice>, medicines: List<Medicine>, options: ApplyOptions, prices: Map<String, Long> = emptyMap()): ApplyPlan {
    val before = medicines.associateBy { it.id }
    val start = System.currentTimeMillis()
    val now = linkedMapOf<String, Medicine>()
    val createdByKey = hashMapOf<String, String>(); val created = mutableListOf<String>(); val ofLine = linkedMapOf<String, String>()
    list.lines.filter { it.received && it.appliedAt == null }.forEach { line ->
        val key = productKey(line.name, line.company)
        val id = when (val choice = choices[line.id]) { is LineChoice.Update -> choice.medicineId; LineChoice.Create -> createdByKey[key]; else -> return@forEach }
        val current = id?.let { now[it] ?: before[it] }
        val item = applyLine(line, current, options).let { made -> prices[line.id]?.let { made.copy(official = it) } ?: made }
            // Newest comes first in a list, so a millisecond less for each keeps the order of the paper.
            .let { made -> if (current == null) made.copy(createdAt = start - created.size) else made }
        if (current == null) { created += item.id; createdByKey[key] = item.id }
        now[item.id] = item; ofLine[line.id] = item.id
    }
    // One save is one revision, however many rows it took.
    return ApplyPlan(now.values.map { item -> before[item.id]?.let { item.copy(revision = it.revision + 1) } ?: item.copy(revision = 0) },
        now.keys.mapNotNull(before::get), created, ofLine)
}
