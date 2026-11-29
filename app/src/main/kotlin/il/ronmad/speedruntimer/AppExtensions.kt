package il.ronmad.speedruntimer

import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.ExpandableListView
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.preference.PreferenceManager
import com.google.gson.stream.JsonReader
import il.ronmad.speedruntimer.activities.MainActivity
import il.ronmad.speedruntimer.databinding.EditTimeLayoutBinding
import il.ronmad.speedruntimer.databinding.TimerOverlayBinding
import il.ronmad.speedruntimer.web.Failure
import il.ronmad.speedruntimer.web.Result
import il.ronmad.speedruntimer.web.Success
import kotlin.math.abs

fun EditText.isValidForGame(existingGameNames: Collection<String>): Boolean {
    return when {
        text.isNullOrBlank() -> {
            error = "Title must not be empty"
            requestFocus()
            false
        }
        existingGameNames.any { it.equals(text.toString(), ignoreCase = true) } -> {
            error = "This game already exists"
            requestFocus()
            false
        }
        else -> true
    }
}

fun EditText.isValidForCategory(existingCategoryNames: Collection<String>): Boolean =
        isValidForCategory(text.toString(), existingCategoryNames)

/**
 * The category being validated can differ from what the field holds, since its name is the
 * category joined with the variables picked alongside it.
 */
fun EditText.isValidForCategory(
    categoryName: String,
    existingCategoryNames: Collection<String>
): Boolean {
    return when {
        categoryName.isBlank() -> {
            error = "Category must not be empty"
            requestFocus()
            false
        }
        existingCategoryNames.any { it.equals(categoryName, ignoreCase = true) } -> {
            error = "This category already exists"
            requestFocus()
            false
        }
        else -> true
    }
}

fun EditText.isValidForSplit(existingSplitNames: Collection<String>): Boolean {
    return when {
        text.isNullOrBlank() -> {
            error = "Split name must not be empty"
            requestFocus()
            false
        }
        existingSplitNames.any { it.equals(text.toString(), ignoreCase = true) } -> {
            error = "This split already exists"
            requestFocus()
            false
        }
        else -> true
    }
}

inline fun EditText.onTextChanged(crossinline listener: (CharSequence?) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun afterTextChanged(s: Editable?) {
        }

        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
        }

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            listener(s)
        }
    })
}

fun Long.getTimeUnits(twoDecimalPlaces: Boolean = false): IntArray {
    val time = abs(this)
    val hours = time.toInt() / (1000 * 3600)
    var remaining = (time % (3600 * 1000)).toInt()
    val minutes = remaining / (60 * 1000)
    remaining %= (60 * 1000)
    val seconds = remaining / 1000
    val millis = if (twoDecimalPlaces) ((remaining % 1000) / 10) else (remaining % 1000)
    return intArrayOf(hours, minutes, seconds, millis)
}

fun Long.getFormattedTime(
    withMillis: Boolean = true,
    forceMinutes: Boolean = false,
    plusSign: Boolean = false,
    dashIfZero: Boolean = false
): String {
    if (dashIfZero && this == 0L) return "-"
    val (hours, minutes, seconds, millis) = getTimeUnits(true)
    val formattedTime = when {
        hours > 0 -> "%d:%02d:%02d".format(hours, minutes, seconds)
        minutes > 0 || forceMinutes -> "%d:%02d".format(minutes, seconds)
        else -> "%d".format(seconds)
    } + if (withMillis) ".%02d".format(millis) else ""
    return when {
        this < 0 -> "-$formattedTime"
        plusSign -> "+$formattedTime"
        else -> formattedTime
    }
}

fun EditTimeLayoutBinding.setEditTextsFromTime(time: Long) {
    val (hours, minutes, seconds, millis) = time.getTimeUnits()
    this.hours.setText(if (hours > 0) hours.toString() else "")
    this.minutes.setText(if (minutes > 0) minutes.toString() else "")
    this.seconds.setText(if (seconds > 0) seconds.toString() else "")
    this.milliseconds.setText(if (millis > 0) millis.toString() else "")
}

fun EditTimeLayoutBinding.getTimeFromEditTexts(): Long {
    val hoursStr = this.hours.text.toString()
    val minutesStr = this.minutes.text.toString()
    val secondsStr = this.seconds.text.toString()
    val millisStr = this.milliseconds.text.toString()
    val hours = if (hoursStr.isNotEmpty()) hoursStr.toInt() else 0
    val minutes = if (minutesStr.isNotEmpty()) minutesStr.toInt() else 0
    val seconds = if (secondsStr.isNotEmpty()) secondsStr.toInt() else 0
    val millis = if (millisStr.isNotEmpty()) millisStr.toInt() else 0
    return (1000 * 60 * 60 * hours + 1000 * 60 * minutes + 1000 * seconds + millis).toLong()
}

fun Int.toOrdinal(): String {
    val suffix = when {
        this in 10..19 -> "th"
        this % 10 == 1 -> "st"
        this % 10 == 2 -> "nd"
        this % 10 == 3 -> "rd"
        else -> "th"
    }
    return "$this$suffix"
}

val Context?.app
    get() = this?.applicationContext as? MyApplication

fun Context.getColorCpt(color: Int) = ContextCompat.getColor(this, color)

/** Resolves a theme attribute such as `android.R.attr.textColorSecondary` to a colour int. */
fun Context.getThemedColor(attr: Int): Int {
    val typedValue = TypedValue()
    theme.resolveAttribute(attr, typedValue, true)
    // A colour attribute is often a ColorStateList reference rather than a literal. Handing the
    // reference straight to setTextColor paints the text in whatever that number happens to be,
    // which in the dark scheme is not the colour the theme resolved to at all.
    return if (typedValue.resourceId != 0) {
        ContextCompat.getColor(this, typedValue.resourceId)
    } else {
        typedValue.data
    }
}

fun Context.pixelToDp(pixels: Float): Int {
    val scale = resources.displayMetrics.density
    return (pixels * scale + 0.5f).toInt()
}

/**
 * Pads a view's bottom by the navigation bar inset, so the last rows of a list can be scrolled
 * clear of the system bar instead of resting underneath it. Android 15+ draws every window edge
 * to edge, so a screen that only pads its app bar leaves its bottom content hidden.
 */
fun View.padBottomForNavigationBar() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { target, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        target.updatePadding(bottom = bars.bottom)
        insets
    }
}

fun Context.startTimerService(gameName: String, categoryName: String) {
    val serviceIntent = Intent(this, TimerService::class.java).also {
        it.putExtra(getString(R.string.extra_game), gameName)
        it.putExtra(getString(R.string.extra_category), categoryName)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        startForegroundService(serviceIntent)
    } else {
        startService(serviceIntent)
    }
}

fun Context.minimizeApp() {
    val homeIntent = Intent(Intent.ACTION_MAIN).also {
        it.addCategory(Intent.CATEGORY_HOME)
        it.flags = Intent.FLAG_ACTIVITY_NEW_TASK
    }
    startActivity(homeIntent)
}

fun Context.showToast(text: String, length: Int = Toast.LENGTH_SHORT) {
    Toast.makeText(this, text, length).show()
}

fun MainActivity.getComparison() = getComparison(this)

fun TimerService.getComparison() = getComparison(this)

private fun getComparison(context: Context): Comparison {
    val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    return when (prefs.getString(context.getString(R.string.key_pref_compare_against), "0")) {
        // Personal Best
        "0" -> Comparison.PERSONAL_BEST
        // Best Segments
        "1" -> Comparison.BEST_SEGMENTS
        else -> Comparison.PERSONAL_BEST
    }
}

/**
 * Convenience method for reading a Json Object from which only one field is needed.
 * @throws IllegalArgumentException if the object does not contain property [name]
 */
inline fun <reified T> JsonReader.readSingleObjectValue(name: String): T {
    var value: T? = null
    beginObject()
    while (hasNext()) {
        when (nextName()) {
            name -> value = nextValue()
            else -> skipValue()
        }
    }
    endObject()
    return value ?: throw IllegalArgumentException("Property $name not found in object")
}

/**
 * @throws IllegalArgumentException if the passed type is not supported by a next*() method
 */
inline fun <reified T> JsonReader.nextValue(): T {
    return when (T::class) {
        String::class -> nextString() as T
        Boolean::class -> nextBoolean() as T
        Unit::class -> nextNull() as T
        Double::class -> nextDouble() as T
        Long::class -> nextLong() as T
        Int::class -> nextInt() as T
        else -> throw IllegalArgumentException("Invalid type")
    }
}

fun ExpandableListView.getExpandedGroupPositions(): List<Int> =
    (0 until count).filter { isGroupExpanded(it) }

/**
 * Wraps the receiver in a Success if not null, or Failure otherwise
 */
fun <T> T?.toResult(): Result<T> = this?.let { Success(it) } ?: Failure()

val TimerOverlayBinding.chronoViewSet: Set<TextView>
    get() {
        return setOf(
            chronoMinus,
            chronoHr2,
            chronoHr1,
            chronoHrMinColon,
            chronoMin2,
            chronoMin1,
            chronoMinSecColon,
            chronoSec2,
            chronoSec1,
            chronoDot,
            chronoMilli2,
            chronoMilli1
        )
    }
