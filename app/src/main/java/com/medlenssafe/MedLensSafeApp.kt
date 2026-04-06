package com.medlenssafe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.medlenssafe.ui.HistoryScreen
import com.medlenssafe.ui.IntroScreen
import com.medlenssafe.ui.ScannerScreen
import com.medlenssafe.viewmodel.ScannerViewModel

private object Destinations {
    const val INTRO = "intro"
    const val SCANNER = "scanner"
    const val HISTORY = "history"
}

@Composable
fun MedLensSafeApp(
    viewModel: ScannerViewModel,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    NavHost(
        navController = navController,
        startDestination = Destinations.INTRO,
        modifier = modifier,
    ) {
        composable(Destinations.INTRO) {
            IntroScreen(
                historyCount = uiState.history.size,
                onStart = { navController.navigate(Destinations.SCANNER) },
                onHistory = { navController.navigate(Destinations.HISTORY) },
            )
        }

        composable(Destinations.SCANNER) {
            ScannerScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onHistory = { navController.navigate(Destinations.HISTORY) },
            )
        }

        composable(Destinations.HISTORY) {
            HistoryScreen(
                viewModel = viewModel,
                onBack = { navController.popBackStack() },
                onStartScanner = { navController.navigate(Destinations.SCANNER) },
            )
        }
    }
}
