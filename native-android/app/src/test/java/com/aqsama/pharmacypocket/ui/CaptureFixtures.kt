package com.aqsama.pharmacypocket.ui

import android.graphics.*
import com.aqsama.pharmacypocket.data.*
import androidx.compose.ui.text.TextLayoutResult
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.junit4.ComposeTestRule
import java.io.File
import java.time.YearMonth

/** Invented products at the volume of a real shelf. Never real pharmacy data: this repository is public. */
internal object CaptureFixtures {
    private data class Row(val name: String, val category: String, val price: Long?, val asked: Long? = null, val note: String = "",
        val cost: String? = null, val company: String = "")

    private val rows = listOf(
        Row("Calmodine 500 mg tab 2*10", "tablets", 1500, 1250, "مسكن وخافض حرارة", "980", "Norvale"),
        Row("Calmodine extra tab *20", "tablets", 2000, null, "", "1310.5", "Norvale"),
        Row("أموكسيلا 500 ملغم كبسول", "tablets", 3500, 3000, "مضاد حيوي واسع الطيف", "2389.25", "Aurelio"),
        Row("Zentrapril HCT 160/12.5 mg film-coated tablets 3*10", "tablets", 14500, null, "", "10472.35", "Joss Medical"),
        Row("Gastrovex 40 mg cap 2*7", "tablets", 2500, 2250, "قبل الأكل", "1585", "Ajax Labs"),
        Row("Loratin 10 mg tab *30", "tablets", null, null, "", "1620", "Pionex"),
        Row("Ferrovit B12 cap *30", "tablets", 13500, 13000, "", "10640", "Vitara"),
        Row("Thyronorm 100 mcg tab *100", "tablets", 12500, null, "حفظ بعيداً عن الضوء", "9850", "Merida"),
        Row("Metforal 850 mg tab 10*10", "tablets", null, null, "", "13120", "Merida"),
        Row("شراب السعال للأطفال 100 مل", "syrups", 2250, 2000, "", "1130", "Pionex"),
        Row("Calmodine 125 mg/5 ml syr", "syrups", 1750, null, "", "1240", "Norvale"),
        Row("Hedera cough syr 100 ml", "syrups", 7500, 7000, "ورق اللبلاب", "6280", "Helios"),
        Row("Cefadril 250 mg/5 ml susp", "syrups", 4000, null, "", "2790", "Sorella"),
        Row("Vita D3 300 000 IU amp *1", "ampoules", 3500, 3250, "", "2710", "Lumera"),
        Row("Neurobine plus IM amp *6", "ampoules", 6000, null, "براد", "4460", "Nordic Bay"),
        Row("Ceftrian 1 g IV vial", "vials", 5000, null, "", "3920", "Kelvia"),
        Row("Omezol 40 mg inj vial *10", "vials", null, null, "", "41500", "Belvar"),
        Row("Nasoclear 0.05% child drop 15 ml", "drops", 2000, null, "", "1480", "Corvia"),
        Row("Urical eff 1*6", "effervescent", 2500, null, "فوار", "1795", "Altenia"),
        Row("Dermovate cream 0.1% 30 g", "topicals", 6000, 5500, "", "4910", "Tamrin"),
        Row("Panthenol cream 50 mg/g 30 g", "topicals", 2500, null, "", "1690", "Wadi"),
        Row("لصقة جروح 1*30", "supplies", 5000, null, "", "4270", "Ostrava Care"),
        Row("شريط فحص السكر 50", "supplies", 8000, 7500, "", "6130", "Strivo"),
    )

    private const val day = 86_400_000L
    val today = 1_798_588_800_000L // 29 December 2026

    val medicines: List<Medicine> = rows.mapIndexed { index, row ->
        Medicine("fx-$index", row.category, "General", row.name, row.note, official = row.price, discounted = row.asked,
            favorite = index % 6 == 0, createdAt = today - index * day).withFact(ImportField.WHOLESALE_PRICE, row.cost.orEmpty()).withFact(ImportField.MANUFACTURER, row.company).let { item ->
            if (index % 4 == 3) item
            else item.withFact(ImportField.QUANTITY, "${(index * 7) % 34}").withFact(ImportField.EXPIRY, YearMonth.of(2027, 1).plusMonths((index * 5L) % 31 - 1).toString())
                .withFact(ImportField.STRIPS, stripsFromName(row.name)?.toString().orEmpty())
        }
    }

    /** An invoice as an agent would return it: one row disagrees with its total and one name is close to a medicine on the shelf. */
    val invoice = """
        Here is the list:
        ```
        #pocket purchase
        name: Rafid Pharma 70412
        supplier: Rafid Pharma
        number: 70412
        date: 2026-12-27
        currency: IQD
        total: 187875
        | item | company | qty | bonus | price | total | expiry | strips |
        |---|---|---|---|---|---|---|---|
        | Calmodine 500 mg tab 2*10 | Norvale | 20 | 2 | 1,050 | 21,000 | 2028-05 | 2 |
        | Gastrovex 40 mg cap 2*7 | Ajax Labs | 10 | | 1,585 | 15,850 | 2028-01 | 2 |
        | Ferovit B12 cap *30 | Vitara | 5 | | 10,640 | 53,200 | 2027-02 | |
        | Pulmoxen 200 mg inhaler | Helios | 4 | | 12,500 | 50,000 | 2028-09 | |
        | شراب زنك للأطفال 120 مل | Pionex | 15 | 1 | 1,855 | 27,825 | 2027-11 | |
        | Sorbamint loz *24 | Wadi | 8 | | 2,500 | 21,000 | 2028-03 | 2 |
        ```
    """.trimIndent()

    /** A drawn page that only looks like an invoice. */
    fun page(file: File, rows: Int) {
        val bitmap = Bitmap.createBitmap(900, 1270, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.rgb(238, 235, 226)); rotate(-1.2f)
            val ink = Paint().apply { color = Color.rgb(52, 58, 70); textSize = 26f; isAntiAlias = true }
            drawText("RAFID PHARMA", 60f, 90f, Paint(ink).apply { textSize = 44f; isFakeBoldText = true }); drawText("Invoice 70412    27/12/2026", 60f, 140f, ink)
            repeat(rows) { row -> val y = 210f + row * 46
                drawLine(50f, y + 14, 850f, y + 14, Paint().apply { color = Color.rgb(170, 170, 170); strokeWidth = 2f })
                drawText("${row + 1}", 60f, y, ink); drawText("Product line ${row + 1}", 120f, y, ink); drawText("${row * 3 + 4}", 560f, y, ink); drawText("${row * 1250 + 900}", 690f, y, ink) }
        }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }
}

/** Whether any glyph falls outside the text's own box. The framework's flag compares with the space it was offered instead. */
internal fun cutsText(layout: TextLayoutResult): Boolean = (0 until layout.lineCount).any { layout.getLineRight(it) - layout.getLineLeft(it) > layout.size.width + 1f || layout.isLineEllipsized(it) } ||
    layout.multiParagraph.height > layout.size.height + 1f

/** Draws the window in front, a sheet or dialog included; captureToImage always copies the activity's own window. */
internal fun ComposeTestRule.saveTopWindow(name: String) {
    val folder = System.getenv("PHARMACY_SCREENSHOTS_DIR") ?: return
    val view = (onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    File(folder, "$name.png").also { it.parentFile?.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
