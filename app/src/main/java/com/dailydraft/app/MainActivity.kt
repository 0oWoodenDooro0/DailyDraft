package com.dailydraft.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.dailydraft.app.ui.navigation.DailyDraftNavHost
import com.dailydraft.app.ui.theme.DailyDraftTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DailyDraftTheme {
                DailyDraftNavHost()
            }
        }
    }
}
