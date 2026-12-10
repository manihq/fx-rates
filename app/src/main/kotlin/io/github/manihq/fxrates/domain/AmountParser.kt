package io.github.manihq.fxrates.domain

import java.math.BigDecimal

/**
 * Reads what the user typed into the amount field. Accepts "1,234.50", "1.234,50", "12,5" and
 * "12.5". A comma is a decimal separator when it is the last separator and is followed by one
 * or two digits; otherwise it groups thousands. Returns null for anything that isn't a
 * non-negative number.
 */
object AmountParser {

    /** Caps input so a pasted 10,000-digit string can't make the BigDecimal maths slow. */
    const val MAX_LENGTH = 18

    fun parse(text: CharSequence): BigDecimal? {
        val raw = text.toString().trim().replace(" ", "").replace(" ", "")
        if (raw.isEmpty() || raw.length > MAX_LENGTH) return null
        val lastComma = raw.lastIndexOf(',')
        val lastDot = raw.lastIndexOf('.')
        val normalized = when {
            lastComma < 0 -> raw
            lastDot > lastComma -> raw.replace(",", "")
            lastDot >= 0 -> raw.replace(".", "").replace(',', '.')
            DECIMAL_COMMA.matches(raw) -> raw.replace(',', '.')
            else -> raw.replace(",", "")
        }
        if (!PLAIN.matches(normalized)) return null
        return normalized.toBigDecimalOrNull()
    }

    private val DECIMAL_COMMA = Regex("\\d*,\\d{1,2}")
    private val PLAIN = Regex("\\d+(\\.\\d*)?|\\.\\d+")
}
