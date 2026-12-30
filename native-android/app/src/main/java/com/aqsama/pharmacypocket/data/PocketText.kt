package com.aqsama.pharmacypocket.data

import java.math.BigDecimal
import java.time.LocalDate

/** A row of a shared medicine table. A null field was not in the table and leaves the existing value alone. */
data class MedicineTableRow(val name: String, val price: Long?, val asked: Long?, val category: String?, val subcategory: String?, val note: String?,
    val description: String?, val facts: Map<ImportField, String>, val codes: List<MedicineCode>, val extras: List<Pair<String, String>>)
data class MedicineTable(val name: String, val currency: String?, val rows: List<MedicineTableRow>)

/** [photoNumbers] says which of the attached photos (counted from 1) show this list. */
data class PurchaseDraft(val list: PurchaseList, val photoNumbers: List<Int> = emptyList())
data class PocketDocument(val purchases: List<PurchaseDraft>, val medicines: List<MedicineTable>, val skipped: List<String>)

/**
 * Pocket text: lists as plain text that a person can read, a chat can carry and an agent can write without mistakes.
 *
 * A block is a `#pocket` line, `key: value` lines, a header row and one row per item with `|` between cells. Columns are
 * known by their title, in any order, in English or Arabic; a column nobody knows is kept as extra information.
 * Reading is forgiving on purpose: a rendered table arrives with tabs, a chat adds words around it, invoices write 2'365.
 */
object PocketText {
    const val maxCharacters = 2_000_000
    private const val maxRows = 5_000

    private enum class Kind { PURCHASE, MEDICINES }
    private enum class Column {
        NAME, COMPANY, QUANTITY, BONUS, PRICE, COST, TOTAL, SELLING, ASKED, EXPIRY, PRODUCED, BATCH, STRIPS, STRIP_PRICE, RECEIVED,
        NOTE, DESCRIPTION, CATEGORY, SUBCATEGORY, CODES, INDEX,
    }

    private val columnNames: Map<String, Column> = buildMap {
        fun names(column: Column, vararg titles: String) = titles.forEach { put(key(it), column) }
        names(Column.NAME, "item", "name", "item name", "product", "medicine", "material", "description of goods", "اسم المادة", "المادة", "الاسم", "اسم", "اسم الدواء", "الدواء", "الصنف")
        names(Column.COMPANY, "company", "manufacturer", "maker", "brand", "الشركة", "الشركة المصنعة", "المصنع", "المنشأ")
        names(Column.QUANTITY, "qty", "quantity", "count", "units", "stock", "in stock", "الكمية", "العدد", "كمية")
        names(Column.BONUS, "bonus", "free", "بونص", "مجاني", "هدية", "الهدية")
        names(Column.PRICE, "price", "unit price", "pack price", "box price", "سعر العلبة", "سعر الباكيت", "سعر الباكت", "السعر", "سعر", "سعر المفرد", "سعر الوحدة")
        names(Column.COST, "cost", "purchase price", "purchase", "buy", "سعر الشراء", "الشراء", "الكلفة")
        names(Column.TOTAL, "total", "amount", "line total", "الاجمالي", "المجموع", "المبلغ", "الاجمالى")
        names(Column.SELLING, "sell", "selling price", "official", "official price", "retail", "سعر البيع", "البيع")
        names(Column.ASKED, "if asked", "asked", "discounted", "discount price", "السعر المخفض", "بعد الخصم")
        names(Column.EXPIRY, "expiry", "exp", "expiry date", "expiration", "expires", "الصلاحية", "تاريخ الانتهاء", "الانتهاء", "النفاذ", "تاريخ النفاذ")
        names(Column.PRODUCED, "produced", "production", "production date", "mfg", "manufactured", "manufacturing date", "issued", "تاريخ الانتاج", "الانتاج", "تاريخ الاصدار", "الاصدار", "تاريخ الصنع")
        names(Column.BATCH, "batch", "lot", "batch number", "الوجبة", "رقم الوجبة", "التشغيلة", "رقم التشغيلة")
        names(Column.STRIPS, "strips", "strips per pack", "الاشرطة", "عدد الاشرطة", "اشرطة")
        names(Column.STRIP_PRICE, "strip price", "price per strip", "سعر الشريط")
        names(Column.RECEIVED, "received", "status", "الاستلام", "مستلم", "الحالة")
        names(Column.NOTE, "note", "notes", "ملاحظات", "ملاحظة")
        names(Column.DESCRIPTION, "description", "details", "الوصف")
        names(Column.CATEGORY, "category", "الفئة", "التصنيف")
        names(Column.SUBCATEGORY, "subcategory", "التصنيف الفرعي")
        names(Column.CODES, "barcode", "code", "codes", "الباركود")
        names(Column.INDEX, "#", "no", "no.", "row", "ت", "التسلسل", "رقم")
    }
    private val headerNames: Map<String, String> = buildMap {
        fun names(field: String, vararg titles: String) = titles.forEach { put(key(it), field) }
        names("name", "name", "list", "title", "اسم القائمة", "القائمة", "الاسم")
        names("supplier", "supplier", "vendor", "warehouse", "from", "المورد", "المذخر", "المجهز")
        names("number", "number", "invoice", "invoice number", "invoice no", "رقم الفاتورة", "الرقم", "رقم القائمة")
        names("date", "date", "invoice date", "التاريخ", "تاريخ القائمة", "تاريخ الفاتورة")
        names("currency", "currency", "العملة")
        names("total", "total", "grand total", "invoice total", "المجموع", "الاجمالي", "الصافي")
        names("units", "units", "total units", "total quantity", "مجموع الكمية")
        names("photos", "photos", "photo", "images", "pages", "الصور")
        names("note", "note", "notes", "ملاحظات", "الملاحظات")
    }

    private fun key(title: String) = normalizeSearch(title).replace(Regex("[*_`]"), "").replace(Regex("\\s+"), " ").trim()

    private class Block(var kind: Kind?) {
        val fields = linkedMapOf<String, String>()
        var titles: List<String> = emptyList()
        var columns: List<Column?> = emptyList()
        val rows = mutableListOf<List<String>>()
        var delimiter = '|'
        /** Titles with a leading bar: every row has one too. Without it, a leading bar means the first cell is empty. */
        var edged = false
        val empty get() = fields.isEmpty() && rows.isEmpty()
    }

    private val marker = Regex("^[#>*\\s]*pocket[\\s:_-]+(purchases?|medicines?|list)\\b.*$", RegexOption.IGNORE_CASE)
    private val fieldLine = Regex("^[\\s>*#-]*([^:：|\\t]{2,30}?)[*\\s]*[:：][*\\s]*(.*)$")

    /** True when text on the clipboard is worth offering to import. */
    fun looksLikeTable(raw: String): Boolean = raw.length <= maxCharacters && (raw.lineSequence().any { marker.matches(clean(it)) } ||
        raw.lineSequence().map(::clean).any { line -> delimiterOf(line)?.let { header(split(line, it)) != null } == true })

    private fun clean(line: String) = line.replace(Regex("[\\u200b-\\u200f\\u202a-\\u202e\\u2066-\\u2069\\ufeff]"), "").trimEnd('\r', ' ').trimStart(' ')

    private fun delimiterOf(line: String): Char? = listOf('|', '\t', ';', ',').firstOrNull { it in line }

    private fun split(line: String, delimiter: Char): List<String> {
        if (delimiter == '|') return line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim().removeSurrounding("**").trim() }
        val cells = mutableListOf<String>(); val cell = StringBuilder(); var quoted = false; var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                quoted && char == '"' && line.getOrNull(index + 1) == '"' -> { cell.append('"'); index++ }
                char == '"' && (quoted || cell.isBlank()) -> quoted = !quoted
                char == delimiter && !quoted -> { cells += cell.toString().trim(); cell.clear() }
                else -> cell.append(char)
            }
            index++
        }
        return cells + cell.toString().trim()
    }

    private fun header(cells: List<String>): List<Column?>? {
        val columns = cells.map { columnNames[key(it)] }
        return columns.takeIf { cells.size >= 2 && Column.NAME in it && it.filterNotNull().distinct().size >= 2 }
    }

    fun parse(raw: String, today: LocalDate = LocalDate.now()): PocketDocument {
        require(raw.isNotBlank()) { "There is no text to read." }
        require(raw.length <= maxCharacters) { "This text is too long." }
        val blocks = mutableListOf(Block(null))
        val skipped = mutableListOf<String>()
        raw.lineSequence().forEachIndexed { index, original ->
            val line = clean(original)
            var block = blocks.last()
            fun next(kind: Kind?) { if (block.empty) blocks.removeAt(blocks.lastIndex); block = Block(kind); blocks += block }
            if (line.isBlank() || line.startsWith("```")) return@forEachIndexed
            marker.matchEntire(line)?.let { match ->
                next(if (match.groupValues[1].startsWith("purchase", true)) Kind.PURCHASE else Kind.MEDICINES)
                return@forEachIndexed
            }
            if (Regex("^[|\\s:=-]+$").matches(line)) return@forEachIndexed // Markdown rules and table separators.
            val delimiter = if (block.columns.isNotEmpty() && block.delimiter in line) block.delimiter else delimiterOf(line)
            val cells = delimiter?.let {
                val whole = split(line, it)
                if (it == '|' && line.startsWith("|") && !block.edged && whole.size < block.columns.size) listOf("") + whole else whole
            }.orEmpty()
            header(cells)?.let { columns ->
                // The same titles again are the next page of the same list.
                if (block.rows.isNotEmpty() && columns != block.columns) next(block.kind)
                block.columns = columns; block.titles = cells; block.delimiter = requireNotNull(delimiter); block.edged = line.startsWith("|")
                return@forEachIndexed
            }
            if ('|' !in line && '\t' !in line) fieldLine.matchEntire(line)?.let { match ->
                val field = headerNames[key(match.groupValues[1])]
                if (field != null) {
                    if (block.rows.isNotEmpty() && field in listOf("name", "supplier", "number", "date")) next(block.kind)
                    block.fields[field] = match.groupValues[2].trim().trim('*').trim()
                    return@forEachIndexed
                }
            }
            if (block.columns.isNotEmpty() && delimiter == block.delimiter && cells.size >= 2) {
                require(blocks.sumOf { it.rows.size } < maxRows) { "This text has more than $maxRows rows." }
                // An empty tail may be dropped; a longer row means a delimiter slipped into a cell.
                if (cells.size > block.columns.size && cells.drop(block.columns.size).any { it.isNotBlank() }) skipped += "Line ${index + 1}: ${cells.size} cells under ${block.columns.size} titles"
                else if (cells.getOrNull(block.columns.indexOf(Column.NAME)).isNullOrBlank()) { if (cells.any { it.isNotBlank() }) skipped += "Line ${index + 1}: no item name" }
                else block.rows += cells
            }
        }
        val used = blocks.filter { it.rows.isNotEmpty() }
        require(used.isNotEmpty()) {
            if (blocks.any { it.columns.isNotEmpty() }) "The table has titles but no rows."
            else "No table found. The first row needs titles such as item | qty | price."
        }
        val purchases = mutableListOf<PurchaseDraft>(); val medicines = mutableListOf<MedicineTable>()
        used.forEach { block ->
            val purchase = when (block.kind) {
                Kind.PURCHASE -> true
                Kind.MEDICINES -> false
                null -> Column.TOTAL in block.columns || Column.BONUS in block.columns || "supplier" in block.fields || "date" in block.fields ||
                    Column.QUANTITY in block.columns && Column.SELLING !in block.columns && Column.COST !in block.columns
            }
            if (purchase) purchases += purchase(block, today, skipped) else medicines += medicines(block, skipped)
        }
        return PocketDocument(purchases, medicines, skipped)
    }

    private fun Block.cell(row: List<String>, column: Column): String =
        columns.indexOf(column).takeIf { it >= 0 }?.let { row.getOrNull(it) }?.trim()?.takeUnless { it == "-" || it == "—" || it == "–" }.orEmpty()

    private fun Block.extras(row: List<String>): List<Pair<String, String>> = columns.indices.filter { columns[it] == null && titles[it].isNotBlank() }
        .mapNotNull { index -> row.getOrNull(index)?.trim()?.takeIf { it.isNotEmpty() && it != "-" }?.let { titles[index].take(80) to it.take(500) } }.take(20)

    private fun amount(value: String, what: String, name: String, skipped: MutableList<String>): BigDecimal? = try {
        looseAmount(value)?.also { require(it.signum() >= 0) { "“$value” is negative" } }
    } catch (error: IllegalArgumentException) { skipped += "${name.take(60)}: $what ${error.message}"; null }

    private fun whole(value: String, what: String, name: String, skipped: MutableList<String>): Long? {
        val number = amount(value, what, name, skipped) ?: return null
        return runCatching { number.longValueExact() }.getOrElse { skipped += "${name.take(60)}: $what “$value” is not a whole number"; null }
            ?.takeIf { it <= 9_007_199_254_740_991L }
    }

    private fun purchase(block: Block, today: LocalDate, skipped: MutableList<String>): PurchaseDraft {
        val lines = mutableListOf<PurchaseLine>()
        block.rows.forEach { row ->
            fun text(column: Column) = block.cell(row, column)
            val name = text(Column.NAME).take(300)
            // "10+2" is how a bonus is written by hand.
            val counted = Regex("^\\s*([\\d٠-٩]+)\\s*\\+\\s*([\\d٠-٩]+)\\s*$").matchEntire(text(Column.QUANTITY))
            val quantity = whole(counted?.groupValues?.get(1) ?: text(Column.QUANTITY), "quantity", name, skipped)
            val bonus = whole(counted?.groupValues?.get(2) ?: text(Column.BONUS), "bonus", name, skipped)?.takeIf { it > 0 }
            val price = amount(text(Column.PRICE).ifBlank { text(Column.COST) }, "price", name, skipped)
            val total = amount(text(Column.TOTAL), "total", name, skipped)
            val received = key(text(Column.RECEIVED)).let { it.isEmpty() || it !in setOf("no", "n", "false", "0", "x", "✗", "missing", "returned", "not received", "crossed out", "لا", "كلا", "غير مستلم", "مشطوب", "راجع") }
            val previous = lines.lastOrNull()
            // Suppliers print the free units as the same row again with an empty total.
            if (Column.TOTAL in block.columns && total == null && received && quantity != null && price != null && previous != null &&
                previous.received && previous.total != null && normalizeSearch(previous.name) == normalizeSearch(name) && previous.price?.compareTo(price) == 0) {
                lines[lines.lastIndex] = previous.copy(bonus = (previous.bonus ?: 0) + quantity)
                return@forEach
            }
            lines += PurchaseLine(name = name, company = text(Column.COMPANY).take(300), quantity = quantity, bonus = bonus, price = price, total = total,
                sellingPrice = whole(text(Column.SELLING), "selling price", name, skipped),
                expiry = text(Column.EXPIRY).let { raw -> looseMonth(raw)?.toString() ?: raw.take(40) },
                produced = text(Column.PRODUCED).let { raw -> looseMonth(raw)?.toString() ?: raw.take(40) }, batch = text(Column.BATCH).take(80),
                strips = whole(text(Column.STRIPS), "strips", name, skipped)?.toInt()?.takeIf { it in 1..1000 } ?: stripsFromName(name),
                note = listOf(text(Column.NOTE), text(Column.DESCRIPTION)).filter { it.isNotBlank() }.joinToString("\n").take(1000), received = received,
                extras = block.extras(row))
        }
        val supplier = block.fields["supplier"].orEmpty().take(200)
        val number = block.fields["number"].orEmpty().take(80)
        val date = block.fields["date"]?.let(::looseDay) ?: today
        val name = block.fields["name"]?.takeIf { it.isNotBlank() } ?: listOf(supplier, number).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Purchase ${formatDay(date)}" }
        return PurchaseDraft(PurchaseList(name = name.take(100), supplier = supplier, number = number, date = date,
            currency = block.fields["currency"]?.trim()?.takeIf { it.isNotEmpty() }?.take(24) ?: "IQD",
            printedTotal = amount(block.fields["total"].orEmpty(), "total", name, skipped), printedUnits = whole(block.fields["units"].orEmpty(), "units", name, skipped),
            note = block.fields["note"].orEmpty().take(2000), lines = lines),
            Regex("\\d+").findAll(block.fields["photos"].orEmpty()).map { it.value.toIntOrNull() ?: 0 }.filter { it in 1..200 }.distinct().toList())
    }

    private fun medicines(block: Block, skipped: MutableList<String>): MedicineTable {
        val seenCodes = mutableSetOf<String>()
        val rows = block.rows.map { row ->
            fun text(column: Column) = block.cell(row, column)
            fun optional(column: Column) = if (column in block.columns) text(column) else null
            val name = text(Column.NAME).take(300)
            val facts = buildMap {
                fun fact(field: ImportField, column: Column, convert: (String) -> String? = { it }) { if (column in block.columns) convert(text(column))?.let { put(field, it) } }
                fact(ImportField.WHOLESALE_PRICE, Column.COST) { amount(it, "purchase price", name, skipped)?.let(::plainAmount).orEmpty() }
                fact(ImportField.QUANTITY, Column.QUANTITY) { whole(it, "quantity", name, skipped)?.toString().orEmpty() }
                fact(ImportField.STRIPS, Column.STRIPS) { whole(it, "strips", name, skipped)?.toString().orEmpty() }
                fact(ImportField.STRIP_PRICE, Column.STRIP_PRICE) { whole(it, "strip price", name, skipped)?.toString().orEmpty() }
                fact(ImportField.MANUFACTURER, Column.COMPANY); fact(ImportField.BATCH, Column.BATCH)
                fact(ImportField.EXPIRY, Column.EXPIRY) { looseMonth(it)?.toString() ?: it }
                fact(ImportField.PRODUCED, Column.PRODUCED) { looseMonth(it)?.toString() ?: it }
            }
            val codes = text(Column.CODES).split(Regex("[,;\\s]+")).filter { it.isNotBlank() && it.length <= 200 && seenCodes.add(it) }.take(20)
                .map { MedicineCode(CodeKind.BARCODE, it) }
            MedicineTableRow(name, whole(text(Column.SELLING).ifBlank { text(Column.PRICE) }, "price", name, skipped), whole(text(Column.ASKED), "asked price", name, skipped),
                optional(Column.CATEGORY)?.takeIf { it.isNotBlank() }, optional(Column.SUBCATEGORY)?.takeIf { it.isNotBlank() },
                optional(Column.NOTE), optional(Column.DESCRIPTION), facts, codes, block.extras(row))
        }
        return MedicineTable((block.fields["name"]?.takeIf { it.isNotBlank() } ?: "Shared list").take(100), block.fields["currency"]?.trim()?.takeIf { it.isNotEmpty() }?.take(24), rows)
    }

    private fun cell(value: String) = value.replace('|', '/').replace(Regex("\\s+"), " ").trim()

    /** Columns that hold nothing are left out, so a short list stays short. */
    private fun table(titles: List<String>, rows: List<List<String>>): String {
        val kept = titles.indices.filter { index -> index == 0 || rows.any { it[index].isNotBlank() } }
        return (listOf(titles) + rows).joinToString("\n") { row -> kept.joinToString(" | ") { cell(row[it]) } }
    }

    fun encode(list: PurchaseList): String = buildString {
        appendLine("#pocket purchase")
        fun field(title: String, value: String) { if (value.isNotBlank()) appendLine("$title: ${value.replace(Regex("\\s+"), " ").trim()}") }
        field("name", list.name); field("supplier", list.supplier); field("number", list.number); field("date", list.date.toString()); field("currency", list.currency)
        field("total", list.printedTotal?.let(::plainAmount).orEmpty()); field("units", list.printedUnits?.toString().orEmpty()); field("note", list.note)
        val extras = list.lines.flatMap { line -> line.extras.map { it.first } }.distinct()
        append(table(listOf("item", "company", "qty", "bonus", "price", "total", "sell", "expiry", "produced", "batch", "strips", "received", "note") + extras, list.lines.map { line ->
            listOf(line.name, line.company, line.quantity?.toString().orEmpty(), line.bonus?.toString().orEmpty(), line.price?.let(::plainAmount).orEmpty(),
                line.total?.let(::plainAmount).orEmpty(), line.sellingPrice?.toString().orEmpty(), line.expiry, line.produced, line.batch, line.strips?.toString().orEmpty(),
                if (line.received) "" else "no", line.note) + extras.map { title -> line.extras.firstOrNull { it.first == title }?.second.orEmpty() }
        }))
    }

    fun encode(name: String, currency: String, items: List<Medicine>, categories: List<Category>): String = buildString {
        appendLine("#pocket medicines"); appendLine("name: ${cell(name)}"); appendLine("currency: ${cell(currency)}")
        val extras = items.flatMap { item -> item.importedFields.filter { it.field !in factFields && it.field != ImportField.PHARMACY_PRICE && it.field.categoryLevel == 0 && it.value.isNotBlank() }.map { it.label } }
            .distinct().filter { columnNames[key(it)] == null }.take(12)
        append(table(listOf("item", "price", "asked", "cost", "qty", "strips", "strip price", "company", "expiry", "produced", "batch", "category", "subcategory", "barcode", "note", "description") + extras, items.map { item ->
            listOf(item.name, item.official?.toString().orEmpty(), item.discounted?.toString()?.takeUnless { item.imported }.orEmpty(), item.purchasePrice?.let(::plainAmount).orEmpty(),
                item.fact(ImportField.QUANTITY), item.fact(ImportField.STRIPS), item.ownStripPrice?.toString().orEmpty(), item.fact(ImportField.MANUFACTURER), item.fact(ImportField.EXPIRY), item.fact(ImportField.PRODUCED), item.fact(ImportField.BATCH),
                categoryById(item.category, categories).takeIf { it.id == item.category }?.label ?: item.category, item.subcategory.takeUnless { it == PharmacyDefaults.generalSubcategory }.orEmpty(),
                item.codes.filter { it.value.none { char -> char.isWhitespace() || char == ',' || char == ';' } }.joinToString(" ") { it.value }, item.note, item.description) +
                extras.map { title -> item.importedFields.firstOrNull { it.label == title }?.value.orEmpty() }
        }))
    }

    /** For a spreadsheet: every value quoted, with the mark Excel needs to read Arabic. */
    fun csv(list: PurchaseList): String {
        fun quote(value: String): String {
            // A leading = + - @ would run as a formula in a spreadsheet.
            val safe = if (value.firstOrNull()?.let { it in "=+-@" } == true) "'$value" else value
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
        val rows = listOf(listOf("Item", "Company", "Quantity", "Bonus", "Price", "Total", "Expiry date", "Production date", "Batch number", "Strips per pack", "Received", "Note")) + list.lines.map { line ->
            listOf(line.name, line.company, line.quantity?.toString().orEmpty(), line.bonus?.toString().orEmpty(), line.price?.let(::plainAmount).orEmpty(), line.amount?.let(::plainAmount).orEmpty(),
                line.expiry, line.produced, line.batch, line.strips?.toString().orEmpty(), if (line.received) "yes" else "no", line.note)
        }
        return "\uFEFF" + rows.joinToString("\r\n") { row -> row.joinToString(",", transform = ::quote) }
    }

    /** What an agent needs to turn photos into text this app reads. In English: agents follow it best. */
    val agentPrompt: String = """
Read the attached photos of pharmacy purchase invoices and write them out for my Pharmacy Pocket app.
Reply with ONE code block and nothing else, in exactly this form:

#pocket purchase
name: Supplier name 12345
supplier: Supplier name as printed
number: 12345
date: 2026-12-29
currency: IQD
total: 154670.5
units: 41
photos: 1, 3
item | company | qty | bonus | price | total | expiry | produced | batch | strips | received | note
Examplol 500 mg tab 2*10 | Example Pharma | 10 | 1 | 2365 | 23650 | 2028-05 | | | 2 | |

Rules
- One "#pocket purchase" block per invoice. Pages with the same invoice number are one block, rows in printed order. Photos may be sideways or out of order.
- photos: the attached photos that show this invoice, numbered in the order I attached them.
- total and units: the printed grand total and total quantity, before older debts. Leave out what isn't printed.
- Copy every item name as printed, with strength, form and pack size, in its own language. Never translate, shorten, correct or guess. Write [unreadable] for what you can't read.
- Plain numbers with a dot for decimals: 2'365 becomes 2365, 1'483.375 becomes 1483.375. price is for one unit.
- A row repeated with an empty total is free goods: put its quantity in the bonus cell of the first row and drop the repeat.
- strips: strips in one pack when the name shows it (2*10 tablets means 2). Otherwise leave it empty.
- expiry and produced: YYYY-MM.
- A row crossed out by hand stays in the table with received: no. Every other row leaves received empty.
- Leave a cell empty when it isn't printed. Never put | inside a cell. If the invoice prints other useful columns, add them at the end with their printed title.
- Before you answer, check that qty × price equals total on every row, that all totals add up to the grand total, and that no row number is missing. Read again what doesn't match; if it still doesn't, say so in that row's note.
""".trim()

    val medicinesPrompt: String = """
Write this medicine list out for my Pharmacy Pocket app. Reply with ONE code block and nothing else, in exactly this form:

#pocket medicines
name: List name
currency: IQD
item | price | cost | qty | strips | strip price | company | expiry | produced | batch | category | note
Examplol 500 mg tab 2*10 | 1500 | 980.5 | 12 | 2 | 750 | Example Pharma | 2028-05 | | | Tablets |

Rules
- price is the selling price of a whole pack, strip price that of one strip, cost the purchase price of a pack. Plain numbers, no thousands separators.
- Copy names as printed. Never translate or guess. Leave a cell empty when you don't know it. Never put | inside a cell.
- expiry and produced: YYYY-MM. Other columns can be added at the end with their own title.
""".trim()
}
