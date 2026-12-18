package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.MasarViewModel
import com.example.ui.navigation.MasarAppShell
import com.example.ui.theme.MasarTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as MasarApplication).container

        setContent {
            val viewModel: MasarViewModel = viewModel(
                factory = MasarViewModel.Factory(container)
            )
            val themeSettings by viewModel.themeSettings.collectAsStateWithLifecycle()

            MasarTheme(
                themeMode = themeSettings.first,
                dynamicColor = themeSettings.second
            ) {
                MasarAppShell(viewModel = viewModel)
            }
        }
    }
}
