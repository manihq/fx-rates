package io.github.manihq.fxrates.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.manihq.fxrates.data.RatesRepository
import io.github.manihq.fxrates.domain.CurrencyCatalog
import io.github.manihq.fxrates.domain.Trend
import io.github.manihq.fxrates.testing.FakeRatesApi
import io.github.manihq.fxrates.testing.MainDispatcherRule
import io.github.manihq.fxrates.testing.TestDispatchers
import io.github.manihq.fxrates.testing.ratesJson
import java.io.IOException
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RatesViewModelTest {

    @get:Rule
    val mainRule = MainDispatcherRule()

    private class Harness(val api: FakeRatesApi, val handle: SavedStateHandle, val vm: RatesViewModel) {
        val state get() = vm.state.value
        val codes get() = state.rows.map { it.code }
        fun row(code: String) = state.rows.single { it.code == code }
    }

    /**
     * Runs [block] with a ViewModel whose every dispatcher, delay and clock is on the test's
     * virtual time, in Locale.US and UTC so formatting is deterministic. The ViewModel's scope
     * is cancelled afterwards, as `onCleared` would, so no poll loop outlives the test.
     */
    private fun vmTest(
        handle: SavedStateHandle = SavedStateHandle(),
        configure: FakeRatesApi.() -> Unit = {},
        block: suspend TestScope.(Harness) -> Unit,
    ) = runTest {
        val api = FakeRatesApi(testScheduler).apply(configure)
        val dispatchers = TestDispatchers(testScheduler)
        val repository = RatesRepository(
            api = api,
            dispatchers = dispatchers,
            monotonicMillis = { testScheduler.currentTime },
            wallClockMillis = { testScheduler.currentTime },
        )
        val vm = RatesViewModel(handle, repository, dispatchers, CurrencyCatalog(Locale.US), Locale.US, ZoneOffset.UTC)
        try {
            block(Harness(api, handle, vm))
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    /** What the Activity does while it is visible. */
    private fun TestScope.subscribe(h: Harness): Job = backgroundScope.launch { h.vm.state.collect {} }

    @Test
    fun `starts loading, then shows every currency except the base, converted and sorted`() = vmTest(
        configure = { respond = { base, _ -> ratesJson(base, mapOf("JPY" to "150", "EUR" to "0.9", "USD" to "1", "GBP" to "0.8")) } },
    ) { h ->
        assertEquals(Status.LOADING, h.state.status)
        subscribe(h)
        runCurrent()

        assertEquals(Status.LIVE, h.state.status)
        assertEquals(listOf("EUR", "GBP", "JPY"), h.codes)
        assertEquals("0.90", h.row("EUR").amountText)
        assertEquals("1 USD = 0.90 EUR", h.row("EUR").rateText)
        assertEquals("Euro", h.row("EUR").name)
        assertEquals("150", h.row("JPY").amountText) // yen has no minor unit
        assertEquals("USD", h.state.base.code)
        assertEquals("00:00:00", h.state.checkedAtText)
        assertEquals("Dec 10, 2026", h.state.ratesDateText)
    }

    @Test
    fun `typing an amount recalculates rows without another request`() = vmTest { h ->
        subscribe(h)
        runCurrent()

        h.vm.onAmountChanged("1,250.5")
        runCurrent()
        assertEquals("1,125.45", h.row("EUR").amountText)
        assertEquals("187,575", h.row("JPY").amountText)

        h.vm.onAmountChanged("12,5") // decimal comma
        runCurrent()
        assertEquals("11.25", h.row("EUR").amountText)

        assertEquals(1, h.api.calls.size)
        assertEquals("12,5", h.handle[RatesViewModel.KEY_AMOUNT])
    }

    @Test
    fun `an invalid amount flags the field and blanks the converted values`() = vmTest { h ->
        subscribe(h)
        runCurrent()

        h.vm.onAmountChanged("12abc")
        runCurrent()

        assertFalse(h.state.amountValid)
        assertTrue(h.state.rows.all { it.amountText == RatesViewModel.NO_VALUE })
        assertEquals("rates are still shown", "1 USD = 0.90 EUR", h.row("EUR").rateText)
    }

    @Test
    fun `search matches currency code or name, case-insensitively`() = vmTest { h ->
        subscribe(h)
        runCurrent()

        h.vm.onQueryChanged("gbp")
        runCurrent()
        assertEquals(listOf("GBP"), h.codes)

        h.vm.onQueryChanged("  yen ")
        runCurrent()
        assertEquals(listOf("JPY"), h.codes)

        h.vm.onQueryChanged("zzz")
        runCurrent()
        assertTrue(h.state.rows.isEmpty())
        assertTrue(h.state.noMatches)

        h.vm.onQueryChanged("")
        runCurrent()
        assertEquals(3, h.state.rows.size)
        assertFalse(h.state.noMatches)
    }

    @Test
    fun `changing the base cancels the old poll loop and polls only the new base`() = vmTest(
        configure = { latencyMillis = 1_000 },
    ) { h ->
        subscribe(h)
        runCurrent()
        advanceTimeBy(500) // USD request in flight

        h.vm.onBaseSelected("EUR")
        runCurrent()
        assertEquals("in-flight USD request was cancelled", 1, h.api.cancelledCalls)
        assertEquals("EUR", h.handle[RatesViewModel.KEY_BASE])

        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(listOf("USD"), h.api.calls.map { it.base }.distinct().take(1))
        assertTrue(h.api.calls.drop(1).all { it.base == "EUR" })
        assertEquals("EUR", h.state.base.code)
        assertFalse("EUR" in h.codes)
        assertEquals(listOf("GBP", "JPY"), h.codes)
    }

    @Test
    fun `selecting the current base does not restart polling`() = vmTest { h ->
        subscribe(h)
        runCurrent()
        h.vm.onBaseSelected("USD")
        runCurrent()
        assertEquals(1, h.api.calls.size)
    }

    @Test
    fun `a failed poll keeps the last rates and reports offline until the next success`() = vmTest(
        configure = { respond = { base, call -> if (call == 2) throw IOException("offline") else ratesJson(base, FakeRatesApi.DEFAULT_RATES) } },
    ) { h ->
        subscribe(h)
        runCurrent()
        assertEquals(Status.LIVE, h.state.status)

        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(Status.OFFLINE, h.state.status)
        assertEquals(3, h.state.rows.size)
        assertEquals("time of the last good poll", "00:00:00", h.state.checkedAtText)

        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(Status.LIVE, h.state.status)
        assertEquals("00:00:03", h.state.checkedAtText)
    }

    @Test
    fun `offline with nothing to show when the very first poll fails`() = vmTest(
        configure = { respond = { _, _ -> throw IOException("offline") } },
    ) { h ->
        subscribe(h)
        runCurrent()

        assertEquals(Status.OFFLINE, h.state.status)
        assertTrue(h.state.rows.isEmpty())
        assertNull(h.state.checkedAtText)
        assertFalse(h.state.noMatches)
    }

    @Test
    fun `trend arrows show the direction of the last change and persist while rates are unchanged`() = vmTest(
        configure = {
            respond = { base, call ->
                ratesJson(base, if (call == 1) mapOf("EUR" to "0.9", "GBP" to "0.8", "JPY" to "150") else mapOf("EUR" to "0.91", "GBP" to "0.79", "JPY" to "150"))
            }
        },
    ) { h ->
        subscribe(h)
        runCurrent()
        assertTrue(h.state.rows.all { it.trend == Trend.FLAT })

        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(Trend.UP, h.row("EUR").trend)
        assertEquals(Trend.DOWN, h.row("GBP").trend)
        assertEquals(Trend.FLAT, h.row("JPY").trend)

        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(Trend.UP, h.row("EUR").trend)
    }

    @Test
    fun `polling stops 5 seconds after the screen stops collecting and resumes when it returns`() = vmTest { h ->
        val screen = subscribe(h)
        runCurrent()
        screen.cancel() // app went to the background

        advanceTimeBy(60_000)
        runCurrent()
        assertEquals("polls at 0, 1.5, 3 and 4.5 s, then stops", 4, h.api.calls.size)

        subscribe(h)
        runCurrent()
        assertEquals(5, h.api.calls.size)
    }

    @Test
    fun `no polling happens without a subscriber`() = vmTest { h ->
        advanceTimeBy(10_000)
        runCurrent()
        assertTrue(h.api.calls.isEmpty())
    }

    @Test
    fun `base and amount are restored from saved state after process death`() = vmTest(
        handle = SavedStateHandle(mapOf(RatesViewModel.KEY_BASE to "GBP", RatesViewModel.KEY_AMOUNT to "10")),
    ) { h ->
        assertEquals("10", h.vm.initialAmountText)
        subscribe(h)
        runCurrent()
        assertEquals("GBP", h.api.calls.single().base)
        assertEquals("9.00", h.row("EUR").amountText)
    }
}
