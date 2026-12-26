package com.example.gymmanagement

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.gymmanagement.activities.AuthActivity
import com.example.gymmanagement.database.GymDb
import java.util.UUID
import org.hamcrest.Matchers.allOf
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeskUiTest {
    @Test fun registerOpenDashboardAndNavigateAllTabs() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val session = context.getSharedPreferences("gym_session", 0)
        val oldOwner = session.getLong("owner", 0)
        val email = "ui-${UUID.randomUUID()}@example.com"
        session.edit().remove("owner").commit()
        try {
            ActivityScenario.launch(AuthActivity::class.java).use {
                onView(withText("Create an owner account")).perform(click())
                enter("Full name", "Front Desk Test")
                enter("Email", email)
                enter("Phone number", "9876501234")
                enter("Password", "ui-test-pass-884")
                enter("Confirm password", "ui-test-pass-884")
                onView(withText("Create account")).perform(click())
                awaitText("Hello, Front")
                onView(withId(R.id.nav_members)).perform(click())
                awaitText("No members match this view.")
                onView(withId(R.id.nav_attendance)).perform(click())
                awaitText("0 currently inside")
                onView(withId(R.id.nav_payments)).perform(click())
                awaitText("Collected This Month")
                onView(withId(R.id.nav_more)).perform(click())
                awaitText("Membership Plans")
                onView(withId(R.id.nav_home)).perform(click())
                awaitText("Hello, Front")
            }
        } finally {
            session.edit().putLong("owner", oldOwner).commit()
            GymDb(context).use { it.writableDatabase.delete("users", "email=?", arrayOf(email)) }
        }
    }
    private fun enter(hint: String, text: String) = onView(allOf(withHint(hint), isAssignableFrom(android.widget.EditText::class.java))).perform(scrollTo(), replaceText(text))
    private fun awaitText(text: String) {
        val until = SystemClock.uptimeMillis() + 45_000
        while (true) {
            try { onView(allOf(withText(text), isDisplayed())).check(matches(isDisplayed())); return }
            catch (error: NoMatchingViewException) { if (SystemClock.uptimeMillis() >= until) throw error }
            SystemClock.sleep(250)
        }
    }
}
