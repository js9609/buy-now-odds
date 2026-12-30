package com.js9609.buynowodds

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.js9609.buynowodds.alerts.AlertNotifier
import com.js9609.buynowodds.alerts.AlertScheduler
import com.js9609.buynowodds.alerts.DailyAlertWorker
import com.js9609.buynowodds.data.AlertStore
import com.js9609.buynowodds.data.FilePriceCache
import com.js9609.buynowodds.data.GeminiSettingsStore
import com.js9609.buynowodds.data.PositionStore
import com.js9609.buynowodds.data.PriceRepository
import com.js9609.buynowodds.data.RecentSymbolsStore
import com.js9609.buynowodds.data.UserPrefsStore
import com.js9609.buynowodds.ui.BuyNowOddsApp
import com.js9609.buynowodds.ui.BuyNowOddsTheme
import com.js9609.buynowodds.ui.MainViewModel
import com.js9609.buynowodds.ui.Step
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AlertNotifier.ensureChannel(this)

        val repository = PriceRepository(
            cache = FilePriceCache(File(cacheDir, "price_cache")),
        )
        val recentStore = RecentSymbolsStore(File(filesDir, "recent_symbols.tsv"))
        val prefsStore = UserPrefsStore(File(filesDir, "user_prefs.tsv"))
        val alertStore = AlertStore(File(filesDir, DailyAlertWorker.ALERT_STORE_FILENAME))
        val positionStore = PositionStore(File(filesDir, DailyAlertWorker.POSITION_STORE_FILENAME))
        val geminiSettingsStore = GeminiSettingsStore(File(filesDir, "gemini_settings.json"))
        val alertScheduler = AlertScheduler.bridge(this)
        val factory = MainViewModel.Factory(
            repository = repository,
            recentStore = recentStore,
            prefsStore = prefsStore,
            alertStore = alertStore,
            positionStore = positionStore,
            geminiSettingsStore = geminiSettingsStore,
            alertScheduler = alertScheduler,
        )
        val openAlertsOnLaunch = intent?.getBooleanExtra(AlertNotifier.EXTRA_OPEN_ALERTS, false) == true
        val openPositionsOnLaunch = intent?.getBooleanExtra(AlertNotifier.EXTRA_OPEN_POSITIONS, false) == true

        setContent {
            BuyNowOddsTheme {
                val vm: MainViewModel = viewModel(factory = factory)
                val state by vm.state.collectAsStateWithLifecycle()

                LaunchedEffect(openAlertsOnLaunch, openPositionsOnLaunch) {
                    when {
                        openPositionsOnLaunch -> vm.openPositionsSheet()
                        openAlertsOnLaunch -> vm.openAlertsSheet()
                    }
                }

                BackHandler(
                    enabled = state.showSettingsSheet ||
                        state.showPositionsSheet ||
                        state.showAlertsSheet ||
                        state.showScreenerSheet ||
                        state.step != Step.SYMBOL,
                ) {
                    vm.navigateBack()
                }
                BuyNowOddsApp(state = state, vm = vm)
            }
        }
    }
}
