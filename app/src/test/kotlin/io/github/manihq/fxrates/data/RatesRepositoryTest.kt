package io.github.manihq.fxrates.data

import io.github.manihq.fxrates.domain.RatesSnapshot
import io.github.manihq.fxrates.domain.RatesUpdate
import io.github.manihq.fxrates.testing.FakeRatesApi
import io.github.manihq.fxrates.testing.TestDispatchers
import io.github.manihq.fxrates.testing.ratesJson
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RatesRepositoryTest {

    private fun TestScope.repository(
        api: FakeRatesApi,
        requestTimeoutMillis: Long = RatesRepository.REQUEST_TIMEOUT_MILLIS,
        parse: (String) -> RatesSnapshot = RatesParser::parse,
    ) = RatesRepository(
        api = api,
        dispatchers = TestDispatchers(testScheduler),
        requestTimeoutMillis = requestTimeoutMillis,
        monotonicMillis = { testScheduler.currentTime },
        wallClockMillis = { testScheduler.currentTime },
        parse = parse,
    )

    private fun TestScope.collect(repository: RatesRepository, base: String = "USD"): MutableList<RatesUpdate> {
        val updates = mutableListOf<RatesUpdate>()
        backgroundScope.launch { repository.pollRates(base).toList(updates) }
        return updates
    }

    @Test
    fun `polls immediately and then every 1_5 seconds`() = runTest {
        val api = FakeRatesApi(testScheduler)
        val updates = collect(repository(api))

        runCurrent()
        assertEquals(1, api.calls.size)
        advanceTimeBy(1_499)
        assertEquals("no poll before 1.5 s", 1, api.calls.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, api.calls.size)
        advanceTimeBy(4_500)
        runCurrent()

        assertEquals(listOf(0L, 1_500L, 3_000L, 4_500L, 6_000L), api.calls.map { it.atMillis })
        assertEquals(5, updates.size)
        assertTrue(updates.all { it is RatesUpdate.Success })
    }

    @Test
    fun `slow responses keep a fixed 1_5 second rate and never overlap`() = runTest {
        val api = FakeRatesApi(testScheduler).apply { latencyMillis = 400 }
        val updates = collect(repository(api))

        advanceTimeBy(4_000)
        runCurrent()

        assertEquals(listOf(0L, 1_500L, 3_000L), api.calls.map { it.atMillis })
        assertEquals(listOf(400L, 1_900L, 3_400L), updates.map { (it as RatesUpdate.Success).checkedAtMillis })
    }

    @Test
    fun `a request slower than the interval is followed by the next one immediately, not concurrently`() = runTest {
        val api = FakeRatesApi(testScheduler).apply { latencyMillis = 2_000 }
        collect(repository(api))

        advanceTimeBy(4_500)
        runCurrent()

        assertEquals(listOf(0L, 2_000L, 4_000L), api.calls.map { it.atMillis })
    }

    @Test
    fun `a failed poll is reported and polling continues`() = runTest {
        val api = FakeRatesApi(testScheduler).apply {
            respond = { base, call -> if (call == 2) throw IOException("offline") else ratesJson(base, FakeRatesApi.DEFAULT_RATES) }
        }
        val updates = collect(repository(api))

        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(3, updates.size)
        assertTrue(updates[0] is RatesUpdate.Success)
        assertTrue((updates[1] as RatesUpdate.Failure).error is IOException)
        assertTrue(updates[2] is RatesUpdate.Success)
    }

    @Test
    fun `a hung request times out as a failure without ending the loop`() = runTest {
        val api = FakeRatesApi(testScheduler).apply { latencyMillis = 60_000 }
        val updates = collect(repository(api, requestTimeoutMillis = 1_000))

        advanceTimeBy(1_000)
        runCurrent()
        assertTrue((updates.single() as RatesUpdate.Failure).error is TimeoutException)
        assertEquals("the timed-out request was cancelled", 1, api.cancelledCalls)

        advanceTimeBy(500)
        runCurrent()
        assertEquals("next poll still happens at 1.5 s", listOf(0L, 1_500L), api.calls.map { it.atMillis })
    }

    @Test
    fun `cancelling the collector stops polling and cancels the request in flight`() = runTest {
        val api = FakeRatesApi(testScheduler).apply { latencyMillis = 1_000 }
        val updates = mutableListOf<RatesUpdate>()
        val job = launch { repository(api).pollRates("USD").toList(updates) }

        advanceTimeBy(500)
        job.cancel()
        advanceTimeBy(60_000)
        runCurrent()

        assertEquals(1, api.calls.size)
        assertEquals(1, api.cancelledCalls)
        assertTrue("cancellation is not reported as a failure", updates.isEmpty())
        assertTrue(job.isCancelled)
    }

    @Test
    fun `an unchanged response is not parsed again`() = runTest {
        val api = FakeRatesApi(testScheduler).apply {
            respond = { base, call -> ratesJson(base, if (call <= 3) mapOf("EUR" to "0.9") else mapOf("EUR" to "0.91")) }
        }
        var parses = 0
        val updates = collect(repository(api, parse = { parses++; RatesParser.parse(it) }))

        advanceTimeBy(4_500)
        runCurrent()

        assertEquals(4, updates.size)
        assertEquals(2, parses)
        val snapshots = updates.map { (it as RatesUpdate.Success).snapshot }
        assertSame(snapshots[0], snapshots[2])
        assertEquals("0.91", snapshots[3].rates.getValue("EUR").toPlainString())
    }

    @Test
    fun `exceptions thrown by the collector are not swallowed as poll failures`() = runTest {
        val api = FakeRatesApi(testScheduler)
        val result = runCatching { repository(api).pollRates("USD").collect { throw IllegalStateException("boom") } }
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(1, api.calls.size)
    }

    @Test
    fun `requests the base currency it was asked for`() = runTest {
        val api = FakeRatesApi(testScheduler)
        collect(repository(api), base = "INR")
        runCurrent()
        assertEquals("INR", api.calls.single().base)
    }
}
