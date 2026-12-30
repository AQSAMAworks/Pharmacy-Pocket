package com.aqsama.pharmacypocket.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.aqsama.pharmacypocket.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.*
import org.junit.Assert.*
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import java.io.File
import java.time.LocalDate
import org.robolectric.shadows.ShadowLooper
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

/** Walks the whole app on a realistic shelf. Writes captures when PHARMACY_SCREENSHOTS_DIR is set. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class AppScreensCaptureTest {
    @get:Rule val compose = createComposeRule()
    @Before fun bindMain() { Dispatchers.setMain(Handler(Looper.getMainLooper()).asCoroutineDispatcher()) }
    @After fun resetMain() { Dispatchers.resetMain() }

    private lateinit var backs: androidx.activity.OnBackPressedDispatcher
    private fun capture(name: String) { compose.waitForIdle(); compose.saveTopWindow("app-$name") }

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun shown(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); shown(text) }
    private fun tap(text: String) = compose.onNodeWithText(text).performClick()
    private fun back() { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }

    private fun app(theme: ThemePreference = ThemePreference.LIGHT, width: Int = 0, scale: Float = 1f, rtl: Boolean = false, work: (PharmacyRepository) -> Unit) {
        val base = PharmacyRepository(context)
        try {
            runBlocking {
                base.seedImportedList(CaptureFixtures.medicines)
                base.saveMedicine(CaptureFixtures.medicines[0].copy(official = 1250)); base.saveMedicine(CaptureFixtures.medicines[0])
                base.setThemePreference(theme)
            }
            compose.setContent {
                val density = LocalDensity.current
                backs = requireNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                CompositionLocalProvider(LocalDensity provides Density(density.density, scale), LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Box(if (width > 0) Modifier.width(width.dp) else Modifier) { PharmacyApp(base) }
                }
            }
            waitFor("Calmodine 500 mg tab 2*10")
            work(base)
        } finally { base.close() }
    }

    private fun seedPurchases() = runBlocking {
        val store = PurchaseStore(context)
        val draft = PocketText.parse(CaptureFixtures.invoice).purchases.single().list
        store.save(draft)
        store.save(PurchaseList(name = "Purchase 28 Dec 2026", date = LocalDate.of(2026, 12, 28)))
        store.save(PurchaseList(name = "Dijla Stores 3318", supplier = "Dijla Stores", number = "3318", date = LocalDate.of(2026, 11, 14), printedTotal = "412500".toBigDecimal(),
            lines = List(9) { PurchaseLine(name = "Shelf item ${it + 1}", quantity = 5, price = "9166.5".toBigDecimal(), appliedAt = 1) }))
        val page = File(context.cacheDir, "page.jpg").also { CaptureFixtures.page(it, 20) }
        store.lists().filter { it.lines.size != 9 }.forEach { store.addPhotos(it.id, List(if (it.lines.isEmpty()) 1 else 2) { Uri.fromFile(page) }) }
    }

    @Test fun mainScreensOnARealisticShelf() {
        seedPurchases()
        app {
            capture("home")
            tap("Calmodine 500 mg tab 2*10"); compose.waitForIdle(); capture("detail")
            compose.onAllNodes(hasScrollToIndexAction()).onFirst().performTouchInput { swipeUp() }; compose.waitForIdle(); capture("detail-end")
            tap("Edit medicine"); compose.waitForIdle(); capture("editor")
            back(); back()
            compose.onNodeWithContentDescription("Actions for Calmodine 500 mg tab 2*10").performClick(); compose.waitForIdle(); capture("actions")
        }
    }

    @Test fun drawerAndSettings() {
        seedPurchases()
        app {
            compose.onNodeWithContentDescription("Lists and settings").performClick()
            waitFor("to finish"); capture("drawer")
            compose.runOnUiThread { backs.onBackPressed() }; compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); compose.onAllNodesWithText("Backup & restore").fetchSemanticsNodes().none { it.boundsInRoot.width > 0 && it.boundsInRoot.left >= 0 } }
            compose.onNodeWithContentDescription("Lists and settings").performClick(); waitFor("to finish"); compose.waitForIdle()
            tap("Settings"); compose.waitForIdle(); capture("settings")
            tap("Purple"); compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); it.appearance().color == ColorTheme.PURPLE }
            capture("settings-purple"); back(); compose.waitForIdle(); capture("home-purple")
        }
    }

    @Test fun darkPurchases() {
        seedPurchases()
        app(ThemePreference.DARK) {
            capture("home-dark")
            compose.onNodeWithContentDescription("Purchases").performClick(); waitFor("Rafid Pharma"); capture("purchases-dark")
            tap("Rafid Pharma 70412"); waitFor("Items"); capture("purchase-dark")
            compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(hasText("Sorbamint loz *24"))
            compose.onNodeWithText("Sorbamint loz *24").performClick(); waitFor("Item name"); capture("purchase-line-dark")
        }
    }

    @Test fun themesInTheDark() {
        seedPurchases()
        PharmacyRepository(context).let { base -> runBlocking { base.setColorTheme(ColorTheme.BLUE); base.setPureBlack(true) }; base.close() }
        app(ThemePreference.DARK) { base ->
            assertEquals(Appearance(ThemePreference.DARK, ColorTheme.BLUE, true), base.appearance()); capture("home-blue-black")
            tap("Calmodine 500 mg tab 2*10"); compose.waitForIdle(); capture("detail-blue-black")
        }
    }

    /** What the search doesn't find here may be in another list. */
    @Test fun searchFindsOtherListsAndOpensTheMedicineThere() {
        val lists = ImportedListStore(context)
        val made = runBlocking { lists.createManual("Second shelf") }
        PharmacyRepository(context, made.id, false).let { other -> runBlocking { other.seedImportedList(listOf(CaptureFixtures.medicines[0].copy(id = "far-1", name = "Farolax 10 mg tab"))) }; other.close() }
        app {
            compose.onNodeWithContentDescription("Search medicines").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("farolax")
            waitFor("In other lists"); capture("search-elsewhere")
            tap("Farolax 10 mg tab"); waitFor("Stock and cost")
            back(); waitFor("Second shelf")
        }
    }

    /** Every price of an invoice typed one after another, then the whole list moved without choosing anything. */
    @Test fun pricesOneAfterAnotherThenEverythingMoves() = app { base ->
        PocketShare.copy(context, "reply", CaptureFixtures.invoice)
        compose.onNodeWithContentDescription("Purchases").performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Add purchase").performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Paste a list").onLast().performClick()
        waitFor("Save 6 items"); tap("Save 6 items"); waitFor("Add 6 items to a list"); tap("Add 6 items to a list")
        waitFor("Make a list of 6 items"); tap("Make a list of 6 items"); waitFor("Set prices · 6 left"); tap("Set prices · 6 left")
        waitFor("1 of 6"); waitFor("same price"); capture("prices")
        tap("1,500 · same price"); capture("prices-typed")
        compose.onNodeWithTag("price-next").performClick(); waitFor("2 of 6")
        compose.onNodeWithText("Skip for now").performClick(); waitFor("3 of 6")
        repeat(4) { compose.onNodeWithTag("price-input").performTextInput("20000"); compose.onNodeWithTag("price-next").performClick(); waitFor(if (it == 3) "5 priced, 1 left" else "${it + 4} of 6") }
        capture("prices-done")
        tap("Move all to another list"); waitFor("Move 6 medicines")
        // The phone's own Back, not the arrow.
        compose.runOnUiThread { backs.onBackPressed() }; waitFor("The invoice of this list")
        assertFalse("Turning back leaves nothing selected", shown("6 selected"))
        compose.onAllNodesWithContentDescription("Add ${CaptureFixtures.medicines[0].name} to favorites").onFirst().performClick(); compose.waitForIdle()
        compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); compose.onAllNodesWithContentDescription("Remove ${CaptureFixtures.medicines[0].name} from favorites").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("The next change must not open the move screen again", shown("The invoice of this list"))
        tap("Move all"); waitFor("Move 5 to My medications"); tap("Move 5 to My medications"); waitFor("5 moved to My medications")
        assertEquals(20_000L, runBlocking { base.loadSnapshot().items.single { it.name == "Sorbamint loz *24" }.official })
    }

    @Test fun narrowRightToLeftWithLargeText() {
        seedPurchases()
        app(width = 320, scale = 1.5f, rtl = true) {
            capture("home-narrow")
            compose.onNodeWithContentDescription("Purchases").performClick(); waitFor("Rafid Pharma"); capture("purchases-narrow")
        }
    }

    /** The whole trip an invoice makes: an agent's reply, a purchase list, the shelf, and back again. */
    @Test fun pastedInvoiceBecomesStockAndCanBeUndone() = app { base ->
        val before = runBlocking { base.loadSnapshot().items.associateBy { it.id } }
        compose.onNodeWithContentDescription("Purchases").performClick(); compose.waitForIdle(); capture("purchases-empty")
        PocketShare.copy(context, "reply", CaptureFixtures.invoice)
        compose.onNodeWithContentDescription("Add purchase").performClick(); compose.waitForIdle(); capture("add-purchase")
        compose.onAllNodesWithText("Paste a list").onLast().performClick()
        waitFor("Save 6 items"); capture("paste")
        tap("Save 6 items")
        waitFor("Add 6 items to a list"); capture("purchase")
        tap("Add 6 items to a list"); waitFor("Make a list of 6 items"); capture("apply-new-list")
        compose.onAllNodesWithText("My medications").onFirst().performClick()
        waitFor("Is it the same medicine?"); capture("apply")
        tap("Add 5 items")
        waitFor("added to My medications"); capture("purchase-added")
        val calmodine = CaptureFixtures.medicines[0]
        val now = runBlocking { base.loadSnapshot().items }
        val changed = now.single { it.id == calmodine.id }
        assertEquals((before.getValue(calmodine.id).quantity ?: 0) + 22, changed.quantity)
        assertEquals("1050".toBigDecimal(), changed.purchasePrice)
        assertEquals("Selling prices are the pharmacist's own", calmodine.official, changed.official)
        assertEquals(before.size + 3, now.size)
        val list = runBlocking { PurchaseStore(context).lists().single() }
        assertEquals("The uncertain row waits for an answer", listOf("Ferovit B12 cap *30"), list.waiting.map { it.name })
        tap("Undo")
        compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); runBlocking { PurchaseStore(context).lists().single().waiting.size == 6 } }
        val after = runBlocking { base.loadSnapshot().items }
        assertEquals(before.keys, after.map { it.id }.toSet())
        assertEquals(before.getValue(calmodine.id).priceLog, after.single { it.id == calmodine.id }.priceLog)
        assertEquals(before.getValue(calmodine.id).importedFields, after.single { it.id == calmodine.id }.importedFields)
    }

    @Test fun backOnTheListClearsTheSearchBeforeLeaving() = app {
        compose.onNodeWithContentDescription("Search medicines").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("tab calmodine")
        waitFor("2 of 23"); capture("search")
        compose.onNodeWithContentDescription("Close search").performClick(); compose.waitForIdle()
        assertTrue(shown("Zentrapril") || shown("23 medicines"))
    }

    @Test fun unsavedEditsAreNotLostSilently() = app { base ->
        tap("Calmodine 500 mg tab 2*10"); tap("Edit medicine")
        compose.onNodeWithText("Pack price").performTextReplacement("١٬٧٥٠")
        back(); compose.onNodeWithText("Leave without saving?").assertIsDisplayed()
        tap("Keep editing"); tap("Save medicine")
        compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); runBlocking { base.loadSnapshot().items.single { it.id == "fx-0" }.official == 1750L } }
    }

    /** The way the owner works: an invoice becomes its own list, gets its prices there, then moves into an older list. */
    @Test fun anInvoiceBecomesAListThatMovesIntoAnOlderOne() = app { base ->
        val before = runBlocking { base.loadSnapshot().items.associateBy { it.id } }
        val calmodine = CaptureFixtures.medicines[0]
        PocketShare.copy(context, "reply", CaptureFixtures.invoice)
        compose.onNodeWithContentDescription("Purchases").performClick(); compose.waitForIdle()
        compose.onNodeWithContentDescription("Add purchase").performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Paste a list").onLast().performClick()
        waitFor("Save 6 items"); tap("Save 6 items")
        waitFor("Add 6 items to a list"); tap("Add 6 items to a list")
        waitFor("Make a list of 6 items"); tap("Make a list of 6 items")
        waitFor("The invoice of this list"); capture("list-from-invoice")
        val made = runBlocking { ImportedListStore(context).lists().single() }
        assertEquals("Rafid Pharma 70412", made.name)
        val shelf = PharmacyRepository(context, made.id, false)
        try {
            val bought = runBlocking { shelf.loadSnapshot().items }
            assertEquals(6, bought.size)
            // The new price is typed on the card, as anywhere else.
            val card = bought.single { it.name == calmodine.name }
            assertEquals("In the order of the paper", calmodine.name, bought.maxBy { it.createdAt ?: 0 }.name)
            compose.onAllNodesWithText("Add price").onFirst().performClick(); compose.waitForIdle()
            compose.onNodeWithTag("selling-price-input").performTextInput("1750"); compose.onNodeWithTag("selling-price-save").performClick()
            compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); runBlocking { shelf.loadSnapshot().items.single { it.id == card.id }.official == 1750L } }

            compose.onNodeWithContentDescription("Actions for ${calmodine.name}").performClick(); compose.waitForIdle()
            tap("Select more"); waitFor("1 selected"); tap("All"); waitFor("6 selected"); capture("selecting")
            tap("Move or copy"); waitFor("Already there, updated"); capture("move")
            assertTrue(shown("1,500 → 1,750")); assertTrue(shown("0 → 22"))
            tap("Move 5 to My medications")
            waitFor("5 moved to My medications"); capture("moved")
            val after = runBlocking { base.loadSnapshot().items }
            val updated = after.single { it.id == calmodine.id }
            assertEquals(1750L, updated.official); assertEquals(22L, updated.quantity); assertEquals("1050".toBigDecimal(), updated.purchasePrice)
            assertEquals("Two were there already", before.size + 3, after.size)
            assertEquals(listOf("Ferovit B12 cap *30"), runBlocking { shelf.loadSnapshot().items.map { it.name } })
            val refs = runBlocking { PurchaseStore(context).lists().single().lines.mapNotNull { it.medicineRef } }
            assertTrue("Its purchases follow it", "main::${calmodine.id}" in refs)
            tap("Undo")
            compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); runBlocking { shelf.loadSnapshot().items.size == 6 } }
            val back = runBlocking { base.loadSnapshot().items }
            assertEquals(before.keys, back.map { it.id }.toSet())
            assertEquals(calmodine.official, back.single { it.id == calmodine.id }.official)
            assertTrue(runBlocking { PurchaseStore(context).lists().single().lines.all { it.medicineRef!!.startsWith("${made.id}::") } })
        } finally { shelf.close() }
    }

    @Test fun severalMedicinesGoToTrashAndComeBack() = app { base ->
        compose.onNodeWithContentDescription("Sort and display").performClick(); compose.waitForIdle()
        compose.onNodeWithText("Select medicines").performScrollTo().performClick(); waitFor("0 selected")
        tap("Calmodine 500 mg tab 2*10"); tap("Calmodine extra tab *20"); waitFor("2 selected")
        compose.onAllNodesWithText("Trash").onFirst().performClick(); waitFor("2 moved to Trash")
        assertEquals(21, runBlocking { base.loadSnapshot().items.size })
        tap("Undo")
        compose.waitUntil(15_000) { ShadowLooper.idleMainLooper(); runBlocking { base.loadSnapshot().items.size == 23 } }
    }
}
