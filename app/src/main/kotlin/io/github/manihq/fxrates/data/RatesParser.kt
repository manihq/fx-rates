package io.github.manihq.fxrates.data

import io.github.manihq.fxrates.domain.RatesSnapshot
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONException
import org.json.JSONObject

/**
 * Parses Frankfurter's `{"amount":1.0,"base":"USD","date":"2026-12-10","rates":{"EUR":0.92,...}}`.
 * Pure CPU work with no shared state: callers run it on the Default dispatcher.
 */
object RatesParser {

    fun parse(json: String): RatesSnapshot = try {
        val root = JSONObject(json)
        val ratesJson = root.getJSONObject("rates")
        val rates = HashMap<String, BigDecimal>(ratesJson.length() * 2)
        val keys = ratesJson.keys()
        while (keys.hasNext()) {
            val code = keys.next()
            // Read the decimal text rather than a double so "0.9234" stays exactly 0.9234.
            val rate = BigDecimal(ratesJson.get(code).toString())
            if (rate.signum() > 0) rates[code] = rate
        }
        RatesSnapshot(
            base = root.getString("base"),
            date = LocalDate.parse(root.getString("date")),
            rates = rates,
        )
    } catch (e: JSONException) {
        throw IOException("Malformed rates response", e)
    } catch (e: RuntimeException) {
        // NumberFormatException, DateTimeParseException
        throw IOException("Malformed rates response", e)
    }
}
