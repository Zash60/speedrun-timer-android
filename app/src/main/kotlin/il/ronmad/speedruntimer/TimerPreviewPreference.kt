package il.ronmad.speedruntimer

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceViewHolder
import kotlinx.coroutines.launch

/**
 * A live sample of the timer, drawn with the colours the rows below are editing.
 *
 * Without it the colour rows ask the user to hold six values in their head and find out whether a
 * combination works only by starting a run. It binds its own views through [onBindViewHolder]
 * rather than hunting for them in the list, so it also works when it scrolls into view long after
 * the screen was opened.
 */
class TimerPreviewPreference @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : Preference(context, attrs, defStyleAttr) {

    private var frame: View? = null
    private var time: TextView? = null
    private var ahead: TextView? = null
    private var behind: TextView? = null

    init {
        layoutResource = R.layout.pref_timer_colors_preview
        isSelectable = false
        isPersistent = false
        isIconSpaceReserved = false
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val item = holder.itemView
        val previewFrame: View? = item.findViewById(R.id.previewTimerFrame)
        // Built here rather than tinted from the XML shape: a plain GradientDrawable takes
        // setColor deterministically, where tinting the inflated one did not show through.
        previewFrame?.background = GradientDrawable().apply {
            cornerRadius = previewFrame.resources.getDimension(R.dimen.timer_corner_radius)
        }
        frame = previewFrame
        time = item.findViewById(R.id.previewTime)
        ahead = item.findViewById(R.id.previewAhead)
        behind = item.findViewById(R.id.previewBehind)
        refresh(context)
    }

    /** Re-reads every preference the sample draws from. Safe to call before the row is bound. */
    fun refresh(context: Context) {
        val frame = frame ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)

        (frame.background as? GradientDrawable)
            ?.setColor(prefs.timerColor(context, R.string.key_pref_color_background))
        time?.setTextColor(prefs.timerColor(context, R.string.key_pref_color_neutral))
        ahead?.setTextColor(prefs.timerColor(context, R.string.key_pref_color_ahead))
        behind?.setTextColor(prefs.timerColor(context, R.string.key_pref_color_behind))
        applyFont(context)

        // The real overlay renders a fifth smaller than the configured size.
        val size = prefs.getString(context.getString(R.string.key_pref_timer_size), "32")!!.toFloat()
        time?.textSize = size * PREVIEW_SIZE_SCALE
        time?.text = SAMPLE_TIME.getFormattedTime(
            withMillis = prefs.getBoolean(context.getString(R.string.key_pref_timer_show_millis), true),
            forceMinutes = prefs.getBoolean(context.getString(R.string.key_pref_timer_always_minutes), true)
        )

        val showDelta = prefs.getBoolean(context.getString(R.string.key_pref_timer_show_delta), true)
        ahead?.visibility = if (showDelta) View.VISIBLE else View.GONE
        behind?.visibility = if (showDelta) View.VISIBLE else View.GONE
    }

    override fun onClick() = Unit

    /**
     * Draws the sample with the font that is actually in use. The tag keeps a typeface read for a
     * font that has since been replaced from landing on the row, the same way a split's picture
     * does.
     */
    private fun applyFont(context: Context) {
        val time = time ?: return
        val path = TimerFonts.chosenPath(context)
        time.tag = path

        val cached = path?.let { TimerFonts.cachedTypeface(it) }
        if (cached != null) {
            time.typeface = cached
            return
        }
        // The bundled font is read out of the app's assets, which is cheap enough to do here.
        if (path == null) {
            time.typeface = TimerFonts.bundled(context)
            return
        }

        // A row is bound before it is on screen, so the read waits for the view to attach — the
        // typeface itself has no business being parsed on the main thread.
        time.post {
            val scope = time.findViewTreeLifecycleOwner()?.lifecycleScope
            if (scope == null) {
                time.typeface = TimerFonts.typeface(time.context)
            } else {
                scope.launch {
                    val typeface = TimerFonts.typefaceAt(path)
                    if (typeface != null && time.tag == path) time.typeface = typeface
                }
            }
        }
    }

    private fun android.content.SharedPreferences.timerColor(context: Context, keyRes: Int): Int {
        val default = TIMER_COLOR_DEFAULTS[keyRes] ?: R.color.colorTimerNeutralDefault
        return getInt(context.getString(keyRes), context.getColorCpt(default))
    }

    companion object {

        private const val PREVIEW_SIZE_SCALE = 0.8f

        /** An arbitrary mid-run moment: far enough in to show minutes, and past a minute. */
        private val SAMPLE_TIME = 754_560L

        private val TIMER_COLOR_DEFAULTS = mapOf(
            R.string.key_pref_color_background to R.color.colorTimerBackgroundDefault,
            R.string.key_pref_color_neutral to R.color.colorTimerNeutralDefault,
            R.string.key_pref_color_ahead to R.color.colorTimerAheadDefault,
            R.string.key_pref_color_behind to R.color.colorTimerBehindDefault
        )

        fun reactedTo(context: Context, key: String?): Boolean = key == null ||
                key in REACTED_TO_KEYS.mapNotNull { context.getString(it) }

        private val REACTED_TO_KEYS = TIMER_COLOR_DEFAULTS.keys + setOf(
            R.string.key_pref_timer_show_millis,
            R.string.key_pref_timer_always_minutes,
            R.string.key_pref_timer_show_delta,
            R.string.key_pref_timer_size,
            R.string.key_pref_timer_font
        )
    }
}
