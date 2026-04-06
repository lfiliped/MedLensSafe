package com.medlenssafe

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.medlenssafe.ui.theme.MedLensSafeTheme
import com.medlenssafe.viewmodel.ScannerViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val scannerViewModel: ScannerViewModel = viewModel()
            MedLensSafeTheme {
                MedLensSafeApp(scannerViewModel)
            }
        }
    }
}
