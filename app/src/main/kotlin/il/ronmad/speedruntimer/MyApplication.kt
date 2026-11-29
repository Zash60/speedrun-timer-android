package il.ronmad.speedruntimer

import android.app.Application
import il.ronmad.speedruntimer.data.GameRepository
import il.ronmad.speedruntimer.data.LegacyDataImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MyApplication : Application() {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        // Before anything inflates, so the very first activity is already in the chosen scheme.
        ThemeMode.apply(this)
        GameRepository.initialize(this)
        applicationScope.launch {
            LegacyDataImporter.importIfNeeded(this@MyApplication)
        }
    }
}