package io.github.manihq.fxrates.testing

import io.github.manihq.fxrates.core.AppDispatchers
import io.github.manihq.fxrates.data.RatesApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import kotlin.coroutines.cancellation.CancellationException

/** Replaces Dispatchers.Main (used by viewModelScope) with a virtual-time test dispatcher. */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = StandardTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

/** Every dispatcher on one virtual clock, so `advanceTimeBy(1_500)` means "one poll later". */
class TestDispatchers(scheduler: TestCoroutineScheduler) : AppDispatchers {
    private val dispatcher = StandardTestDispatcher(scheduler)
    override val main: CoroutineDispatcher = dispatcher
    override val io: CoroutineDispatcher = dispatcher
    override val default: CoroutineDispatcher = dispatcher
}

/**
 * A scripted [RatesApi]. Records each call with its virtual start time, can be slow
 * ([latencyMillis]) and counts calls that were cancelled while in flight.
 */
class FakeRatesApi(private val scheduler: TestCoroutineScheduler) : RatesApi {

    data class Call(val base: String, val atMillis: Long)

    val calls = mutableListOf<Call>()
    var cancelledCalls = 0
        private set
    var latencyMillis = 0L

    /** Builds the response for the n-th call (1-based). Throw to simulate a failure. */
    var respond: (base: String, call: Int) -> String = { base, _ -> ratesJson(base, DEFAULT_RATES) }

    override suspend fun latest(base: String): String {
        calls += Call(base, scheduler.currentTime)
        val n = calls.size
        try {
            if (latencyMillis > 0) delay(latencyMillis)
        } catch (e: CancellationException) {
            cancelledCalls++
            throw e
        }
        return respond(base, n)
    }

    companion object {
        val DEFAULT_RATES = mapOf("EUR" to "0.9", "GBP" to "0.8", "JPY" to "150")
    }
}

fun ratesJson(base: String, rates: Map<String, String>, date: String = "2026-12-10"): String =
    rates.entries.joinToString(prefix = """{"amount":1.0,"base":"$base","date":"$date","rates":{""", postfix = "}}") { (code, rate) ->
        """"$code":$rate"""
    }
