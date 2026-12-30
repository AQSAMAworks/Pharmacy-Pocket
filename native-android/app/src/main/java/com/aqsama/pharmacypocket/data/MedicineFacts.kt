package com.aqsama.pharmacypocket.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * What the pharmacist knows about a pack beyond its selling price. Each fact is an [ImportedField] with a fixed role,
 * so backups, transfers, spreadsheets and the card designer carry it without knowing about it.
 */
val factFields: List<ImportField> = listOf(
    ImportField.WHOLESALE_PRICE, ImportField.QUANTITY, ImportField.STRIPS, ImportField.STRIP_PRICE, ImportField.EXPIRY,
    ImportField.MANUFACTURER, ImportField.PRODUCED, ImportField.BATCH,
)

private val factKeys = mapOf(
    ImportField.WHOLESALE_PRICE to "purchase-price", ImportField.QUANTITY to "stock-quantity",
    ImportField.STRIPS to "strips-per-pack", ImportField.STRIP_PRICE to "strip-price", ImportField.EXPIRY to "expiry-date",
    ImportField.MANUFACTURER to "manufacturer", ImportField.PRODUCED to "production-date", ImportField.BATCH to "batch-number",
)

/** Fields the app itself adds, with the same key in every list. */
internal val ownFactKeys: Set<String> = factKeys.values.toSet()

fun factLabel(field: ImportField): String = when (field) {
    ImportField.WHOLESALE_PRICE -> "Purchase price"
    ImportField.QUANTITY -> "In stock"
    else -> field.label
}

/** The one field that answers for a role. A merged medicine can hold a second one from its source; the first filled one wins. */
fun Medicine.factField(field: ImportField): ImportedField? = importedFields.factField(field)
fun List<ImportedField>.factField(field: ImportField): ImportedField? =
    firstOrNull { it.field == field && it.value.isNotBlank() } ?: firstOrNull { it.field == field }

fun Medicine.fact(field: ImportField): String = factField(field)?.value?.trim().orEmpty()

/**
 * Writes a fact, keeping the place, colour and visibility the person gave it. A blank value takes our own field away.
 * The value is written the app's way, with a dot for decimals, unless it is [typed] and still in the field's own format.
 */
fun List<ImportedField>.withFact(field: ImportField, value: String, typed: Boolean = false): List<ImportedField> {
    val key = requireNotNull(factKeys[field]) { "$field is not a medicine fact." }
    val current = factField(field)
    return when {
        current == null && value.isBlank() -> this
        current == null -> this + ImportedField(key, factLabel(field), value, field,
            onCard = field in listOf(ImportField.WHOLESALE_PRICE, ImportField.QUANTITY, ImportField.STRIPS, ImportField.STRIP_PRICE, ImportField.EXPIRY))
        value.isBlank() && current.key == key -> filterNot { it.key == key }
        else -> map { if (it.key == current.key) it.copy(value = value, priceFormat = if (typed) it.priceFormat else PriceFormat.DOT_DECIMAL) else it }
    }
}
fun Medicine.withFact(field: ImportField, value: String): Medicine = copy(importedFields = importedFields.withFact(field, value))

fun factNumber(value: String): BigDecimal? = value.takeIf { it.isNotBlank() }?.let { runCatching { looseAmount(it) }.getOrNull() }

val Medicine.purchasePrice: BigDecimal? get() = factField(ImportField.WHOLESALE_PRICE)?.let { field ->
    if (field.value.isBlank()) null else runCatching { spreadsheetPrice(field.value, field.priceFormat) }.getOrNull()
}
val Medicine.quantity: Long? get() = factNumber(fact(ImportField.QUANTITY))?.takeIf { it.signum() >= 0 }?.toLong()
val Medicine.stripsPerPack: Int? get() = factNumber(fact(ImportField.STRIPS))?.toInt()?.takeIf { it in 2..1000 }
val Medicine.expiry: YearMonth? get() = looseMonth(fact(ImportField.EXPIRY))

/** The strip price the pharmacist wrote, if any. */
val Medicine.ownStripPrice: Long? get() = factField(ImportField.STRIP_PRICE)?.let { field ->
    if (field.value.isBlank()) null else runCatching { spreadsheetPrice(field.value, field.priceFormat)?.setScale(0, RoundingMode.HALF_UP)?.longValueExact() }.getOrNull()
}

/** What one strip sells for: the price the pharmacist wrote, or else its share of the pack rounded up to a whole unit. */
val Medicine.stripPrice: Long? get() {
    ownStripPrice?.let { return it }
    val strips = stripsPerPack ?: return null
    return official?.takeIf { it > 0 }?.let { (it + strips - 1) / strips }
}

enum class PriceKind(val label: String) { PACK("Pack price"), STRIP("Strip price"), ASKED("If asked"), COST("Purchase price") }

/** One price that moved. No [from] means it was filled in for the first time, no [to] that it was cleared. */
data class PriceChange(val at: Long, val kind: PriceKind, val from: BigDecimal?, val to: BigDecimal?)

private const val KEPT_PRICE_CHANGES = 60
private fun Medicine.price(kind: PriceKind): BigDecimal? = when (kind) {
    PriceKind.PACK -> official?.let(::BigDecimal)
    PriceKind.STRIP -> ownStripPrice?.let(::BigDecimal)
    PriceKind.ASKED -> discounted?.takeUnless { imported }?.let(::BigDecimal)
    PriceKind.COST -> purchasePrice
}

/** The log [next] should carry once it replaces [before]. Kept here so every way of saving records prices alike. */
fun nextPriceLog(before: Medicine, next: Medicine, now: Long): List<PriceChange> {
    val changes = PriceKind.entries.mapNotNull { kind ->
        val from = before.price(kind); val to = next.price(kind)
        if (from == to || from != null && to != null && from.compareTo(to) == 0) null else PriceChange(now, kind, from, to)
    }
    return ((before.priceLog + next.priceLog).distinct().sortedBy { it.at } + changes).takeLast(KEPT_PRICE_CHANGES)
}

val Medicine.priceChangedAt: Long? get() = priceLog.maxOfOrNull { it.at }

fun priceLogToJson(log: List<PriceChange>): JSONArray = JSONArray().apply {
    log.forEach { put(JSONObject().put("at", it.at).put("kind", it.kind.name).put("from", it.from?.let(::plainAmount)).put("to", it.to?.let(::plainAmount))) }
}
/** History is a comfort, not a price: an entry that can't be read is dropped and nothing else is refused because of it. */
fun priceLogFromJson(array: JSONArray?): List<PriceChange> = if (array == null) emptyList() else (0 until minOf(array.length(), KEPT_PRICE_CHANGES)).mapNotNull { index ->
    runCatching {
        val entry = array.getJSONObject(index)
        fun amount(key: String) = if (entry.isNull(key)) null else BigDecimal(entry.getString(key).also { require(it.length <= 40) })
        PriceChange(entry.getLong("at").also { require(it >= 0) }, PriceKind.valueOf(entry.getString("kind")), amount("from"), amount("to"))
    }.getOrNull()
}

fun plainAmount(value: BigDecimal): String = (if (value.signum() == 0) BigDecimal.ZERO else value.stripTrailingZeros()).toPlainString()

fun formatAmount(value: BigDecimal, decimals: Int = 3): String =
    java.text.DecimalFormat(if (decimals == 0) "#,##0" else "#,##0." + "#".repeat(decimals), java.text.DecimalFormatSymbols(java.util.Locale.US)).format(value.setScale(decimals, RoundingMode.HALF_UP))

private val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
fun formatMonth(month: YearMonth): String = "${monthNames[month.monthValue - 1]} ${month.year}"
fun formatDate(at: Long): String = formatDay(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
fun formatMoment(at: Long): String = "${formatDate(at)}, ${java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.US).format(java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()))}"
fun formatDay(day: LocalDate): String = "${day.dayOfMonth} ${monthNames[day.monthValue - 1]} ${day.year}"

/** A pack is good to the last day of the month printed on it. */
fun monthsLeft(expiry: YearMonth, today: LocalDate = LocalDate.now()): Long = ChronoUnit.MONTHS.between(YearMonth.from(today), expiry)
const val EXPIRY_SOON_MONTHS = 6L
fun expiresSoon(expiry: YearMonth?, today: LocalDate = LocalDate.now()): Boolean = expiry != null && monthsLeft(expiry, today) <= EXPIRY_SOON_MONTHS

/** Past, or this month: act now rather than soon. */
fun expiresNow(expiry: YearMonth?, today: LocalDate = LocalDate.now()): Boolean = expiry != null && monthsLeft(expiry, today) <= 0

fun expiryNote(expiry: YearMonth, today: LocalDate = LocalDate.now()): String = when (val months = monthsLeft(expiry, today)) {
    in Long.MIN_VALUE..-1 -> "Expired"
    0L -> "Expires this month"
    1L -> "1 month left"
    in 2L..23L -> "$months months left"
    else -> "${months / 12} years left"
}

private fun latinDigits(value: String): String = buildString {
    value.forEach { char -> append(when (char) {
        in '٠'..'٩' -> '0' + (char - '٠')
        in '۰'..'۹' -> '0' + (char - '۰')
        '٫' -> '.'
        else -> char
    }) }
}

/**
 * Reads an amount the way people and invoices write it: 2'365, 1,483.375, ٢٬٣٦٥, 10472.35 IQD.
 * A lone comma is a decimal point unless exactly three digits follow it.
 */
fun looseAmount(raw: String): BigDecimal? {
    val text = latinDigits(raw).replace(Regex("[\\s\\u00a0'’`٬_]"), "").replace(Regex("(?i)^[^0-9.,+-]+|[^0-9.,]+$"), "")
    if (raw.isBlank()) return null
    require(text.isNotEmpty()) { "“${raw.trim().take(40)}” is not a number" }
    val normalized = when {
        Regex("\\+?\\d{1,3}(,\\d{3})+(\\.\\d+)?").matches(text) -> text.replace(",", "")
        Regex("\\+?\\d+,\\d+").matches(text) -> text.replace(',', '.')
        else -> text
    }
    return requireNotNull(normalized.toBigDecimalOrNull()) { "“${raw.trim().take(40)}” is not a number" }
}

/** Whole selling prices typed with separators or Arabic digits. Null when it isn't a whole nonnegative number. */
fun loosePrice(raw: String): Long? = runCatching { looseAmount(raw)?.longValueExact() }.getOrNull()?.takeIf { it in 0..9_007_199_254_740_991L }

/** 2028-10, 10/2028, 2028/10/31, 31-10-2028, 10.28, 102028: the month and year on a pack, in whichever order. */
fun looseMonth(raw: String): YearMonth? {
    val text = latinDigits(raw.trim())
    if (text.isEmpty()) return null
    monthNames.indexOfFirst { text.contains(it, ignoreCase = true) }.takeIf { it >= 0 }?.let { index ->
        val year = Regex("\\d{4}|\\d{2}$").find(text)?.value?.toInt() ?: return null
        return YearMonth.of(if (year < 100) 2000 + year else year, index + 1)
    }
    var parts = Regex("\\d+").findAll(text).map { it.value }.toList()
    if (parts.size == 1) parts = when (parts[0].length) {
        6 -> if (parts[0].startsWith("20")) listOf(parts[0].take(4), parts[0].drop(4)) else listOf(parts[0].take(2), parts[0].drop(2))
        4 -> listOf(parts[0].take(2), parts[0].drop(2))
        else -> return null
    }
    val (year, month) = when {
        parts.size == 3 && parts[0].length == 4 -> parts[0] to parts[1]
        parts.size == 3 -> parts[2] to parts[1]
        parts.size == 2 && parts[0].length == 4 -> parts[0] to parts[1]
        parts.size == 2 -> parts[1] to parts[0]
        else -> return null
    }
    val fullYear = year.toIntOrNull()?.let { if (year.length <= 2) 2000 + it else it } ?: return null
    return runCatching { YearMonth.of(fullYear, month.toInt()) }.getOrNull()?.takeIf { fullYear in 1900..2999 }
}

fun looseDay(raw: String): LocalDate? {
    val parts = Regex("\\d+").findAll(latinDigits(raw)).map { it.value }.toList()
    if (parts.size < 3) return null
    return runCatching {
        if (parts[0].length == 4) LocalDate.of(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
        else LocalDate.of(parts[2].toInt().let { if (it < 100) 2000 + it else it }, parts[1].toInt(), parts[0].toInt())
    }.getOrNull()
}

/** "2*10 tab" is two strips of ten. A single number ("*30") says nothing about strips, and "1*6" is one tube. */
fun stripsFromName(name: String): Int? {
    val text = latinDigits(name).lowercase()
    if (!Regex("\\b(tabs?|tablets?|caps?|capsules?|caplets?)\\b|حب|كبسول|اشرطة|اشرطه|أشرطة|شريط|باكيت").containsMatchIn(text)) return null
    val match = Regex("(\\d{1,3})\\s*[*x×]\\s*(\\d{1,3})(?![\\d.])").find(text) ?: return null
    return match.groupValues[1].toInt().takeIf { it in 2..100 && match.groupValues[2].toInt() in 2..60 }
}

/** The category a new purchase most likely belongs to, read from the dosage form in its name. */
fun categoryFromName(name: String): String {
    val text = " ${latinDigits(name).lowercase()} "
    fun has(vararg words: String) = words.any { Regex("(?<![a-z\\u0600-\\u06ff])(ال)?$it(?![a-z\\u0600-\\u06ff])").containsMatchIn(text) }
    return when {
        has("eff", "effervescent", "فوار") -> "effervescent"
        has("drops?", "dropper", "قطرات?", "قطرة") -> "drops"
        has("cream", "oint", "ointment", "gel", "lotion", "oil", "كريم", "مرهم", "جل", "زيت") -> "topicals"
        has("vials?", "inf", "iv", "فيال", "مغذي") -> "vials"
        has("amps?", "ampoules?", "inj", "امبول", "أمبول") -> "ampoules"
        has("syr", "syrup", "susp", "suspension", "sachets?", "liquid", "sol", "solution", "شراب", "معلق") -> "syrups"
        has("tabs?", "tablets?", "caps?", "capsules?", "caplets?", "حب", "حبوب", "كبسول", "supp", "vag") -> "tablets"
        has("لصقة", "شريط", "بخاخ", "strips?", "plaster", "bandage", "syringe") -> "supplies"
        else -> "boxes"
    }
}
