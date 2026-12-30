package com.aqsama.pharmacypocket.data

/** Where one medicine goes: it joins [targetId], or arrives as a medicine of its own. */
data class MedicineMove(val sourceId: String, val targetId: String?)

/** What a move did, and everything needed to take it back. [arrived] maps each source medicine to the one it is in now. */
data class MoveResult(val source: AppSnapshot, val previous: List<Medicine>, val created: List<String>, val photosAdded: List<String>, val arrived: Map<String, String>)

/** Finds each medicine in another list by its package code, then by its name. Near names are asked about, never guessed. */
fun matchMedicines(items: List<Medicine>, existing: List<Medicine>): Map<String, LineChoice> {
    val owners = existing.flatMap { item -> item.codes.map { it.value to item.id } }.toMap()
    val byName = matchLines(items.map { PurchaseLine(id = it.id, name = it.name, company = it.fact(ImportField.MANUFACTURER)) }, existing)
    return items.associate { item ->
        val byCode = item.codes.mapNotNull { owners[it.value] }.distinct()
        item.id to if (byCode.size == 1) LineChoice.Update(byCode.single()) else byName[item.id]?.takeUnless { it is LineChoice.Skip } ?: LineChoice.Create
    }
}

/**
 * [target] after [source] joins it. Its name, category, favourite and notes stay; the newer cost arrives, and with [takePrices]
 * the newer selling prices too. Packs are added only when they really [moved].
 */
fun joinMedicine(target: Medicine, source: Medicine, currency: String, moved: Boolean, takePrices: Boolean): Medicine {
    var item = if (source.imported) mergeMedicationDetails(target, source, currency) else target.copy(
        note = target.note.ifBlank { source.note }, description = target.description.ifBlank { source.description },
        codes = validateCodes((target.codes + source.codes).distinctBy { it.value }), revision = target.revision + 1)
    if (takePrices && source.official != null) {
        val price = source.official
        // An old lower price for those who ask is no longer lower once the pack costs less than it.
        item = item.copy(official = price, discounted = source.discounted ?: item.discounted?.takeIf { it < price })
        source.ownStripPrice?.let { item = item.withFact(ImportField.STRIP_PRICE, it.toString()) }
    }
    if (source.imported) return item
    source.purchasePrice?.let { item = item.withFact(ImportField.WHOLESALE_PRICE, plainAmount(it)) }
    for (field in listOf(ImportField.STRIPS, ImportField.MANUFACTURER)) if (item.fact(field).isBlank() && source.fact(field).isNotBlank()) item = item.withFact(field, source.fact(field))
    if (arrivingDateWins(target, source.expiry)) for (field in listOf(ImportField.EXPIRY, ImportField.PRODUCED, ImportField.BATCH)) source.fact(field).takeIf { it.isNotBlank() }?.let { item = item.withFact(field, it) }
    if (moved) source.quantity?.let { item = item.withFact(ImportField.QUANTITY, ((target.quantity ?: 0) + it).toString()) }
    val known = item.importedFields.flatMapTo(hashSetOf()) { listOf(it.key, normalizeSearch(it.label)) }
    val extras = source.importedFields.filter { it.key !in ownFactKeys && it.value.isNotBlank() && it.key !in known && normalizeSearch(it.label) !in known }
    return item.copy(importedFields = (item.importedFields + extras).take(SpreadsheetLimits.maxFields))
}

/** While older packs may still be on the shelf, the date that matters is the one that comes first. Never counted is not the same as none left. */
internal fun arrivingDateWins(shelf: Medicine?, arriving: java.time.YearMonth?): Boolean {
    val before = shelf?.expiry
    val olderPacks = shelf?.quantity?.let { it > 0 } ?: (before != null && monthsLeft(before) >= 0)
    return arriving != null && !(before != null && olderPacks && before < arriving)
}
