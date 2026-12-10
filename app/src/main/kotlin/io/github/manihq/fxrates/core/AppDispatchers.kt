package io.github.manihq.fxrates.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * The three places work runs. Injected (never `Dispatchers.X` directly) so tests can swap in
 * a single virtual-time dispatcher and control polling deterministically.
 *
 * - [io]: blocking input/output: the HTTP request.
 * - [default]: CPU work: JSON parsing, BigDecimal maths, number/date formatting, sorting.
 * - [main]: only for touching views. Nothing in this app blocks it.
 */
interface AppDispatchers {
    val main: CoroutineDispatcher
    val io: CoroutineDispatcher
    val default: CoroutineDispatcher
}

object DefaultAppDispatchers : AppDispatchers {
    override val main: CoroutineDispatcher get() = Dispatchers.Main.immediate
    override val io: CoroutineDispatcher get() = Dispatchers.IO
    override val default: CoroutineDispatcher get() = Dispatchers.Default
}
