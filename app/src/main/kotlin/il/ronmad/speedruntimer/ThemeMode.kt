package il.ronmad.speedruntimer

import android.content.Context
import android.content.SharedPreferences
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

/**
 * The app's own light/dark choice.
 *
 * AppCompat only picks up a new mode through [AppCompatDelegate.setDefaultNightMode], and it has to
 * be told before the first activity inflates, so it is applied from [MyApplication] rather than
 * from the preference screen that changes it.
 */
object ThemeMode {

    const val SYSTEM = "system"
    const val LIGHT = "light"
    const val DARK = "dark"

    /** Reads the stored choice and hands it to AppCompat, which recreates the open activities. */
    fun apply(context: Context) {
        AppCompatDelegate.setDefaultNightMode(nightModeOf(context, PreferenceManager.getDefaultSharedPreferences(context)))
    }

    fun nightModeOf(context: Context, prefs: SharedPreferences): Int =
        when (prefs.getString(context.getString(R.string.key_pref_theme), SYSTEM)) {
            LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
}
