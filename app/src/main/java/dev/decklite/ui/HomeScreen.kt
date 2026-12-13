package dev.decklite.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.decklite.DeckLiteViewModel
import dev.decklite.SteamPhase
import dev.decklite.UiState
import dev.decklite.core.runtime.install.RuntimeState
import dev.decklite.core.runtime.stack.StackState

@Composable
fun HomeScreen(viewModel: DeckLiteViewModel, onOpenSteam: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val runtime by viewModel.runtimeState.collectAsStateWithLifecycle()
    val stack by viewModel.stackState.collectAsStateWithLifecycle()
    val steam by viewModel.steamState.collectAsStateWithLifecycle()
    val installProgress by viewModel.installProgress.collectAsStateWithLifecycle()
    val stackProgress by viewModel.stackProgress.collectAsStateWithLifecycle()

    val config = (state as? UiState.Ready)?.config
    val working = steam.phase == SteamPhase.WORKING

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LogoTile(56)
                        Column(modifier = Modifier.padding(start = 14.dp)) {
                            Text(
                                "Your pocket game console",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                "Linux, Wine and Box64 on a budget ARM phone.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = DeckLiteMuted,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        config?.let { plan ->
                            StatusChip(plan.capability.name, ok = plan.capability.name != "UNSUPPORTED")
                            StatusChip("${plan.memory.preset.name} preset", ok = true)
                            StatusChip(
                                plan.engine.dxvkRelease?.let { "DXVK ${it.tag}" } ?: "No DXVK",
                                ok = plan.engine.dxvkRelease != null,
                                warn = plan.engine.dxvkRelease == null,
                            )
                        } ?: StatusChip("Reading device", ok = false, warn = true)
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("System", style = MaterialTheme.typography.titleMedium)
                    ConsoleKeyValue(
                        "Linux runtime",
                        when (runtime) {
                            RuntimeState.NotInstalled -> "not installed"
                            is RuntimeState.Ready -> "installed"
                            is RuntimeState.Broken -> "broken"
                        },
                        when (runtime) {
                            is RuntimeState.Ready -> DeckLiteGreen
                            is RuntimeState.Broken -> DeckLiteRed
                            else -> DeckLiteMuted
                        },
                    )
                    ConsoleKeyValue(
                        "Wine stack",
                        when (val current = stack) {
                            is StackState.Complete -> "ready (${current.installed.size} parts)"
                            is StackState.Incomplete -> "${current.installed.size} of 5 parts"
                        },
                        if (stack is StackState.Complete) DeckLiteGreen else DeckLiteMuted,
                    )
                    ConsoleKeyValue(
                        "Steam",
                        when {
                            steam.signedIn -> "signed in"
                            steam.setupReady -> "installed"
                            else -> "not installed"
                        },
                        if (steam.setupReady) DeckLiteGreen else DeckLiteMuted,
                    )
                    (runtime as? RuntimeState.Broken)?.let { broken ->
                        Text(
                            broken.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = DeckLiteRed,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Steam", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            working -> steam.detail
                            steam.signedIn ->
                                "Signed in as ${steam.account?.displayName}. ${steam.games.size} installed games."
                            steam.setupReady ->
                                "Steam is installed. Start it, then sign in with a QR code or your password."
                            else ->
                                "The first setup downloads the Linux runtime, Wine, DXVK and Steam. " +
                                    "About 1.4 GB in total; a fast connection helps."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeckLiteMuted,
                        modifier = Modifier.padding(top = 6.dp),
                    )

                    if (working) {
                        val progress = installProgress?.fraction ?: stackProgress?.fraction
                        if (progress != null) {
                            LinearProgressIndicator(
                                progress = { progress.toFloat() },
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                color = DeckLiteBlue,
                                trackColor = DeckLiteLine,
                            )
                        }
                    }

                    steam.account?.let { account ->
                        Text(
                            "Account: ${account.accountName ?: account.steamId}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DeckLiteMuted,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 14.dp),
                    ) {
                        if (!steam.setupReady) {
                            Button(onClick = viewModel::setUpEverything, enabled = !working) {
                                Text(if (working) "Setting up…" else "Set up steam")
                            }
                        } else {
                            Button(onClick = onOpenSteam) { Text("Open Steam") }
                        }
                        OutlinedButton(onClick = viewModel::stopSteam, enabled = !working) {
                            Text("Stop")
                        }
                    }
                }
            }
        }

        val warnings = config?.warnings.orEmpty()
        if (warnings.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("Warnings", style = MaterialTheme.typography.titleMedium, color = DeckLiteAmber)
                        warnings.forEach { warning ->
                            Text(
                                "• $warning",
                                style = MaterialTheme.typography.bodySmall,
                                color = DeckLiteMuted,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Steam is a product of Valve Corporation. DeckLite is not affiliated with Valve.",
                style = MaterialTheme.typography.labelSmall,
                color = DeckLiteMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
