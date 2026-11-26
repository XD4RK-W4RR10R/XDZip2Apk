package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.main.FloatDeskMainScreen
import com.example.ui.main.MainViewModel
import com.example.ui.theme.FloatDeskTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val app = application as FloatDeskApp
        setContent {
            FloatDeskTheme {
                val mainViewModel: MainViewModel = viewModel(
                    factory = MainViewModel.Factory(app)
                )
                FloatDeskMainScreen(viewModel = mainViewModel)
            }
        }
    }
}
