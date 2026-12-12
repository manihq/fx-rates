package io.github.manihq.fxrates

import android.view.View
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.ViewInteraction
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.hasSibling
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import org.hamcrest.Matcher
import org.hamcrest.Matchers.allOf

/**
 * Polling and rate updates run on real coroutines that Espresso can't see, so assertions
 * about polled data retry until they pass or [timeoutMillis] runs out.
 */
fun eventually(timeoutMillis: Long = 8_000, assertion: () -> Unit) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (true) {
        try {
            assertion()
            return
        } catch (e: Throwable) {
            if (System.currentTimeMillis() > deadline) throw e
            Thread.sleep(100)
        }
    }
}

/** A view of the list row for [code], e.g. `rowView("EUR", R.id.amount)`. */
fun rowView(code: String, viewId: Int): ViewInteraction = onView(
    allOf(withId(viewId), hasSibling(allOf(withId(R.id.code), withText(code))), isDescendantOfA(withId(R.id.list))),
)

fun ViewInteraction.hasText(text: String): ViewInteraction = check(matches(withText(text)))

fun rowCode(code: String): Matcher<View> = allOf(withId(R.id.code), withText(code), isDescendantOfA(withId(R.id.list)))
