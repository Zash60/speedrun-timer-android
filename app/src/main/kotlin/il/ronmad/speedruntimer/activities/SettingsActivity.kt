package il.ronmad.speedruntimer.activities

import android.os.Bundle
import android.view.View
import il.ronmad.speedruntimer.BaseActivity
import il.ronmad.speedruntimer.R
import il.ronmad.speedruntimer.padBottomForNavigationBar
import il.ronmad.speedruntimer.fragments.SettingsFragment

class SettingsActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        applyTopInsets(findViewById(R.id.appBarLayout))
        // The app bar covers the status bar; the list has to keep clear of the navigation bar
        // itself, or its last row - the save-times switch - sits underneath it.
        findViewById<View>(R.id.settings_container).padBottomForNavigationBar()
        setSupportActionBar(findViewById(R.id.toolbar))
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportFragmentManager.beginTransaction()
            .replace(R.id.settings_container, SettingsFragment())
            .commit()
    }
}
