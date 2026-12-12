# FX Rates

An Android app that shows live currency exchange rates, written with Kotlin coroutines, Flow
and XML views. Rates come from [Frankfurter](https://frankfurter.dev) (European Central Bank
reference rates, no API key).

- Converts any amount from the base currency into ~30 currencies, as you type.
- Tap any currency to make it the base. Search by code or name.
- Polls every 1.5 s while the screen is visible, shows whether it is live or offline, and marks
  rates that went up ▲ or down ▼.
- Light and dark theme, edge-to-edge, survives rotation and process death.

<p>
  <img src="docs/screenshots/01-rates.png" width="200" alt="Rates for 100 US dollars" />
  <img src="docs/screenshots/03-base-inr.png" width="200" alt="Indian rupee as the base currency" />
  <img src="docs/screenshots/04-live-updates.png" width="200" alt="Rates going up and down after a poll" />
</p>
<p>
  <img src="docs/screenshots/02-search.png" width="200" alt="Searching for dollar currencies" />
  <img src="docs/screenshots/05-offline.png" width="200" alt="Offline, showing the last rates" />
  <img src="docs/screenshots/06-dark.png" width="200" alt="Dark theme" />
</p>

Screenshots are captured on an emulator by the [Android UI tests](.github/workflows/android-ui.yml) workflow,
with scripted rates.

## Architecture

```
FrankfurterApi (IO) → RatesRepository (poll loop) → RatesViewModel (Default) → StateFlow<RatesUiState> → MainActivity (Main, views only)
```

| Layer | File | Runs on |
| --- | --- | --- |
| HTTP request | `data/RatesApi.kt` | IO, interruptible |
| JSON parsing | `data/RatesParser.kt` | Default |
| 1.5 s poll loop | `data/RatesRepository.kt` | caller's context; switches itself |
| Conversion, formatting, filtering, sorting | `ui/RatesViewModel.kt` | Default (`flowOn`) |
| Binding | `ui/MainActivity.kt`, `ui/RatesAdapter.kt` | Main, `setText` only |

### Concurrency and thread safety

- **Every suspend function is main-safe.** The API switches to IO, parsing switches to Default;
  callers never pick a dispatcher. Dispatchers are injected (`AppDispatchers`), so tests run
  everything on one virtual clock.
- **No shared mutable state.** The poll loop keeps its state in local variables of a cold flow,
  confined to one coroutine. UI state is an immutable data class published through `StateFlow`.
  Inputs are `StateFlow`s / `SavedStateHandle`. The only shared cache (`CurrencyCatalog`) is a
  `ConcurrentHashMap` with atomic `computeIfAbsent`. No locks needed anywhere.
- **Polls never overlap**: the next request starts after the previous one finished, at a fixed
  1.5 s rate (a 400 ms request waits 1.1 s).
- **Structured concurrency and cancellation.** Polling runs inside the collector's coroutine:
  `repeatOnLifecycle(STARTED)` in the Activity → `stateIn(viewModelScope, WhileSubscribed(5s))`
  → `flatMapLatest` on the base currency → the poll loop. Leaving the screen stops polling 5 s
  later (a rotation doesn't restart it); changing the base cancels the old loop and its
  in-flight request; clearing the ViewModel cancels everything. The blocking socket read is in
  `runInterruptible`, so cancellation interrupts it.
- **Errors don't end the stream.** A failed or timed-out poll becomes `RatesUpdate.Failure` and
  the loop goes on. `CancellationException` is always re-thrown; timeouts use
  `withTimeoutOrNull` because `TimeoutCancellationException` would otherwise end the loop.
  Values are emitted outside the `try`, so a downstream exception is never mistaken for a
  network error.
- **`mapLatest`** drops a stale state build when the user types faster than it can be formatted.

### UI and memory performance

- Shallow layouts: one `ConstraintLayout` per screen and per row, fixed 72 dp rows, no nested
  weights.
- `ListAdapter` diffs on a background thread. Rows whose numbers changed are re-bound with a
  payload (only the amount, rate and arrow), with change animations off.
- Stable ids, click listener created once per view holder, no formatting or allocation in
  `onBind`.
- The Activity touches a view only when its value changed; `setText` on an unchanged
  `TextView` would still request a layout.
- Tabular figures (`fontFeatureSettings="tnum"`) so numbers don't change width every poll.
- Unchanged API responses (rates change once a day) are not parsed again.
- Exact `BigDecimal` maths, never `Double`.

## Tests

`./gradlew testDebugUnitTest`

- `RatesRepositoryTest`: 1.5 s cadence, fixed rate with slow responses, no overlapping
  requests, failure and timeout recovery, cancellation of the loop and of the in-flight request,
  no re-parsing of unchanged responses, exception transparency.
- `RatesViewModelTest`: loading → live, conversion and formatting, recalculation without a new
  request, invalid amounts, search, base switching cancelling the old loop, offline handling,
  trend arrows, polling stopping 5 s after the screen stops, saved-state restore.
- `RatesParserTest`, `AmountParserTest`, `CurrencyCatalogTest`.

### UI tests

`./gradlew connectedDebugAndroidTest` (needs a device or emulator; no network: rates come from
`ScriptedRatesApi`, injected through `ServiceLocator`).

- `RatesScreenTest` (Espresso): live rates on launch, conversion as you type, decimal comma, invalid
  amounts, search by code and name, tapping a currency to make it the base, offline with and without
  data and recovery, trend arrows after a rate change, rotation keeping amount and base, and polling
  stopping in the background.
- `ScreenshotTour`: walks through the main states and saves the screenshots above.

The [Android UI tests](.github/workflows/android-ui.yml) workflow runs both on an API 34 emulator and
commits the screenshots to `docs/screenshots`.

## Build

Android Studio with AGP 9.4, or `./gradlew assembleDebug`. CI builds, lints and tests every push.
