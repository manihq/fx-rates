package io.github.manihq.fxrates.data

import io.github.manihq.fxrates.testing.ratesJson
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class RatesParserTest {

    @Test
    fun `parses base, date and rates`() {
        val snapshot = RatesParser.parse(ratesJson("USD", mapOf("EUR" to "0.9234", "JPY" to "151.2")))
        assertEquals("USD", snapshot.base)
        assertEquals(LocalDate.of(2026, 12, 10), snapshot.date)
        assertEquals(mapOf("EUR" to BigDecimal("0.9234"), "JPY" to BigDecimal("151.2")), snapshot.rates)
    }

    @Test
    fun `keeps rates exact instead of going through a double`() {
        val snapshot = RatesParser.parse(ratesJson("USD", mapOf("IDR" to "16283.1")))
        assertEquals(0, BigDecimal("16283.1").compareTo(snapshot.rates.getValue("IDR")))
    }

    @Test
    fun `drops zero and negative rates`() {
        val snapshot = RatesParser.parse(ratesJson("USD", mapOf("EUR" to "0.9", "BAD" to "0", "NEG" to "-1")))
        assertEquals(setOf("EUR"), snapshot.rates.keys)
        assertFalse("BAD" in snapshot.rates)
    }

    @Test
    fun `malformed responses become IOException`() {
        listOf(
            "not json",
            """{"base":"USD","date":"2026-12-10"}""",
            """{"base":"USD","date":"yesterday","rates":{}}""",
            """{"base":"USD","date":"2026-12-10","rates":{"EUR":"abc"}}""",
        ).forEach { body -> assertThrows(body, IOException::class.java) { RatesParser.parse(body) } }
    }
}
