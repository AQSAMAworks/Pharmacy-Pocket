package com.aqsama.pharmacypocket.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupedDigitsTest {
    @Test fun aLongPriceIsGroupedAndTheCursorStaysBesideItsDigit() {
        for (digits in listOf("", "5", "750", "1750", "12500", "1750000", "9007199254740991")) {
            val shown = GroupedDigits.filter(AnnotatedString(digits))
            assertEquals(digits, shown.text.text.replace(",", ""))
            for (place in 0..digits.length) {
                val there = shown.offsetMapping.originalToTransformed(place)
                assertEquals(digits.take(place), shown.text.text.take(there).replace(",", ""))
                assertEquals(place, shown.offsetMapping.transformedToOriginal(there))
            }
            for (place in 0..shown.text.length) assertEquals(shown.text.text.take(place).count { it != ',' }, shown.offsetMapping.transformedToOriginal(place))
        }
        assertEquals("1,750,000", GroupedDigits.filter(AnnotatedString("1750000")).text.text)
        for (other in listOf("12.50", "١٧٥٠", "1,750", "abcd")) assertEquals(other, GroupedDigits.filter(AnnotatedString(other)).text.text)
    }
}
