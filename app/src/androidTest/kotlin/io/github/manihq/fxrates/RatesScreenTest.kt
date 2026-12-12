package io.github.manihq.fxrates

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.clearText
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withSubstring
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.manihq.fxrates.core.ServiceLocator
import io.github.manihq.fxrates.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end tests of the rates screen against [ScriptedRatesApi] (no network). */
@RunWith(AndroidJUnit4::class)
class RatesScreenTest {

    private val api = ScriptedRatesApi()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        ServiceLocator.ratesApiOverride = api
    }

    @After
    fun tearDown() {
        scenario?.close()
        ServiceLocator.ratesApiOverride = null
    }

    private fun launch() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    private fun typeAmount(text: String) {
        onView(withId(R.id.amountInput)).perform(replaceText(text), closeSoftKeyboard())
    }

    @Test
    fun showsLiveRatesForOneUsdByDefault() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }
        rowView("EUR", R.id.rate).hasText("1 USD = 0.92 EUR")
        rowView("JPY", R.id.amount).hasText("151")
        onView(withId(R.id.baseCode)).check(matches(withText("USD")))
        onView(withId(R.id.statusText)).check(matches(withSubstring("Live")))
        onView(rowCode("USD")).check(doesNotExist())
    }

    @Test
    fun typingAnAmountConvertsEveryCurrency() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }

        typeAmount("250")
        eventually { rowView("EUR", R.id.amount).hasText("230.00") }
        rowView("GBP", R.id.amount).hasText("197.50")
        rowView("JPY", R.id.amount).hasText("37,800")
        rowView("INR", R.id.amount).hasText("21,125.00")
    }

    @Test
    fun aDecimalCommaIsAccepted() {
        launch()
        typeAmount("12,5")
        eventually { rowView("EUR", R.id.amount).hasText("11.50") }
    }

    @Test
    fun anInvalidAmountShowsAnErrorAndBlanksTheValues() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }

        typeAmount("1.2.3")
        eventually { onView(withText(R.string.invalid_amount)).check(matches(isDisplayed())) }
        rowView("EUR", R.id.amount).hasText("—")
        rowView("EUR", R.id.rate).hasText("1 USD = 0.92 EUR")

        typeAmount("2")
        eventually { rowView("EUR", R.id.amount).hasText("1.84") }
        onView(withText(R.string.invalid_amount)).check(doesNotExist())
    }

    @Test
    fun searchMatchesCodesAndNames() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }

        onView(withId(R.id.searchInput)).perform(replaceText("yen"), closeSoftKeyboard())
        eventually { onView(rowCode("EUR")).check(doesNotExist()) }
        onView(rowCode("JPY")).check(matches(isDisplayed()))

        onView(withId(R.id.searchInput)).perform(replaceText("gbp"), closeSoftKeyboard())
        eventually { onView(rowCode("GBP")).check(matches(isDisplayed())) }
        onView(rowCode("JPY")).check(doesNotExist())

        onView(withId(R.id.searchInput)).perform(replaceText("zzz"), closeSoftKeyboard())
        eventually { onView(withId(R.id.emptyText)).check(matches(withText(R.string.no_matches))) }

        onView(withId(R.id.searchInput)).perform(clearText(), closeSoftKeyboard())
        eventually { onView(rowCode("EUR")).check(matches(isDisplayed())) }
        onView(withId(R.id.emptyText)).check(matches(org.hamcrest.Matchers.not(isDisplayed())))
    }

    @Test
    fun tappingACurrencyMakesItTheBase() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }

        onView(rowCode("GBP")).perform(click())
        eventually { onView(withId(R.id.baseCode)).check(matches(withText("GBP"))) }
        eventually { rowView("USD", R.id.rate).hasText("1 GBP = 1.2658 USD") }
        rowView("EUR", R.id.rate).hasText("1 GBP = 1.1646 EUR")
        onView(rowCode("GBP")).check(doesNotExist())
        onView(withId(R.id.baseName)).check(matches(withText("British Pound")))
    }

    @Test
    fun offlineWithNoDataSaysSoAndKeepsRetrying() {
        api.failing = true
        launch()
        eventually { onView(withId(R.id.emptyText)).check(matches(withText(R.string.offline_no_data))) }
        onView(withId(R.id.statusText)).check(matches(withSubstring("Offline")))
        val callsBefore = api.calls
        Thread.sleep(3_200)
        assertTrue("keeps polling while offline", api.calls >= callsBefore + 2)

        api.failing = false
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }
        onView(withId(R.id.statusText)).check(matches(withSubstring("Live")))
    }

    @Test
    fun goingOfflineKeepsTheLastRates() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }
        api.failing = true
        eventually { onView(withId(R.id.statusText)).check(matches(withSubstring("Offline"))) }
        rowView("EUR", R.id.amount).hasText("0.92")
    }

    @Test
    fun rateChangesShowTrendArrows() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }

        api.bump("EUR" to "1.01", "GBP" to "0.99")
        eventually { rowView("EUR", R.id.trend).hasText("▲") }
        rowView("GBP", R.id.trend).hasText("▼")
        rowView("JPY", R.id.trend).hasText("")
        rowView("EUR", R.id.amount).hasText("0.93")
    }

    @Test
    fun amountAndBaseSurviveRotation() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }
        typeAmount("42")
        onView(rowCode("EUR")).perform(click())
        eventually { onView(withId(R.id.baseCode)).check(matches(withText("EUR"))) }

        scenario!!.recreate()

        eventually { onView(withId(R.id.baseCode)).check(matches(withText("EUR"))) }
        onView(withId(R.id.amountInput)).check(matches(withText("42")))
        eventually { rowView("USD", R.id.amount).hasText("45.65") }
    }

    @Test
    fun pollingStopsInTheBackground() {
        launch()
        eventually { rowView("EUR", R.id.amount).hasText("0.92") }
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        Thread.sleep(5_500) // the ViewModel keeps polling 5 s after the screen stops
        val stoppedAt = api.calls
        Thread.sleep(3_500)
        assertTrue("no polls while in the background", api.calls == stoppedAt)

        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        eventually { assertTrue(api.calls > stoppedAt) }
    }
}
