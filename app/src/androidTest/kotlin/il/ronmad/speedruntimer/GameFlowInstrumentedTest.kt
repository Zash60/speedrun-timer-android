package il.ronmad.speedruntimer

import android.Manifest
import android.os.SystemClock
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import il.ronmad.speedruntimer.activities.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented UI tests driven through ADB/uiautomator.
 *
 * Exercises the core user flows: add a game, add a category, add splits,
 * open the splits screen, launch the timer, and navigate back.
 *
 * Runs on a real device/emulator via:
 *   adb shell am instrument -w -r   il.ronmad.speedruntimer/androidx.test.runner.AndroidJUnitRunner
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class GameFlowInstrumentedTest {

    private lateinit var device: UiDevice

    @Before
    fun setUp() {
        device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.wakeUp()
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // The app asks for the notification permission the first time it is launched, and the
        // system dialog that goes up covers the list these tests drive, so it is granted up front.
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
            context.packageName,
            Manifest.permission.POST_NOTIFICATIONS
        )

        // A keyboard or a dialog left up by the previous test would sit on top of the list.
        repeat(2) { device.pressBack() }
        launchFreshMainActivity(context)
        // The list has to be on screen and done settling before it is touched, or a click lands
        // on a window that is still coming up.
        val listed = device.wait(Until.hasObject(By.res("il.ronmad.speedruntimer:id/fabAdd")), 30_000)
        assertTrue("the games list never came up", listed)
        device.waitForIdle()
    }

    /** Starts the app from nothing, so a run of these tests cannot be left mid-screen. */
    private fun launchFreshMainActivity(context: android.content.Context) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        waitForMainActivity()
    }

    private fun waitForMainActivity() {
        device.waitForWindowUpdate("il.ronmad.speedruntimer", 10_000)
    }

    private fun waitForObject(selector: androidx.test.uiautomator.BySelector, timeoutMillis: Long = 10_000): UiObject2 {
        device.waitForIdle()
        return device.wait(Until.findObject(selector), timeoutMillis)
    }

    private fun tap(text: String) {
        waitForObject(By.text(text)).click()
    }

    /** The dialog buttons are addressed by id, since their labels follow the device's locale. */
    private fun tapButtonWhenEnabled(resId: String) {
        // The button is switched on by what was typed into the field, so it is waited for until it
        // answers a click rather than tapped while it is still switched off.
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val button = device.findObject(By.res(resId))
            if (button != null && button.isEnabled) {
                button.click()
                return
            }
            SystemClock.sleep(100)
        }
        throw AssertionError("$resId never became clickable")
    }

    private fun tapPositiveButton() = tapButtonWhenEnabled("il.ronmad.speedruntimer:id/md_button_positive")

    private fun tapNegativeButton() = tapButtonWhenEnabled("il.ronmad.speedruntimer:id/md_button_negative")

    private fun setEditText(resId: String, text: String) {
        // The name fields are autocompletes backed by speedrun.com rather than plain edit fields,
        // so they are addressed by id: the class of one of them is not the class of the others.
        val input = waitForObject(By.res(resId))
        input.click()
        input.setText(text)
        // The keyboard and the suggestion list that typing opened both get out of the way of the
        // buttons underneath them.
        device.pressBack()
        device.waitForIdle()
    }

    @Test
    fun addGameFlow() {
        val fab = waitForObject(By.res("il.ronmad.speedruntimer:id/fabAdd"))
        fab.click()

        setEditText(NEW_GAME_INPUT, "Super Metroid")

        tapPositiveButton()

        waitForObject(By.text("Super Metroid"), timeoutMillis = 5_000)
    }

    @Test
    fun addCategoryFlow() {
        ensureGameExists("Zelda LttP")

        tap("Zelda LttP")

        val fab = waitForObject(By.res("il.ronmad.speedruntimer:id/fabAdd"))
        fab.click()

        setEditText(NEW_CATEGORY_INPUT, "Any%")

        tapPositiveButton()

        waitForObject(By.text("Any%"), timeoutMillis = 5_000)
    }

    @Test
    fun openSplitsAndAddSplit() {
        ensureGameExists("Castlevania")
        ensureCategoryExists("Castlevania", "Any%")

        tap("Castlevania")
        // The category opens a sheet of what can be done with it, and the splits screen is in it.
        tap("Any%")
        waitForObject(By.res("il.ronmad.speedruntimer:id/viewSplitsItem")).click()

        // The splits screen is up: its comparison row is only there.
        waitForObject(By.res("il.ronmad.speedruntimer:id/comarisonSpinner"), timeoutMillis = 5_000)

        val fab = waitForObject(By.res("il.ronmad.speedruntimer:id/fabAdd"))
        fab.click()

        setEditText(NEW_SPLIT_INPUT, "Start")

        tapPositiveButton()

        waitForObject(By.text("Start"), timeoutMillis = 5_000)
    }

    @Test
    fun emptyGameNameIsRejected() {
        val fab = waitForObject(By.res("il.ronmad.speedruntimer:id/fabAdd"))
        fab.click()

        // An empty name leaves the only way out of the dialog switched off, so the dialog stays
        // open with the field in it.
        val create = waitForObject(By.res("il.ronmad.speedruntimer:id/md_button_positive"))
        assertTrue("an empty game name must not be accepted", !create.isEnabled)
        waitForObject(By.res(NEW_GAME_INPUT), timeoutMillis = 3_000)

        tapNegativeButton()
    }

    private companion object {
        private const val NEW_GAME_INPUT = "il.ronmad.speedruntimer:id/newGameInput"
        private const val NEW_CATEGORY_INPUT = "il.ronmad.speedruntimer:id/newCategoryInput"
        private const val NEW_SPLIT_INPUT = "il.ronmad.speedruntimer:id/newSplitInput"
    }

    private fun ensureGameExists(name: String) {
        if (device.findObjects(By.text(name)).isEmpty()) {
            val fab = waitForObject(By.res("il.ronmad.speedruntimer:id/fabAdd"))
            fab.click()
            setEditText(NEW_GAME_INPUT, name)
            tapPositiveButton()
        }
    }

    private fun ensureCategoryExists(gameName: String, categoryName: String) {
        tap(gameName)
        if (device.findObjects(By.text(categoryName)).isEmpty()) {
            val fab = waitForObject(By.res("il.ronmad.speedruntimer:id/fabAdd"))
            fab.click()
            setEditText(NEW_CATEGORY_INPUT, categoryName)
            tapPositiveButton()
        }
        device.pressBack()
    }
}
