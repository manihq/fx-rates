package io.github.manihq.fxrates.core

import io.github.manihq.fxrates.data.FrankfurterApi
import io.github.manihq.fxrates.data.RatesApi

/**
 * The one place the app picks its rates source. UI tests set [ratesApiOverride] to a fake
 * before launching the activity, so they run offline with known rates.
 */
object ServiceLocator {
    @Volatile
    var ratesApiOverride: RatesApi? = null

    fun ratesApi(dispatchers: AppDispatchers): RatesApi = ratesApiOverride ?: FrankfurterApi(dispatchers)
}
