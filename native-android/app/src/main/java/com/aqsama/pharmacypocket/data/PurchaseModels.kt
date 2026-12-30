package com.aqsama.pharmacypocket.data

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** One row of a supplier's invoice. [quantity] was paid for, [bonus] came free with it. */
data class PurchaseLine(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val company: String = "",
    val quantity: Long? = null,
    val bonus: Long? = null,
    val price: BigDecimal? = null,
    val total: BigDecimal? = null,
    val sellingPrice: Long? = null,
    val expiry: String = "",
    val produced: String = "",
    val batch: String = "",
    val strips: Int? = null,
    val note: String = "",
    val received: Boolean = true,
    val extras: List<Pair<String, String>> = emptyList(),
    /** The medicine this row was added to, as `listKey::medicineId`. */
    val medicineRef: String? = null,
    val appliedAt: Long? = null,
) {
    val units: Long get() = (quantity ?: 0) + (bonus ?: 0)
    val amount: BigDecimal? get() = total ?: price?.let { cost -> quantity?.let { cost.multiply(BigDecimal(it)) } }
    /** What was paid for one unit, worked out from the row's total when the invoice doesn't print it. */
    val paidPrice: BigDecimal? get() = price ?: quantity?.takeIf { it > 0 }?.let { total?.divide(BigDecimal(it), 3, java.math.RoundingMode.HALF_UP) }
    /** What a unit really cost once the free ones are counted. */
    val netPrice: BigDecimal? get() = if ((bonus ?: 0) > 0 && units > 0) amount?.divide(BigDecimal(units), 2, java.math.RoundingMode.HALF_UP) else paidPrice
}

data class PurchasePhoto(val id: String, val version: Int = 0)

data class PurchaseList(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val supplier: String = "",
    val number: String = "",
    val date: LocalDate,
    val currency: String = "IQD",
    val printedTotal: BigDecimal? = null,
    val printedUnits: Long? = null,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
    val lines: List<PurchaseLine> = emptyList(),
    val photos: List<PurchasePhoto> = emptyList(),
) {
    val receivedTotal: BigDecimal get() = lines.filter { it.received }.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add)
    val missingTotal: BigDecimal get() = lines.filter { !it.received }.mapNotNull { it.amount }.fold(BigDecimal.ZERO, BigDecimal::add)
    val waiting: List<PurchaseLine> get() = lines.filter { it.received && it.appliedAt == null }
    val stage: PurchaseStage get() = when {
        lines.isEmpty() -> PurchaseStage.NEEDS_ITEMS
        waiting.isNotEmpty() -> PurchaseStage.TO_ADD
        else -> PurchaseStage.DONE
    }
}

enum class PurchaseStage { NEEDS_ITEMS, TO_ADD, DONE }

/** [fix] is the row as it should read, when the invoice itself proves which number is wrong. */
data class PurchaseWarning(val text: String, val lineId: String? = null, val fix: PurchaseLine? = null)

private val tolerance = BigDecimal("1")

private fun wrongTotal(line: PurchaseLine): BigDecimal? {
    val expected = (line.price ?: return null).multiply(BigDecimal(line.quantity ?: return null))
    return expected.takeIf { line.total != null && it.subtract(line.total).abs() > tolerance }
}

/** The one row whose own sum is off by exactly what the whole invoice is off by. */
private fun provenFix(list: PurchaseList): PurchaseLine? {
    val printed = list.printedTotal ?: return null
    val sum = list.receivedTotal + list.missingTotal
    if (printed.subtract(sum).abs() <= tolerance) return null
    return list.lines.mapNotNull { line -> wrongTotal(line)?.let { line.copy(total = it) } }
        .filter { fixed -> val line = list.lines.first { it.id == fixed.id }; printed.subtract(sum - line.total!! + fixed.total!!).abs() <= tolerance }.singleOrNull()
}

/** Arithmetic a reader of photos gets wrong first. Every warning names what to compare with the paper. */
fun checkLine(line: PurchaseLine, date: LocalDate? = null): List<String> = buildList {
    if (line.name.contains("[unreadable]", ignoreCase = true)) add("Name could not be read")
    if (line.quantity == null && line.bonus == null) add("No quantity")
    if (line.price == null && line.total == null) add("No price")
    wrongTotal(line)?.let { add("${line.quantity} × ${formatAmount(line.price!!)} is ${formatAmount(it)}, not ${formatAmount(line.total!!)}") }
    if (line.expiry.isNotBlank()) {
        val month = looseMonth(line.expiry)
        val bought = date ?: LocalDate.now()
        when {
            month == null -> add("Expiry “${line.expiry}” is not a date")
            monthsLeft(month, bought) > 15 * 12 -> add("Expiry ${month.year} looks like a misprint")
            monthsLeft(month, bought) < 0 -> add("Already expired when bought")
        }
    }
}

fun checkPurchase(list: PurchaseList): List<PurchaseWarning> = buildList {
    if (list.lines.isEmpty()) return@buildList
    val fix = provenFix(list)
    if (fix != null) add(PurchaseWarning("${fix.name}: ${fix.quantity} × ${formatAmount(fix.price!!)} is ${formatAmount(fix.total!!)}, not ${formatAmount(list.lines.first { it.id == fix.id }.total!!)}. With that the rows match the invoice's total.", fix.id, fix))
    else list.printedTotal?.let { printed ->
        val sum = list.receivedTotal + list.missingTotal
        val difference = printed.subtract(sum)
        if (difference.abs() > tolerance) add(PurchaseWarning(
            "The rows add up to ${formatAmount(sum)}. The invoice says ${formatAmount(printed)}: ${formatAmount(difference.abs())} ${if (difference.signum() > 0) "is missing" else "too much"}."))
    }
    list.printedUnits?.let { printed ->
        val units = list.lines.sumOf { it.units }
        if (units != printed) add(PurchaseWarning("The rows hold $units units. The invoice says $printed."))
    }
    list.lines.filter { !it.received }.takeIf { it.isNotEmpty() && list.missingTotal.signum() > 0 }?.let { missing ->
        add(PurchaseWarning("${missing.size} not received, but still charged: ${formatAmount(list.missingTotal)} ${list.currency}.", missing.first().id))
    }
    list.lines.forEach { line -> checkLine(line, list.date).filterNot { fix?.id == line.id && it.startsWith("${line.quantity} × ") }.forEach { add(PurchaseWarning("${line.name}: $it", line.id)) } }
}

internal fun PurchaseLine.toJson(): JSONObject = JSONObject().apply {
    put("id", id); put("name", name)
    fun text(key: String, value: String) { if (value.isNotBlank()) put(key, value) }
    text("company", company); text("expiry", expiry); text("produced", produced); text("batch", batch); text("note", note)
    quantity?.let { put("quantity", it) }; bonus?.let { put("bonus", it) }; strips?.let { put("strips", it) }
    price?.let { put("price", plainAmount(it)) }; total?.let { put("total", plainAmount(it)) }; sellingPrice?.let { put("sellingPrice", it) }
    if (!received) put("received", false)
    if (extras.isNotEmpty()) put("extras", JSONArray().apply { extras.forEach { put(JSONArray(listOf(it.first, it.second))) } })
    medicineRef?.let { put("medicineRef", it) }; appliedAt?.let { put("appliedAt", it) }
}

internal fun purchaseLineFromJson(obj: JSONObject): PurchaseLine {
    fun text(key: String, limit: Int = 300) = obj.optString(key, "").take(limit)
    fun number(key: String): Long? = if (obj.has(key)) obj.getLong(key).also { require(it in 0..9_007_199_254_740_991L) { "Invalid $key." } } else null
    fun amount(key: String): BigDecimal? = if (obj.has(key)) BigDecimal(obj.getString(key)).also { require(it.signum() >= 0) { "Invalid $key." } } else null
    val extras = obj.optJSONArray("extras")
    return PurchaseLine(
        id = obj.getString("id").also { require(it.length in 1..64) { "Invalid row ID." } },
        name = text("name").also { require(it.isNotBlank()) { "A purchase row has no name." } },
        company = text("company"), quantity = number("quantity"), bonus = number("bonus"), price = amount("price"), total = amount("total"),
        sellingPrice = number("sellingPrice"), expiry = text("expiry", 40), produced = text("produced", 40), batch = text("batch", 80),
        strips = number("strips")?.toInt()?.takeIf { it in 1..1000 }, note = text("note", 1000), received = obj.optBoolean("received", true),
        extras = if (extras == null) emptyList() else List(minOf(extras.length(), 20)) { index -> extras.getJSONArray(index).let { it.getString(0).take(80) to it.getString(1).take(500) } },
        medicineRef = obj.optString("medicineRef").takeIf { it.isNotEmpty() }, appliedAt = number("appliedAt"),
    )
}

internal fun PurchaseList.headerJson(): JSONObject = JSONObject().apply {
    put("id", id); put("name", name); put("supplier", supplier); put("number", number); put("date", date.toString())
    put("currency", currency); put("note", note); put("createdAt", createdAt)
    printedTotal?.let { put("total", plainAmount(it)) }; printedUnits?.let { put("units", it) }
}

internal fun purchaseHeaderFromJson(obj: JSONObject): PurchaseList = PurchaseList(
    id = obj.getString("id").also { require(Regex("[a-f0-9-]{36}").matches(it)) { "Invalid purchase list ID." } },
    name = obj.getString("name").trim().take(100).ifEmpty { "Purchase list" },
    supplier = obj.optString("supplier").take(200), number = obj.optString("number").take(80), date = LocalDate.parse(obj.getString("date")),
    currency = obj.optString("currency", "IQD").trim().take(24).ifEmpty { "IQD" }, note = obj.optString("note").take(2000),
    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
    printedTotal = if (obj.has("total")) BigDecimal(obj.getString("total")) else null,
    printedUnits = if (obj.has("units")) obj.getLong("units") else null,
)
