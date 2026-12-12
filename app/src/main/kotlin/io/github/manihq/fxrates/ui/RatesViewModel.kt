package io.github.manihq.fxrates.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.manihq.fxrates.core.AppDispatchers
import io.github.manihq.fxrates.core.DefaultAppDispatchers
import io.github.manihq.fxrates.core.ServiceLocator
import io.github.manihq.fxrates.data.RatesRepository
import io.github.manihq.fxrates.domain.AmountParser
import io.github.manihq.fxrates.domain.CurrencyCatalog
import io.github.manihq.fxrates.domain.CurrencyInfo
import io.github.manihq.fxrates.domain.RatesSnapshot
import io.github.manihq.fxrates.domain.RatesUpdate
import io.github.manihq.fxrates.domain.Trend
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn

/**
 * Turns the polled rates and the user's input into [RatesUiState].
 *
 * - Polling lives exactly as long as the UI collects [state]: `WhileSubscribed` stops it
 *   [STOP_TIMEOUT_MILLIS] after the screen stops (a rotation doesn't restart it), and
 *   `viewModelScope` cancels everything when the ViewModel is cleared.
 * - Changing the base uses `flatMapLatest`, which cancels the old poll loop (and its
 *   in-flight request) before starting the new one, so two loops never race.
 * - Building the state (BigDecimal maths, formatting, filtering, sorting) runs on the Default
 *   dispatcher via `flowOn`; `mapLatest` drops a stale build when input arrives faster than
 *   it can be formatted (fast typing).
 * - Inputs are StateFlows (thread-safe); the base and amount live in [SavedStateHandle] so
 *   they survive process death.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RatesViewModel(
    private val savedState: SavedStateHandle,
    private val repository: RatesRepository,
    dispatchers: AppDispatchers,
    private val catalog: CurrencyCatalog = CurrencyCatalog(),
    private val locale: Locale = Locale.getDefault(),
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {

    private val base: StateFlow<String> = savedState.getStateFlow(KEY_BASE, DEFAULT_BASE)
    private val amountText: StateFlow<String> = savedState.getStateFlow(KEY_AMOUNT, DEFAULT_AMOUNT)
    private val query = MutableStateFlow("")

    // DateTimeFormatter is immutable and thread-safe, so one instance serves every build.
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss", locale).withZone(zone)
    private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)

    private val ratesData: Flow<RatesData> = base.flatMapLatest { code ->
        repository.pollRates(code).scan(RatesData(code)) { data, update -> data.reduce(update) }
    }

    private val amount: Flow<BigDecimal?> = amountText.map { AmountParser.parse(it) }.distinctUntilChanged()

    val state: StateFlow<RatesUiState> =
        combine(ratesData, amount, query.map { it.trim() }.distinctUntilChanged()) { data, amount, query -> Inputs(data, amount, query) }
            .mapLatest { build(it) }
            .flowOn(dispatchers.default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), initialState(base.value))

    /** The amount field's current text, to restore it after process death. */
    val initialAmountText: String get() = amountText.value

    fun onAmountChanged(text: String) {
        if (text != amountText.value) savedState[KEY_AMOUNT] = text
    }

    fun onQueryChanged(text: String) {
        query.value = text
    }

    fun onBaseSelected(code: String) {
        if (code != base.value) savedState[KEY_BASE] = code
    }

    private data class Inputs(val data: RatesData, val amount: BigDecimal?, val query: String)

    private fun build(inputs: Inputs): RatesUiState {
        val data = inputs.data
        val snapshot = data.current
        // NumberFormat is not thread-safe: a fresh instance per build keeps it confined.
        val numbers = NumberFormat.getNumberInstance(locale)
        val rows = snapshot?.rates.orEmpty().entries
            .asSequence()
            .filter { it.key != data.base }
            .map { (code, rate) -> catalog.info(code) to rate }
            .filter { (info, _) -> inputs.query.isEmpty() || info.matches(inputs.query) }
            .sortedBy { (info, _) -> info.code }
            .map { (info, rate) -> row(info, rate, data, inputs.amount, numbers) }
            .toList()
        val status = when {
            data.error != null -> Status.OFFLINE
            snapshot == null -> Status.LOADING
            else -> Status.LIVE
        }
        return RatesUiState(
            base = catalog.info(data.base),
            amountValid = inputs.amount != null,
            status = status,
            checkedAtText = data.lastCheckedAt?.let { timeFormat.format(Instant.ofEpochMilli(it)) },
            ratesDateText = snapshot?.date?.let(dateFormat::format),
            rows = rows,
            noMatches = snapshot != null && rows.isEmpty() && inputs.query.isNotEmpty(),
        )
    }

    private fun row(info: CurrencyInfo, rate: BigDecimal, data: RatesData, amount: BigDecimal?, numbers: NumberFormat): RateRowUi {
        val converted = amount?.multiply(rate)?.setScale(info.fractionDigits, RoundingMode.HALF_EVEN)
        val previous = data.previous?.rates?.get(info.code)
        val trend = when {
            previous == null -> Trend.FLAT
            rate > previous -> Trend.UP
            rate < previous -> Trend.DOWN
            else -> Trend.FLAT
        }
        return RateRowUi(
            code = info.code,
            name = info.name,
            flag = info.flag,
            amountText = converted?.let { numbers.formatFixed(it, info.fractionDigits) } ?: NO_VALUE,
            rateText = "1 ${data.base} = ${numbers.formatRate(rate)} ${info.code}",
            trend = trend,
        )
    }

    private fun CurrencyInfo.matches(query: String) =
        code.contains(query, ignoreCase = true) || name.contains(query, ignoreCase = true)

    private fun NumberFormat.formatFixed(value: BigDecimal, digits: Int): String {
        minimumFractionDigits = digits
        maximumFractionDigits = digits
        return format(value)
    }

    /** Four decimals, or more for tiny rates (1 USD = 0.000061 BTC-like) so they don't print as 0.0000. */
    private fun NumberFormat.formatRate(rate: BigDecimal): String {
        val digits = if (rate < BigDecimal("0.01")) 6 else 4
        minimumFractionDigits = 2
        maximumFractionDigits = digits
        return format(rate)
    }

    private fun initialState(code: String) = RatesUiState(
        base = CurrencyInfo(code, code, CurrencyCatalog.flagFor(code), 2),
        amountValid = true,
        status = Status.LOADING,
        checkedAtText = null,
        ratesDateText = null,
        rows = emptyList(),
        noMatches = false,
    )

    companion object {
        const val KEY_BASE = "base"
        const val KEY_AMOUNT = "amount"
        const val DEFAULT_BASE = "USD"
        const val DEFAULT_AMOUNT = "1"
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val NO_VALUE = "—"

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val dispatchers = DefaultAppDispatchers
                RatesViewModel(
                    savedState = createSavedStateHandle(),
                    repository = RatesRepository(ServiceLocator.ratesApi(dispatchers), dispatchers),
                    dispatchers = dispatchers,
                )
            }
        }
    }
}

/**
 * Accumulated poll results for one base currency. Reduced sequentially by `scan` inside a
 * single coroutine, so it needs no synchronisation.
 */
internal data class RatesData(
    val base: String,
    val current: RatesSnapshot? = null,
    /** The last snapshot whose rates differed from [current]; drives the up/down arrows. */
    val previous: RatesSnapshot? = null,
    val lastCheckedAt: Long? = null,
    /** The error of the latest poll, or null when it succeeded. */
    val error: Throwable? = null,
) {
    fun reduce(update: RatesUpdate): RatesData = when (update) {
        is RatesUpdate.Success -> {
            val changed = current != null && current.rates != update.snapshot.rates
            copy(
                current = update.snapshot,
                previous = if (changed) current else previous,
                lastCheckedAt = update.checkedAtMillis,
                error = null,
            )
        }
        is RatesUpdate.Failure -> copy(error = update.error)
    }
}
