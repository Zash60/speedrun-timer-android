package il.ronmad.speedruntimer.activities

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.google.android.material.snackbar.Snackbar
import il.ronmad.speedruntimer.*
import il.ronmad.speedruntimer.data.GameRepository
import il.ronmad.speedruntimer.databinding.ActivityMainBinding
import il.ronmad.speedruntimer.fragments.CategoryListFragment
import il.ronmad.speedruntimer.fragments.GamesListFragment
import il.ronmad.speedruntimer.fragments.SplitsFragment
import il.ronmad.speedruntimer.lss.LiveSplitFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class MainActivity : BaseActivity() {

    internal lateinit var viewBinding: ActivityMainBinding

    private lateinit var sharedPrefs: SharedPreferences
    private lateinit var existingGameNames: Set<String>

    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * Splits files don't have a MIME type of their own, so every type a file manager might report
     * one as has to be offered for the file to be reachable at all.
     */
    private val importLivesplitFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { importLivesplit(it) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewBinding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(viewBinding.root)

        setSupportActionBar(viewBinding.toolbar)
        viewBinding.appBarLayout.elevation = pixelToDp(4f).toFloat()

        applyWindowInsets()
        requestNotificationPermissionIfNeeded()

        sharedPrefs = PreferenceManager.getDefaultSharedPreferences(this)
        existingGameNames = emptySet()

        setupSnackbars()

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, GamesListFragment(), TAG_GAMES_LIST_FRAGMENT)
                .commit()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val granted = ContextCompat.checkSelfPermission(this, permission) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) requestNotificationPermission.launch(permission)
    }

    private fun applyWindowInsets() {
        val fabMargin = resources.getDimensionPixelSize(R.dimen.fab_margin)
        ViewCompat.setOnApplyWindowInsetsListener(viewBinding.mainLayout) { _, insets ->
            val systemBars = systemBarInsets(insets)
            viewBinding.appBarLayout.updatePadding(top = systemBars.top)
            viewBinding.fabAdd.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = systemBars.bottom + fabMargin
                marginEnd = systemBars.right + fabMargin
            }
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        if (TimerService.IS_ACTIVE) {
            Dialogs.showCloseTimerOnResumeDialog(this) {
                // Addressing our own package keeps the delivery working with the
                // RECEIVER_NOT_EXPORTED receiver registered by TimerService.
                val closeTimerIntent = Intent(getString(R.string.action_close_timer))
                    .setPackage(packageName)
                    .putExtra(getString(R.string.extra_close_timer_from_onresume), true)
                sendBroadcast(closeTimerIntent)
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_activity_actions, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.menu_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.menu_import_livesplit -> {
                importLivesplitFile.launch(LIVESPIT_FILE_TYPES)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun setupSnackbars() {
        lifecycleScope.launch {
            existingGameNames = GameRepository.getAllGames().map { it.name.lowercase() }.toSet()
        }
    }

    /**
     * The import can be started from any screen, so the list the user is looking at is the one
     * that has to be refreshed — not just the games list. Fragments on the back stack have no
     * view to update and re-query on their own when they come back.
     */
    private fun refreshVisibleList() {
        supportFragmentManager.fragments.forEach { fragment ->
            if (fragment.view == null) return@forEach
            when (fragment) {
                is GamesListFragment -> fragment.refreshList()
                is CategoryListFragment -> fragment.refreshList()
                is SplitsFragment -> fragment.refresh()
            }
        }
    }

    private fun importLivesplit(uri: Uri) {
        lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val xml = contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: throw IOException("Couldn't open that file")
                    LiveSplitFile.parse(xml)
                }
            }

            imported.onSuccess { run ->
                val category = runCatching { GameRepository.importLssRun(run) }
                    .getOrNull()
                    ?.let { GameRepository.getCategoryById(it) }
                if (category == null) {
                    showToast(getString(R.string.toast_import_failed))
                    return@onSuccess
                }
                existingGameNames = existingGameNames + run.gameName.lowercase()
                refreshVisibleList()
                Snackbar.make(
                    viewBinding.root,
                    getString(R.string.toast_import_done, category.gameName, category.name),
                    Snackbar.LENGTH_LONG
                ).show()
            }.onFailure {
                showToast(getString(R.string.toast_import_failed))
            }
        }
    }

    companion object {

        private val LIVESPIT_FILE_TYPES = arrayOf(
            "application/xml",
            "text/xml",
            "application/octet-stream",
            "*/*"
        )
    }
}