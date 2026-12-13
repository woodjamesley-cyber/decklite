package dev.decklite

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import dev.decklite.ui.DeckLiteApp

class MainActivity : ComponentActivity() {

    private val viewModel: DeckLiteViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DeckLiteApp(viewModel)
        }
    }
}
