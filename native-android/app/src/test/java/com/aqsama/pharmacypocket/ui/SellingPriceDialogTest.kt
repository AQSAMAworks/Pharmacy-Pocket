package com.aqsama.pharmacypocket.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.aqsama.pharmacypocket.data.ThemePreference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class SellingPriceDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun acceptsAPriceAsPeopleWriteIt() {
        val saved = mutableListOf<Long>()
        var closed = 0
        compose.setContent { PharmacyPocketTheme(ThemePreference.LIGHT) { SellingPriceDialog("IQD", { saved += it }, { closed++ }, 1500, "Calmodine 500 mg tab 2*10", 1050.toBigDecimal(), 1750) } }
        compose.saveTopWindow("app-reprice")
        // The old price is selected: typing over it must not leave 17501500.
        compose.onNodeWithTag("selling-price-input").performTextInput("1750")
        compose.onNodeWithTag("selling-price-input").assertTextContains("1750")
        compose.onNodeWithText("profit 700", substring = true).assertExists()
        compose.onNodeWithTag("selling-price-input").performTextReplacement("12.5")
        compose.onNodeWithTag("selling-price-save").assertIsNotEnabled()
        compose.onNodeWithTag("selling-price-input").performTextReplacement("١٬٧٥٠")
        compose.onNodeWithTag("selling-price-save").performClick()
        compose.runOnIdle { assertEquals(listOf(1750L), saved); assertEquals(1, closed) }
    }
}
