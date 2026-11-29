package il.ronmad.speedruntimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The chronometer's digit fields are plain views whose visibility is decided from the elapsed
 * time and the user's preferences, which is pure logic that has to hold with or without a view
 * tree around it.
 */
class ChronometerTests {

    @Test
    fun millisAreHiddenWhenThePreferenceIsOffRightAfterAReset() {
        // A reset puts the timer back at zero, and a run that never started has no reason to
        // show tenths the user asked not to see.
        val visibility = chronoDigitVisibility(timeElapsed = 0L, showMillis = false, alwaysMinutes = true)

        assertFalse(visibility.milli2)
        assertFalse(visibility.milli1)
        assertFalse(visibility.dot)
        assertTrue(visibility.sec1)
    }

    @Test
    fun millisAreHiddenWhenThePreferenceIsOffWhileRunning() {
        val visibility = chronoDigitVisibility(timeElapsed = 3_190L, showMillis = false, alwaysMinutes = true)

        assertFalse(visibility.milli2)
        assertFalse(visibility.milli1)
        assertFalse(visibility.dot)
    }

    @Test
    fun millisAreShownWhenThePreferenceIsOn() {
        val visibility = chronoDigitVisibility(timeElapsed = 3_190L, showMillis = true, alwaysMinutes = true)

        assertTrue(visibility.milli2)
        assertTrue(visibility.milli1)
        assertTrue(visibility.dot)
    }

    @Test
    fun secondsShowTheirTensDigitOnlyWhenThereAreTensToShow() {
        val nineSeconds = chronoDigitVisibility(9_000L, showMillis = true, alwaysMinutes = false)

        assertTrue(nineSeconds.sec1)
        assertFalse(nineSeconds.sec2)
    }

    @Test
    fun minutesAndTheirColonFollowTheAlwaysMinutesPreferenceUnderAMinute() {
        val underAMinute = 9_000L

        val withoutMinutes = chronoDigitVisibility(underAMinute, showMillis = true, alwaysMinutes = false)
        assertFalse(withoutMinutes.min1)
        assertFalse(withoutMinutes.minSecColon)

        val withMinutes = chronoDigitVisibility(underAMinute, showMillis = true, alwaysMinutes = true)
        assertTrue(withMinutes.min1)
        assertTrue(withMinutes.minSecColon)
    }

    @Test
    fun hoursAppearOnceAnHourIsReached() {
        val overAnHour = 3_600_000L + 60_000L + 5_000L

        val visibility = chronoDigitVisibility(overAnHour, showMillis = true, alwaysMinutes = true)

        assertTrue(visibility.hr1)
        assertTrue(visibility.hrMinColon)
        assertTrue(visibility.min1)
        assertTrue(visibility.sec2)
        // A single-digit hour leaves the tens of hours out.
        assertFalse(visibility.hr2)
    }

    @Test
    fun negativeTimeShowsTheMinusSign() {
        val visibility = chronoDigitVisibility(-2_000L, showMillis = false, alwaysMinutes = true)

        assertTrue(visibility.minus)
        assertTrue(visibility.sec1)
        assertFalse(visibility.milli1)
    }
}

/** Pure half of [TimerService]'s split walk, so it can be tested off-device. */
class SplitWalkTests {

    @Test
    fun aReachedSplitMovesToTheNextOne() {
        assertEquals(1, nextSplitIndex(current = 0, lastIndex = 1))
    }

    @Test
    fun theLastSplitEndsTheRun() {
        assertEquals(null, nextSplitIndex(current = 1, lastIndex = 1))
    }

    @Test
    fun aLoneSplitIsAlsoTheLastOne() {
        assertEquals(null, nextSplitIndex(current = 0, lastIndex = 0))
    }
}