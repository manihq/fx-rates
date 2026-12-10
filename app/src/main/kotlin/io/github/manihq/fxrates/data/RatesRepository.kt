package io.github.manihq.fxrates.data

import io.github.manihq.fxrates.core.AppDispatchers
import io.github.manihq.fxrates.domain.RatesSnapshot
import io.github.manihq.fxrates.domain.RatesUpdate
import java.util.concurrent.TimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Polls the rates API every [intervalMillis] for as long as someone collects the flow.
 *
 * Concurrency and thread safety:
 * - The flow is cold and each collector gets its own loop. All loop state (the last body and
 *   snapshot) is local to that loop, confined to one coroutine, so nothing is shared and no
 *   locks are needed.
 * - Polls never overlap: the next request starts only after the previous one finished. The
 *   loop is fixed-rate: a request that took 400 ms waits 1,100 ms, not 1,500 ms.
 * - It is cancelled with its collector (structured concurrency). [delay] and the API call are
 *   cancellation points; a [CancellationException] is always re-thrown, never reported as an
 *   error.
 * - A failed or timed-out poll is emitted as [RatesUpdate.Failure] and the loop goes on.
 * - Network on IO (inside [RatesApi]); parsing on Default. Main-safe to collect from anywhere.
 */
class RatesRepository(
    private val api: RatesApi,
    private val dispatchers: AppDispatchers,
    private val intervalMillis: Long = POLL_INTERVAL_MILLIS,
    private val requestTimeoutMillis: Long = REQUEST_TIMEOUT_MILLIS,
    /** Monotonic time for scheduling (virtual time in tests). */
    private val monotonicMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Wall-clock time shown to the user. */
    private val wallClockMillis: () -> Long = System::currentTimeMillis,
    private val parse: (String) -> RatesSnapshot = RatesParser::parse,
) {

    fun pollRates(base: String): Flow<RatesUpdate> = flow {
        var lastBody: String? = null
        var lastSnapshot: RatesSnapshot? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            val startedAt = monotonicMillis()

            val update: RatesUpdate = try {
                // withTimeoutOrNull, not withTimeout: TimeoutCancellationException is a
                // CancellationException and would otherwise end the whole poll loop.
                val body = withTimeoutOrNull(requestTimeoutMillis) { api.latest(base) }
                    ?: throw TimeoutException("No response in ${requestTimeoutMillis} ms")
                // Rates change about once a day, so most polls return the same body. Skip
                // re-parsing it: a string comparison is far cheaper than building the map.
                val previous = lastSnapshot
                val snapshot = if (body == lastBody && previous != null) {
                    previous
                } else {
                    withContext(dispatchers.default) { parse(body) }
                }
                lastBody = body
                lastSnapshot = snapshot
                RatesUpdate.Success(snapshot, wallClockMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RatesUpdate.Failure(e, wallClockMillis())
            }

            // Emit outside the try: an exception thrown downstream must not be caught and
            // turned into a Failure (flow exception transparency).
            emit(update)

            val elapsed = monotonicMillis() - startedAt
            delay((intervalMillis - elapsed).coerceAtLeast(0))
        }
    }

    companion object {
        const val POLL_INTERVAL_MILLIS = 1_500L
        const val REQUEST_TIMEOUT_MILLIS = 10_000L
    }
}
