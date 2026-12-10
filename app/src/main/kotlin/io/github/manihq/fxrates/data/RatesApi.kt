package io.github.manihq.fxrates.data

import io.github.manihq.fxrates.core.AppDispatchers
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/** Fetches the raw JSON of the latest rates for [base]. Main-safe: implementations switch threads themselves. */
fun interface RatesApi {
    suspend fun latest(base: String): String
}

/**
 * Frankfurter (European Central Bank reference rates, no API key): https://frankfurter.dev
 *
 * The blocking socket read runs on the IO dispatcher inside [runInterruptible], so cancelling
 * the coroutine (screen left, base changed, timeout) interrupts the thread instead of leaving
 * it blocked; the connect/read timeouts bound the call even if the interrupt is not honoured.
 */
class FrankfurterApi(
    private val dispatchers: AppDispatchers,
    private val baseUrl: String = "https://api.frankfurter.dev/v1",
) : RatesApi {

    override suspend fun latest(base: String): String = withContext(dispatchers.io) {
        val url = URL("$baseUrl/latest?base=" + URLEncoder.encode(base, "UTF-8"))
        val connection = url.openConnection() as HttpURLConnection
        try {
            runInterruptible {
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                connection.setRequestProperty("Accept", "application/json")
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("HTTP $code")
                connection.inputStream.bufferedReader().use { it.readText() }
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MILLIS = 5_000
    }
}
