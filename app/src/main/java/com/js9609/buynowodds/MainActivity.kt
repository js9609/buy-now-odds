package com.js9609.buynowodds

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.js9609.buynowodds.data.FilePriceCache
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

        val repository = PriceRepository(
            cache = FilePriceCache(File(cacheDir, "price_cache")),
        )
        val recentStore = RecentSymbolsStore(File(filesDir, "recent_symbols.tsv"))
        val prefsStore = UserPrefsStore(File(filesDir, "user_prefs.tsv"))
        val factory = MainViewModel.Factory(repository, recentStore, prefsStore)

        setContent {
            BuyNowOddsTheme {
                val vm: MainViewModel = viewModel(factory = factory)
                val state by vm.state.collectAsStateWithLifecycle()

                BackHandler(enabled = state.step != Step.SYMBOL) {
                    vm.navigateBack()
                }
                BuyNowOddsApp(state = state, vm = vm)
            }
        }
    }
}
