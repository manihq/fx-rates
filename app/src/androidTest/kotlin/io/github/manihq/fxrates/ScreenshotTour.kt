package io.github.manihq.fxrates

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.clearText
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withSubstring
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.manihq.fxrates.core.ServiceLocator
import io.github.manihq.fxrates.ui.MainActivity
import java.io.File
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Walks through the app's main states with scripted rates and saves a device screenshot of
 * each for the README. Run by the "Android UI tests" workflow, which pulls the files from
 * the device into docs/screenshots.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTour {

    private val api = ScriptedRatesApi(ScriptedRatesApi.FULL)

    @After
    fun tearDown() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        }
        ServiceLocator.ratesApiOverride = null
    }

    @Test
    fun captureStates() {
        ServiceLocator.ratesApiOverride = api
        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.amountInput)).perform(replaceText("100"), closeSoftKeyboard())
            eventually { rowView("AUD", R.id.amount).hasText("153.00") }
            shot("01-rates")

            search("dollar")
            eventually { onView(rowCode("AUD")).check(matches(withText("AUD"))) }
            shot("02-search")

            search("INR")
            eventually { onView(rowCode("INR")).perform(click()) }
            eventually { onView(withId(R.id.baseCode)).check(matches(withText("INR"))) }
            onView(withId(R.id.amountInput)).perform(replaceText("5000"), closeSoftKeyboard())
            onView(withId(R.id.searchInput)).perform(clearText(), closeSoftKeyboard())
            eventually { rowView("AUD", R.id.amount).hasText("90.53") }
            shot("03-base-inr")

            // Next polls see the rupee weaken against some currencies and strengthen against others.
            api.bump("INR" to "1.004", "AUD" to "1.02", "BRL" to "0.97", "CHF" to "1.01")
            eventually { rowView("AUD", R.id.trend).hasText("▲") }
            shot("04-live-updates")

            api.failing = true
            eventually { onView(withId(R.id.statusText)).check(matches(withSubstring("Offline"))) }
            shot("05-offline")

            api.failing = false
            api.bump()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            }
            eventually { onView(withId(R.id.statusText)).check(matches(withSubstring("Live"))) }
            eventually { rowView("AUD", R.id.amount).hasText("90.53") }
            shot("06-dark")
        }
    }

    private fun search(text: String) {
        onView(withId(R.id.searchInput)).perform(replaceText(text), closeSoftKeyboard())
    }

    private fun shot(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        Thread.sleep(600) // let the keyboard and list animations settle
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
