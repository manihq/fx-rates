package io.github.manihq.fxrates.ui

import io.github.manihq.fxrates.domain.CurrencyInfo
import io.github.manihq.fxrates.domain.Trend

enum class Status { LOADING, LIVE, OFFLINE }

/**
 * Everything the screen shows, already formatted on the Default dispatcher. Binding it to
 * views is only `setText`, so the main thread does no number, date or currency work.
 * Immutable, so it is safe to hand from the background to the main thread.
 */
data class RatesUiState(
    val base: CurrencyInfo,
    val amountValid: Boolean,
    val status: Status,
    /** Time of the latest successful poll, e.g. "21:55:03". */
    val checkedAtText: String?,
    /** Publication date of the rates, e.g. "10 Dec 2026". */
    val ratesDateText: String?,
    val rows: List<RateRowUi>,
    /** True when rates are loaded but the search matches nothing. */
    val noMatches: Boolean,
)

data class RateRowUi(
    val code: String,
    val name: String,
    val flag: String,
    /** The entered amount converted into this currency, e.g. "92.34", or "—" for an invalid amount. */
    val amountText: String,
    /** e.g. "1 USD = 0.9234 EUR". */
    val rateText: String,
    val trend: Trend,
)
