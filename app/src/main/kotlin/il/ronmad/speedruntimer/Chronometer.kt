package il.ronmad.speedruntimer

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.view.View
import il.ronmad.speedruntimer.databinding.TimerOverlayBinding
import java.lang.ref.WeakReference

/**
 * Everything the chronometer draws with, collected from the preferences once at creation.
 *
 * The appearance used to live in the companion object, shared by every instance. It only ever
 * worked because a single timer is active at a time; owning it per instance is what keeps a
 * second timer from silently inheriting the first one's colours and flags.
 */
internal data class ChronometerConfig(
    val colorNeutral: Int,
    val colorAhead: Int,
    val colorBehind: Int,
    val colorPB: Int,
    val colorBestSegment: Int,
    val countdown: Long,
    val showMillis: Boolean,
    val alwaysMinutes: Boolean
)

/**
 * Which of the chronometer's digit fields are shown for [timeElapsed] under the given
 * preferences. Fields left out are hidden. Pure, so the rules — including the preferences the
 * user turned off — can be tested without a view tree.
 */
internal data class ChronoDigitVisibility(
    val minus: Boolean = false,
    val hr2: Boolean = false,
    val hr1: Boolean = false,
    val hrMinColon: Boolean = false,
    val min2: Boolean = false,
    val min1: Boolean = false,
    val minSecColon: Boolean = false,
    val sec2: Boolean = false,
    val sec1: Boolean = true,
    val milli2: Boolean = false,
    val milli1: Boolean = false,
    val dot: Boolean = false
)

internal fun chronoDigitVisibility(
    timeElapsed: Long,
    showMillis: Boolean,
    alwaysMinutes: Boolean
): ChronoDigitVisibility {
    val (hours, minutes, seconds, _) = timeElapsed.getTimeUnits(true)
    val millis = showMillis
    return when {
        hours > 0 -> ChronoDigitVisibility(
            minus = timeElapsed < 0,
            hr2 = hours / 10 > 0,
            hr1 = true,
            hrMinColon = true,
            min2 = true,
            min1 = true,
            minSecColon = true,
            sec2 = true,
            sec1 = true,
            milli2 = millis,
            milli1 = millis,
            dot = millis
        )
        minutes > 0 -> ChronoDigitVisibility(
            minus = timeElapsed < 0,
            min2 = minutes / 10 > 0,
            min1 = true,
            minSecColon = true,
            sec2 = true,
            sec1 = true,
            milli2 = millis,
            milli1 = millis,
            dot = millis
        )
        else -> ChronoDigitVisibility(
            minus = timeElapsed < 0,
            min1 = alwaysMinutes,
            minSecColon = alwaysMinutes,
            sec2 = alwaysMinutes || seconds / 10 > 0,
            sec1 = true,
            milli2 = millis,
            milli1 = millis,
            dot = millis
        )
    }
}

internal class Chronometer(
    private val binding: TimerOverlayBinding,
    private val config: ChronometerConfig
) {

    private var base = 0L

    internal var timeElapsed: Long = 0
        private set

    internal var started = false
    internal var running = false

    private var timerColor = config.colorNeutral
        set(value) {
            if (value == field) return
            binding.chronoViewSet.forEach { it.setTextColor(value) }
            field = value
        }

    internal val colorNeutral get() = config.colorNeutral
    internal val colorAhead get() = config.colorAhead
    internal val colorBehind get() = config.colorBehind
    internal val colorPB get() = config.colorPB
    internal val colorBestSegment get() = config.colorBestSegment

    internal var compareAgainst = 0L
    private val chronoHandler: Handler

    init {
        binding.chronoViewSet.forEach { it.setTextColor(config.colorNeutral) }
        chronoHandler = ChronoHandler(this)
        init()
    }

    private fun init() {
        started = false
        timeElapsed = -config.countdown
        compareAgainst = 0L
        updateTime()
        updateVisibility()
        timerColor = config.colorNeutral
    }

    internal fun start() {
        started = true
        running = true
        base = SystemClock.elapsedRealtime() - timeElapsed
        updateRunning()
    }

    internal fun stop() {
        running = false
        updateRunning()
        // Only a time that beat the one it was run against is a personal best. A run whose last
        // split has no comparison time has nothing to beat, so it keeps its current colour instead
        // of painting itself as a personal best it is nowhere near.
        if (timeElapsed > 0 && compareAgainst != 0L && timeElapsed < compareAgainst) {
            timerColor = config.colorPB
        }
    }

    internal fun reset() {
        stop()
        init()
    }

    private fun update() {
        timeElapsed = SystemClock.elapsedRealtime() - base
        updateTime()
        updateVisibility()
        updateColor()
    }

    private fun updateTime() {
        val (hours, minutes, seconds, millis) = timeElapsed.getTimeUnits(true)
        binding.apply {
            chronoHr2.text = (hours / 10).toString()
            chronoHr1.text = (hours % 10).toString()
            chronoMin2.text = (minutes / 10).toString()
            chronoMin1.text = (minutes % 10).toString()
            chronoSec2.text = (seconds / 10).toString()
            chronoSec1.text = (seconds % 10).toString()
            chronoMilli2.text = (millis / 10).toString()
            chronoMilli1.text = (millis % 10).toString()
        }
    }

    private fun updateVisibility() {
        val visibility = chronoDigitVisibility(
            timeElapsed = timeElapsed,
            showMillis = config.showMillis,
            alwaysMinutes = config.alwaysMinutes
        )
        binding.apply {
            // The milliseconds are decided here rather than once at construction, so a reset
            // puts them back the way the preference asks for instead of leaving the views that
            // were hidden at creation visible after it.
            chronoMinus.goneUnless(visibility.minus)
            chronoHr2.goneUnless(visibility.hr2)
            chronoHr1.goneUnless(visibility.hr1)
            chronoHrMinColon.goneUnless(visibility.hrMinColon)
            chronoMin2.goneUnless(visibility.min2)
            chronoMin1.goneUnless(visibility.min1)
            chronoMinSecColon.goneUnless(visibility.minSecColon)
            chronoSec2.goneUnless(visibility.sec2)
            chronoSec1.goneUnless(visibility.sec1)
            chronoMilli2.goneUnless(visibility.milli2)
            chronoMilli1.goneUnless(visibility.milli1)
            chronoDot.goneUnless(visibility.dot)
        }
    }

    private fun updateColor() {
        if (compareAgainst == 0L || timeElapsed < 0) {
            timerColor = config.colorNeutral
            return
        }
        timerColor = if (timeElapsed < compareAgainst) config.colorAhead else config.colorBehind
    }

    private fun updateRunning() {
        if (running) {
            update()
            chronoHandler.sendMessageDelayed(Message.obtain(chronoHandler, TICK_WHAT), 15)
        } else {
            chronoHandler.removeMessages(TICK_WHAT)
        }
    }

    private class ChronoHandler(instance: Chronometer) :
        Handler(Looper.myLooper() ?: Looper.getMainLooper()) {

        private val instance: WeakReference<Chronometer> = WeakReference(instance)

        override fun handleMessage(m: Message) {
            instance.get()?.let { chronometer ->
                if (chronometer.running) {
                    chronometer.update()
                    sendMessageDelayed(Message.obtain(this, TICK_WHAT), 15)
                }
            }
        }
    }

    companion object {
        const val TICK_WHAT = 2
    }
}

private fun View.goneUnless(shown: Boolean) {
    visibility = if (shown) View.VISIBLE else View.GONE
}