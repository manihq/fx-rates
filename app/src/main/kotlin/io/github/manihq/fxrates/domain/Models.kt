package io.github.manihq.fxrates.domain

import java.math.BigDecimal
import java.time.LocalDate

/** One published set of rates: 1 [base] = rates[code] units of `code`. Immutable, so safe to share between threads. */
data class RatesSnapshot(
    val base: String,
    val date: LocalDate,
    val rates: Map<String, BigDecimal>,
)

/** One poll result. A failed poll doesn't end the stream; the next poll retries. */
sealed interface RatesUpdate {
    /** [checkedAtMillis] is wall-clock time of this poll; [snapshot] may be unchanged from the previous poll. */
    data class Success(val snapshot: RatesSnapshot, val checkedAtMillis: Long) : RatesUpdate
    data class Failure(val error: Throwable, val atMillis: Long) : RatesUpdate
}

enum class Trend { UP, DOWN, FLAT }
