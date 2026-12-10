package io.github.manihq.fxrates.domain

import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Display name, flag and decimals for an ISO 4217 code. */
data class CurrencyInfo(val code: String, val name: String, val flag: String, val fractionDigits: Int)

/**
 * Looks currency details up once and caches them. Called from the Default dispatcher, possibly
 * from several threads at once, so the cache is a [ConcurrentHashMap] (computeIfAbsent is atomic).
 */
class CurrencyCatalog(private val locale: Locale = Locale.getDefault()) {

    private val cache = ConcurrentHashMap<String, CurrencyInfo>()

    fun info(code: String): CurrencyInfo = cache.computeIfAbsent(code) { c ->
        val currency = runCatching { Currency.getInstance(c) }.getOrNull()
        CurrencyInfo(
            code = c,
            name = currency?.getDisplayName(locale)?.replaceFirstChar { it.titlecase(locale) } ?: c,
            flag = flagFor(c),
            fractionDigits = currency?.defaultFractionDigits?.takeIf { it >= 0 } ?: 2,
        )
    }

    companion object {
        /**
         * Builds a flag emoji from the first two letters of the code, which are the ISO 3166
         * country code for almost every currency ("USD" -> US). EUR maps to the EU flag.
         */
        fun flagFor(code: String): String {
            if (code.length < 2 || !code[0].isLetter() || !code[1].isLetter()) return "🏳" // white flag
            val first = Character.codePointAt(code.uppercase(Locale.ROOT), 0) - 'A'.code + REGIONAL_A
            val second = Character.codePointAt(code.uppercase(Locale.ROOT), 1) - 'A'.code + REGIONAL_A
            return String(Character.toChars(first)) + String(Character.toChars(second))
        }

        private const val REGIONAL_A = 0x1F1E6
    }
}
