package io.github.manihq.fxrates.domain

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountParserTest {

    private fun assertParses(expected: String, input: String) =
        assertEquals(input, 0, BigDecimal(expected).compareTo(AmountParser.parse(input)))

    @Test
    fun `plain and grouped numbers`() {
        assertParses("1", "1")
        assertParses("12.5", "12.5")
        assertParses("1250", "1,250")
        assertParses("1250000.75", "1,250,000.75")
        assertParses("0.5", ".5")
        assertParses("10", "10.")
    }

    @Test
    fun `decimal comma`() {
        assertParses("12.5", "12,5")
        assertParses("12.50", "12,50")
        assertParses("1250.75", "1.250,75")
        assertParses("0.5", ",5")
    }

    @Test
    fun `rejects what is not a non-negative number`() {
        listOf("", "  ", "abc", "-5", "1e5", "1..2", "12,3,4.5.6", "9".repeat(AmountParser.MAX_LENGTH + 1)).forEach {
            assertNull(it, AmountParser.parse(it))
        }
    }
}
