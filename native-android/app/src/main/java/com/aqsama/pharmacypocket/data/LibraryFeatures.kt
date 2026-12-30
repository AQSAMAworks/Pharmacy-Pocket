package com.aqsama.pharmacypocket.data

enum class FieldPlacement(val label: String) { TOP("Above name"), BODY("Below price"), FOOTER("Card bottom") }

private val sourceProvenanceKeys = setOf("source-name", "source-currency", "source-price", "source-alternative-price")

/** The pharmacist's identity, placement, and prices survive an enrichment merge. */
fun mergeMedicationDetails(target: Medicine, source: Medicine, sourceCurrency: String): Medicine {
    // What the destination already knows about its own packs is not the source's to replace.
    // It is known by its meaning: a stock count that came from a spreadsheet once still sits under that sheet's column.
    val known = target.importedFields.filter { it.value.isNotBlank() && (it.key in ownFactKeys || it.field in factFields && it.field != ImportField.WHOLESALE_PRICE) }
    val knownKeys = known.mapTo(hashSetOf()) { it.key }; val knownRoles = known.mapTo(hashSetOf()) { it.field }
    val there = target.importedFields.associateBy { it.key }
    val sourceFields = sourceDetailFields(source, sourceCurrency).filterNot { it.field in factFields && it.field in knownRoles }
        // Column 3 of another sheet is another field, whatever its number says.
        .map { field -> if (field.key in knownKeys || there[field.key]?.let { sameField(it, field) } == false) field.apart() else field }.distinctBy { it.key }
    val incomingKeys = sourceFields.mapTo(mutableSetOf()) { it.key }
    // Replace provenance as a group: an absent source discount must clear the old one.
    val fields = target.importedFields.filterNot { it.key in sourceProvenanceKeys || it.key in incomingKeys } + sourceFields.map { field ->
        val existing = target.importedFields.firstOrNull { it.key == field.key }
        field.copy(onCard = existing?.onCard ?: field.onCard, color = existing?.color ?: field.color,
            placement = existing?.placement ?: field.placement)
    }
    require(fields.size <= SpreadsheetLimits.maxFields) { "Too many fields after merging." }
    return target.copy(note = source.note.ifBlank { target.note }, description = source.description.ifBlank { target.description }, importedFields = fields,
        codes = validateCodes((target.codes + source.codes).distinctBy { it.value }), revision = target.revision + 1)
}

/** Two lists may use one key for different things. A role settles it; without one, the label does. */
internal fun sameField(left: ImportedField, right: ImportedField): Boolean =
    left.key in sourceProvenanceKeys || left.field == right.field && (left.field != ImportField.CUSTOM || normalizeSearch(left.label).trim() == normalizeSearch(right.label).trim())

/** The same field under a key of its own. The next merge from the same sheet finds it again. */
internal fun ImportedField.apart(): ImportedField = copy(key = "$key:${normalizeSearch(label).trim()}")

fun sourceDetailFields(item: Medicine, currency: String): List<ImportedField> {
    val retainedProvenance = item.importedFields.filter { it.key in sourceProvenanceKeys }
    val provenance = if (!item.imported && retainedProvenance.isNotEmpty()) retainedProvenance.map { it.copy(onCard = false) } else listOf(
        ImportedField("source-name", "Original name", item.name, ImportField.CUSTOM, false),
        ImportedField("source-currency", "Source price currency", currency, ImportField.CUSTOM, false),
        ImportedField("source-price", "Source pharmacy price", item.official?.toString().orEmpty(), ImportField.CUSTOM, false),
    ) + if (item.discounted != null) listOf(ImportedField("source-alternative-price", "Source alternative price", item.discounted.toString(), ImportField.CUSTOM, false)) else emptyList()
    return (provenance + item.importedFields.map { it.copy(onCard = it.field == ImportField.WHOLESALE_PRICE || it.onCard && it.field in factFields) }).distinctBy { it.key }
}
