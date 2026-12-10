package io.github.manihq.fxrates.domain

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class CurrencyCatalogTest {

    private val catalog = CurrencyCatalog(Locale.US)

    @Test
    fun `flags come from the country part of the code`() {
        assertEquals("🇺🇸", CurrencyCatalog.flagFor("USD"))
        assertEquals("🇪🇺", CurrencyCatalog.flagFor("EUR"))
        assertEquals("🇮🇳", CurrencyCatalog.flagFor("INR"))
    }

    @Test
    fun `names and decimals come from ISO 4217`() {
        assertEquals("Japanese Yen", catalog.info("JPY").name)
        assertEquals(0, catalog.info("JPY").fractionDigits)
        assertEquals(2, catalog.info("EUR").fractionDigits)
    }

    @Test
    fun `unknown codes fall back to the code and two decimals`() {
        assertEquals(CurrencyInfo("XYZ", "XYZ", CurrencyCatalog.flagFor("XYZ"), 2), catalog.info("XYZ"))
    }

    @Test
    fun `lookups are cached`() {
        assertSame(catalog.info("GBP"), catalog.info("GBP"))
    }
}
