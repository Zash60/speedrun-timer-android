package il.ronmad.speedruntimer.fragments

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.list.listItems
import il.ronmad.speedruntimer.CountdownPreference
import il.ronmad.speedruntimer.R
import il.ronmad.speedruntimer.TAG_COUNTDOWN_PREFERENCE_FRAGMENT
import il.ronmad.speedruntimer.ThemeMode
import il.ronmad.speedruntimer.TimerFonts
import il.ronmad.speedruntimer.TimerPreviewPreference
import il.ronmad.speedruntimer.showToast
import kotlinx.coroutines.launch

class SettingsFragment : PreferenceFragmentCompat(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    /**
     * A font has no MIME type the system can count on — file managers report one as anything from
     * `font/ttf` to `application/octet-stream` — so every type a font can turn up as is offered,
     * or the file is unreachable to begin with.
     */
    private val pickTimerFont =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(::storeTimerFont)
        }

    private val timerPreview: TimerPreviewPreference?
        get() = findPreference(getString(R.string.key_pref_timer_colors_preview))

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.settings_preferences, rootKey)

        for (listPreferenceKey in arrayOf(
            getString(R.string.key_pref_compare_against),
            getString(R.string.key_pref_timer_size)
        )) {
            findPreference<ListPreference>(listPreferenceKey)?.summaryProvider =
                ListPreference.SimpleSummaryProvider.getInstance()
        }

        findPreference<ListPreference>(getString(R.string.key_pref_theme))
            ?.summaryProvider = Preference.SummaryProvider { preference: ListPreference ->
                preference.context.getString(
                    when (preference.value) {
                        ThemeMode.LIGHT -> R.string.pref_theme_summary_light
                        ThemeMode.DARK -> R.string.pref_theme_summary_dark
                        else -> R.string.pref_theme_summary_system
                    }
                )
            }

        findPreference<SwitchPreferenceCompat>(getString(R.string.key_pref_timer_always_minutes))
            ?.summaryProvider = Preference.SummaryProvider { preference: SwitchPreferenceCompat ->
                preference.context.getString(
                    if (preference.isChecked)
                        R.string.pref_always_show_minutes_summary_true
                    else
                        R.string.pref_always_show_minutes_summary_false
                )
            }

        findPreference<SwitchPreferenceCompat>(getString(R.string.key_pref_save_time_data))
            ?.summaryProvider = Preference.SummaryProvider { preference: SwitchPreferenceCompat ->
                preference.context.getString(
                    if (preference.isChecked)
                        R.string.pref_save_time_data_summary_true
                    else
                        R.string.pref_save_time_data_summary_false
                )
            }

        findPreference<Preference>(getString(R.string.key_pref_timer_font))?.apply {
            // The row is not persistent itself: the font lives in a file, and what is stored is
            // the path to it, which [TimerFonts] is what reads.
            summary = timerFontSummary(requireContext())
            setOnPreferenceClickListener {
                showTimerFontDialog()
                true
            }
        }
    }

    private fun timerFontSummary(context: Context): CharSequence =
        if (TimerFonts.chosenPath(context) == null) {
            getString(R.string.pref_timer_font_summary_default, TimerFonts.BUNDLED_NAME)
        } else {
            getString(R.string.pref_timer_font_summary_chosen, TimerFonts.name(context))
        }

    /**
     * Where the font comes from is the only thing to decide here, so it is asked for once — the
     * bundled one is only worth offering back when it isn't already in use.
     */
    private fun showTimerFontDialog() {
        val activity = activity ?: return
        val items = listOf(activity.getString(R.string.pref_timer_font_dialog_choose)) +
                if (TimerFonts.chosenPath(activity) == null) {
                    emptyList()
                } else {
                    listOf(activity.getString(R.string.pref_timer_font_dialog_bundled))
                }

        MaterialDialog(activity).show {
            title(R.string.pref_timer_font_title)
            listItems(items = items) { _, which, _ ->
                if (which == 0) pickTimerFont.launch(FONT_MIME_TYPES) else useBundledFont()
            }
        }
    }

    private fun storeTimerFont(uri: Uri) {
        lifecycleScope.launch {
            val context = context ?: return@launch
            val previous = TimerFonts.chosenPath(context)
            val stored = TimerFonts.store(context, uri)
            if (stored == null) {
                context.showToast(getString(R.string.pref_timer_font_error))
                return@launch
            }
            applyTimerFont(stored)
            if (previous != stored) TimerFonts.delete(previous)
        }
    }

    private fun useBundledFont() {
        val previous = TimerFonts.chosenPath(requireContext())
        applyTimerFont(null)
        TimerFonts.delete(previous)
    }

    private fun applyTimerFont(path: String?) {
        val key = getString(R.string.key_pref_timer_font)
        preferenceManager.sharedPreferences?.edit {
            if (path == null) remove(key) else putString(key, path)
        }
        findPreference<Preference>(key)?.summary = timerFontSummary(requireContext())
        timerPreview?.refresh(requireContext())
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (parentFragmentManager.findFragmentByTag(TAG_COUNTDOWN_PREFERENCE_FRAGMENT) != null) {
            return
        }

        if (preference is CountdownPreference) {
            val fragment = CountdownPreferenceDialogFragment.newInstance(preference.key, this)
            fragment.show(parentFragmentManager, TAG_COUNTDOWN_PREFERENCE_FRAGMENT)
        } else {
            super.onDisplayPreferenceDialog(preference)
        }
    }

    override fun onResume() {
        super.onResume()
        preferenceManager.sharedPreferences?.registerOnSharedPreferenceChangeListener(this)
        timerPreview?.refresh(requireContext())
    }

    override fun onPause() {
        preferenceManager.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(this)
        super.onPause()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        val context = context ?: return
        if (key == getString(R.string.key_pref_theme)) applyThemeWhenDialogIsGone()
        if (TimerPreviewPreference.reactedTo(context, key)) timerPreview?.refresh(context)
    }

    /**
     * Applying the mode recreates the activity, and that has to wait until the list dialog the
     * choice was made in has finished dismissing. Recreating underneath it restores the dialog
     * before its parent, which fails to find it and takes the process down with "Target fragment
     * must implement TargetFragment interface".
     *
     * It used to be done from the activity's onResume instead, but picking from a preference
     * dialog never pauses the activity, so onResume never came and the choice only took effect
     * once the user left the screen and came back.
     */
    private fun applyThemeWhenDialogIsGone() {
        val host = view ?: return
        host.post { activity?.let { ThemeMode.apply(it) } }
    }

    private companion object {
        val FONT_MIME_TYPES = arrayOf(
            "font/ttf",
            "font/otf",
            "application/x-font-ttf",
            "application/x-font-otf",
            "application/font-sfnt",
            "application/octet-stream"
        )
    }
}
