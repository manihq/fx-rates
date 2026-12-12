package io.github.manihq.fxrates

import io.github.manihq.fxrates.data.RatesApi
import java.io.IOException
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Offline stand-in for Frankfurter. Rates are fixed per USD and converted for any base, so
 * the expected numbers in the tests are easy to work out. [bump] and [failing] change what
 * the next poll returns, to exercise live updates and the offline state.
 */
class ScriptedRatesApi(perUsd: Map<String, String> = SMALL) : RatesApi {

    private val perUsd: Map<String, BigDecimal> = perUsd.mapValues { BigDecimal(it.value) } + ("USD" to BigDecimal.ONE)

    @Volatile var failing = false
    @Volatile var multipliers: Map<String, BigDecimal> = emptyMap()
    @Volatile var calls = 0
        private set

    /** Makes [code] (per USD) [factor] times its normal value from the next poll on. */
    fun bump(vararg changes: Pair<String, String>) {
        multipliers = changes.associate { (code, factor) -> code to BigDecimal(factor) }
    }

    override suspend fun latest(base: String): String {
        calls++
        if (failing) throw IOException("offline (scripted)")
        val baseRate = rate(base)
        val rates = perUsd.keys.filter { it != base }.sorted().joinToString(",") { code ->
            val value = rate(code).divide(baseRate, MathContext(8, RoundingMode.HALF_EVEN)).stripTrailingZeros().toPlainString()
            "\"$code\":$value"
        }
        return """{"amount":1.0,"base":"$base","date":"2026-12-11","rates":{$rates}}"""
    }

    private fun rate(code: String): BigDecimal = perUsd.getValue(code) * (multipliers[code] ?: BigDecimal.ONE)

    companion object {
        /** Few enough rows that all fit on screen without scrolling. */
        val SMALL = mapOf("EUR" to "0.92", "GBP" to "0.79", "INR" to "84.5", "JPY" to "151.2", "CAD" to "1.38")

        /** The ECB set, for screenshots. */
        val FULL = mapOf(
            "AUD" to "1.53", "BRL" to "5.81", "CAD" to "1.38", "CHF" to "0.88", "CNY" to "7.24", "CZK" to "23.4",
            "DKK" to "6.86", "EUR" to "0.92", "GBP" to "0.79", "HKD" to "7.78", "INR" to "84.5", "JPY" to "151.2",
            "KRW" to "1385", "MXN" to "20.1", "NOK" to "10.9", "NZD" to "1.68", "SEK" to "10.6", "SGD" to "1.34",
            "THB" to "34.2", "TRY" to "34.6", "ZAR" to "17.9",
        )
    }
}
