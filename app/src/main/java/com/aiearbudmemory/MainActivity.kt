package com.aiearbudmemory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.aiearbudmemory.app.AiEarbudMemoryApplication
import com.aiearbudmemory.ui.AiEarbudMemoryApp
import com.aiearbudmemory.ui.MainViewModel
import com.aiearbudmemory.ui.theme.AiEarbudMemoryTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels {
        MainViewModel.Factory((application as AiEarbudMemoryApplication).container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AiEarbudMemoryTheme {
                AiEarbudMemoryApp(viewModel = viewModel)
            }
        }
    }
}

