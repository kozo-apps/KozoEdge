package com.kozo.kozoedge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kozo.kozoedge.ui.KozoEdgeApp
import com.kozo.kozoedge.ui.KozoEdgeViewModel
import com.kozo.kozoedge.ui.theme.KozoEdgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KozoEdgeTheme {
                val vm: KozoEdgeViewModel = viewModel()
                KozoEdgeApp(viewModel = vm)
            }
        }
    }
}
