package dev.decklite.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.decklite.BootStage
import dev.decklite.DeckLiteViewModel
import dev.decklite.UiState

enum class ConsoleTab(val label: String) {
    HOME("Home"),
    STEAM("Steam"),
    DIAGNOSTICS("Diagnostics"),
}

@Composable
fun DeckLiteApp(viewModel: DeckLiteViewModel) {
    val boot by viewModel.bootStage.collectAsStateWithLifecycle()
    DeckLiteTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = DeckLiteBackground) {
            if (boot != BootStage.READY) {
                BootScreen(boot)
            } else {
                Console(viewModel)
            }
        }
    }
}

@Composable
private fun Console(viewModel: DeckLiteViewModel) {
    var tab by rememberSaveable { mutableStateOf(ConsoleTab.HOME) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val capability = (state as? UiState.Ready)?.config?.capability?.name

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoTile(38)
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    "DeckLite",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "v${DeckLiteInfo.VERSION}" + (capability?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = DeckLiteMuted,
                )
            }
            Box(modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ConsoleTab.entries.forEach { item ->
                    TabButton(
                        label = item.label,
                        selected = item == tab,
                        onClick = { tab = item },
                    )
                }
            }
        }
        HorizontalDivider(color = DeckLiteLine)
        Box(modifier = Modifier.fillMaxSize()) {
            when (tab) {
                ConsoleTab.HOME -> HomeScreen(
                    viewModel,
                    onOpenSteam = {
                        viewModel.startSteam()
                        tab = ConsoleTab.STEAM
                    },
                )
                ConsoleTab.STEAM -> SteamScreen(viewModel)
                ConsoleTab.DIAGNOSTICS -> DiagnosticsScreen(viewModel)
            }
        }
    }
}

@Composable
private fun TabButton(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) DeckLiteBlue.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) DeckLiteBlue else DeckLiteMuted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
