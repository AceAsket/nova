package io.github.nofuturekid.nova.extensions

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** WHY (#414): JSON cards wrote "68,8%" in German next to "68,8 %" on every other card. */
class FormatReadingTest {
    private fun read(value: Double, decimals: Int, unit: String, locale: Locale) =
        formatReading(value, decimals, unit, locale).replace('\u00A0', ' ')

    @Test fun thePercentSignFollowsTheLanguage() {
        assertEquals("68,8 %", read(68.8, 1, "%", Locale.GERMANY))
        assertEquals("68.8%", read(68.8, 1, "%", Locale.US))
    }

    @Test fun anyOtherUnitStaysAsTheCardWroteIt() {
        assertEquals("21,5 °C", read(21.5, 1, " °C", Locale.GERMANY))
        assertEquals("9", read(9.0, 0, "", Locale.GERMANY))
    }
}
