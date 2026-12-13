package dev.decklite.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.decklite.DeckLiteViewModel
import dev.decklite.SteamPhase

@Composable
fun SteamScreen(viewModel: DeckLiteViewModel) {
    val steam by viewModel.steamState.collectAsStateWithLifecycle()
    val installProgress by viewModel.installProgress.collectAsStateWithLifecycle()
    val stackProgress by viewModel.stackProgress.collectAsStateWithLifecycle()
    val working = steam.phase == SteamPhase.WORKING

    Row(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            val frame = steam.frame
            if (frame != null && steam.live) {
                ScreenFrame(bitmap = frame, onTap = viewModel::tapFrame)
            } else {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(24.dp)) {
                        Text(
                            when {
                                !steam.setupReady -> "Steam is not set up"
                                working -> "Working"
                                steam.live -> "Waiting for the first frame"
                                else -> "Steam is ready"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Text(
                            when {
                                !steam.setupReady ->
                                    "One setup installs the Linux runtime, Wine, DXVK, the virtual " +
                                        "screen and the Steam client."
                                working -> steam.detail
                                steam.live ->
                                    "Steam is running. The screen capture takes a moment; tap " +
                                        "Refresh if the picture stays empty."
                                else ->
                                    "Start Steam here. Its window appears on a virtual 1280×720 " +
                                        "screen and you can tap it."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = DeckLiteMuted,
                            modifier = Modifier.padding(top = 8.dp),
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
                            Text(
                                steam.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = DeckLiteMuted,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 16.dp),
                        ) {
                            if (!steam.setupReady) {
                                Button(onClick = viewModel::setUpEverything, enabled = !working) {
                                    Text(if (working) "Setting up…" else "Set up everything")
                                }
                            } else if (!steam.live) {
                                Button(onClick = viewModel::startSteam, enabled = !working) {
                                    Text("Start Steam")
                                }
                            } else {
                                Button(onClick = viewModel::refreshFrame) { Text("Refresh screen") }
                                OutlinedButton(onClick = viewModel::stopSteam) { Text("Stop Steam") }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .widthIn(min = 280.dp, max = 360.dp)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Steam", style = MaterialTheme.typography.titleLarge)
                Box(modifier = Modifier.padding(start = 8.dp)) {
                    StatusChip(
                        when {
                            steam.phase == SteamPhase.ERROR -> "error"
                            steam.live -> "live"
                            steam.signedIn -> "signed in"
                            steam.setupReady -> "ready"
                            else -> "not set up"
                        },
                        ok = steam.setupReady && steam.phase != SteamPhase.ERROR,
                        warn = !steam.setupReady || steam.phase == SteamPhase.ERROR,
                    )
                }
            }

            if (steam.detail.isNotBlank()) {
                Text(
                    steam.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (steam.phase == SteamPhase.ERROR) DeckLiteRed else DeckLiteMuted,
                )
            }

            if (!steam.setupReady && !working) {
                Text(
                    "The download is about 1.4 GB (runtime 103 MB, Wine stack 137 MB, Steam and " +
                        "Debian display packages). Keep the charger connected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DeckLiteMuted,
                )
                Button(
                    onClick = viewModel::setUpEverything,
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Set up everything") }
            }

            if (steam.setupReady) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Sign in with a QR code", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "1. Start Steam.\n" +
                                "2. On the Steam sign-in window, tap the QR code symbol.\n" +
                                "3. Scan the code with the Steam Mobile App on another phone.\n\n" +
                                "Steam will not let the same phone approve its own screen, so the " +
                                "scanner must be a second device. You can also tap the fields and " +
                                "send your password with the keyboard box below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DeckLiteMuted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }

                if (steam.signedIn) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DeckLitePanel),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                "Signed in as ${steam.account?.displayName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = DeckLiteGreen,
                            )
                            Text(
                                steam.account?.accountName ?: steam.account?.steamId.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = DeckLiteMuted,
                            )
                            Text(
                                "${steam.games.size} installed games",
                                style = MaterialTheme.typography.bodySmall,
                                color = DeckLiteMuted,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }

            if (steam.games.isNotEmpty()) {
                ConsoleSection("Installed games")
                steam.games.forEach { game ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(game.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${game.sizeMb} MB",
                                style = MaterialTheme.typography.labelSmall,
                                color = DeckLiteMuted,
                            )
                        }
                        TextButton(onClick = { viewModel.launchGame(game.appId) }) {
                            Text("Launch")
                        }
                    }
                }
            }

            if (steam.live) {
                ConsoleSection("Screen")
                Text(
                    "Tap the screen to click there. The picture refreshes about once a second; " +
                        "it is a setup and sign-in view, not a game renderer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DeckLiteMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = viewModel::refreshFrame) { Text("Refresh") }
                    OutlinedButton(onClick = viewModel::stopSteam) { Text("Stop Steam") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.pressKey("Return") }) { Text("Enter") }
                    OutlinedButton(onClick = { viewModel.pressKey("Escape") }) { Text("Esc") }
                    OutlinedButton(onClick = { viewModel.pressKey("BackSpace") }) { Text("⌫") }
                }
            }

            if (steam.setupReady) {
                ConsoleSection("Keyboard")
                KeyboardBox(onSend = viewModel::typeText)
            }

            Text(
                "Steam is a product of Valve Corporation. DeckLite is not affiliated with Valve.",
                style = MaterialTheme.typography.labelSmall,
                color = DeckLiteMuted,
            )
        }
    }
}

@Composable
private fun KeyboardBox(onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text("Text to send") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp),
    ) {
        Button(
            onClick = {
                onSend(text)
                text = ""
            },
            enabled = text.isNotBlank(),
        ) { Text("Send") }
        Text(
            "Tap the field in Steam first.",
            style = MaterialTheme.typography.labelSmall,
            color = DeckLiteMuted,
            modifier = Modifier.align(Alignment.CenterVertically),
        )
    }
}

@Composable
private fun ScreenFrame(bitmap: Bitmap, onTap: (Int, Int) -> Unit) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    var size by remember { mutableStateOf(IntSize.Zero) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
            .clip(RoundedCornerShape(10.dp))
            .onSizeChanged { size = it }
            .pointerInput(bitmap, size) {
                detectTapGestures { offset ->
                    if (size.width == 0 || size.height == 0) return@detectTapGestures
                    val scale = minOf(
                        size.width.toFloat() / bitmap.width,
                        size.height.toFloat() / bitmap.height,
                    )
                    val left = (size.width - bitmap.width * scale) / 2f
                    val top = (size.height - bitmap.height * scale) / 2f
                    val x = ((offset.x - left) / scale).toInt()
                    val y = ((offset.y - top) / scale).toInt()
                    if (x in 0 until bitmap.width && y in 0 until bitmap.height) {
                        onTap(x, y)
                    }
                }
            },
    ) {
        Image(
            bitmap = image,
            contentDescription = "Steam virtual screen",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
        Text(
            "tap to click",
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            color = DeckLiteBlue,
            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
        )
    }
}
