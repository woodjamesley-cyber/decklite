package dev.decklite.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.decklite.DeckLiteViewModel
import dev.decklite.UiState
import dev.decklite.core.config.model.HardwareProfile
import dev.decklite.core.runtime.install.InstallProgress
import dev.decklite.core.runtime.install.RuntimeState
import dev.decklite.core.runtime.stack.StackProgress
import dev.decklite.core.runtime.stack.StackState

@Composable
fun DiagnosticsScreen(viewModel: DeckLiteViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val runtime by viewModel.runtimeState.collectAsStateWithLifecycle()
    val installProgress by viewModel.installProgress.collectAsStateWithLifecycle()
    val stack by viewModel.stackState.collectAsStateWithLifecycle()
    val stackProgress by viewModel.stackProgress.collectAsStateWithLifecycle()
    val probeOutput by viewModel.probeOutput.collectAsStateWithLifecycle()

    when (val current = state) {
        UiState.Loading -> CircularProgressIndicator(modifier = Modifier.padding(32.dp))
        is UiState.Failed -> Column(modifier = Modifier.padding(24.dp)) {
            Text("Hardware probe failed", style = MaterialTheme.typography.headlineSmall)
            Text(current.message, modifier = Modifier.padding(vertical = 12.dp))
            TextButton(onClick = viewModel::refresh) { Text("Retry") }
        }
        is UiState.Ready -> Profile(
            state = current,
            runtime = runtime,
            installProgress = installProgress,
            stack = stack,
            stackProgress = stackProgress,
            probeOutput = probeOutput,
            onRefresh = viewModel::refresh,
            onInstall = viewModel::installRuntime,
            onProbe = viewModel::probeRuntime,
            onInstallStack = viewModel::installStack,
            onProbeWine = viewModel::probeWine,
            onStop = viewModel::stopRuntime,
        )
    }
}

@Composable
private fun RuntimeSection(
    runtime: RuntimeState,
    installProgress: InstallProgress?,
    probeOutput: List<String>,
    onInstall: () -> Unit,
    onProbe: () -> Unit,
    onStop: () -> Unit,
) = Column {
    val clipboard = LocalClipboardManager.current
    ConsoleSection("Linux runtime")
    val installed = runtime is RuntimeState.Ready
    ConsoleKeyValue(
        "State",
        when (val current = runtime) {
            RuntimeState.NotInstalled -> "not installed"
            is RuntimeState.Ready -> "installed (${current.marker.fileCount} files)"
            is RuntimeState.Broken -> "broken"
        },
        if (installed) DeckLiteGreen else DeckLiteMuted,
    )
    if (runtime is RuntimeState.Broken) {
        Text(
            text = runtime.reason,
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    installProgress?.let { progress ->
        Text(
            text = "${progress.phase.name.lowercase()}: ${progress.detail} (${(progress.fraction * 100).toInt()}%)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onInstall, enabled = installProgress == null) {
            Text(if (installed) "Reinstall runtime" else "Install runtime")
        }
        TextButton(onClick = onProbe, enabled = installed && installProgress == null) {
            Text("Test PRoot")
        }
        TextButton(onClick = onStop, enabled = installProgress == null) { Text("Stop") }
        TextButton(
            onClick = {
                val broken = (runtime as? RuntimeState.Broken)?.reason
                clipboard.setText(AnnotatedString((listOfNotNull(broken) + probeOutput).joinToString("\n")))
            },
            enabled = probeOutput.isNotEmpty() || runtime is RuntimeState.Broken,
        ) {
            Text("Copy error")
        }
    }
    probeOutput.takeLast(40).forEach { line ->
        Text(
            text = line,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WineStackSection(
    stack: StackState,
    progress: StackProgress?,
    onInstall: () -> Unit,
    onProbe: () -> Unit,
) = Column {
    ConsoleSection("Wine stack")
    ConsoleKeyValue(
        "State",
        when (stack) {
            is StackState.Complete -> "ready (${stack.installed.size} components)"
            is StackState.Incomplete -> "${stack.installed.size} installed, ${stack.missing.size} missing"
        },
        if (stack is StackState.Complete) DeckLiteGreen else DeckLiteMuted,
    )
    stack.installed.toSortedMap().forEach { (id, version) ->
        ConsoleKeyValue(id, version)
    }
    progress?.let { current ->
        Text(
            text = "${current.displayName}: ${current.phase.name.lowercase()} " +
                "${(current.fraction * 100).toInt()}% ${current.detail}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onInstall, enabled = progress == null) { Text("Install Wine stack") }
        TextButton(onClick = onProbe, enabled = stack is StackState.Complete && progress == null) {
            Text("Test Wine")
        }
    }
    Text(
        text = "Box64, x86_64 libraries and Wine are pinned downloads of about 137 MB; " +
            "the matching DXVK build is added for this device.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Profile(
    state: UiState.Ready,
    runtime: RuntimeState,
    installProgress: InstallProgress?,
    stack: StackState,
    stackProgress: StackProgress?,
    probeOutput: List<String>,
    onRefresh: () -> Unit,
    onInstall: () -> Unit,
    onProbe: () -> Unit,
    onInstallStack: () -> Unit,
    onProbeWine: () -> Unit,
    onStop: () -> Unit,
) {
    val profile = state.profile
    val config = state.config
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Diagnostics", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onRefresh) { Text("Refresh") }
            }
        }
        item {
            Column {
                ConsoleSection("Device class")
                ConsoleKeyValue("Capability", config.capability.name)
                ConsoleKeyValue("Preset in use", config.memory.preset.name)
                ConsoleKeyValue("Translation", config.engine.translator.label)
                ConsoleKeyValue("Graphics", config.engine.graphics.label)
                ConsoleKeyValue("DXVK", config.engine.dxvkRelease?.tag ?: "not supported")
            }
        }
        item {
            RuntimeSection(
                runtime = runtime,
                installProgress = installProgress,
                probeOutput = probeOutput,
                onInstall = onInstall,
                onProbe = onProbe,
                onStop = onStop,
            )
        }
        item {
            WineStackSection(
                stack = stack,
                progress = stackProgress,
                onInstall = onInstallStack,
                onProbe = onProbeWine,
            )
        }
        item { ConsoleSection("Detected hardware") }
        items(hardwareRows(profile)) { row -> ConsoleKeyValue(row.first, row.second) }
        item { ConsoleSection("CPU and memory plan") }
        item { ConsoleKeyValue("Guest threads", config.cpu.guestThreads.toString()) }
        item { ConsoleKeyValue("Android reserved", "${config.memory.reservedForAndroidMb} MB") }
        item { ConsoleKeyValue("Guest RAM budget", "${config.memory.maxGuestRamMb} MB") }
        item { ConsoleKeyValue("DynaCache limit", "${config.memory.dynaCacheLimitMb} MB") }
        item { ConsoleKeyValue("Shader cache", "${config.shaderCache.sizeLimitMb} MB") }
        if (config.warnings.isNotEmpty()) {
            item { ConsoleSection("Warnings") }
            items(config.warnings) { warning ->
                Text(
                    text = warning,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (config.notes.isNotEmpty()) {
            item { ConsoleSection("Notes") }
            items(config.notes) { note ->
                Text(
                    text = note,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item { ConsoleSection("Launch environment") }
        items(config.environment.entries) { entry ->
            Column(modifier = Modifier.padding(vertical = 2.dp)) {
                Text(
                    text = "${entry.name}=${entry.value}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = entry.purpose,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun hardwareRows(profile: HardwareProfile): List<Pair<String, String>> = listOf(
    "Android API" to profile.apiLevel.toString(),
    "Kernel" to (profile.kernelVersion ?: "hidden"),
    "ABI" to profile.supportedAbis.joinToString(", ").ifEmpty { "unknown" },
    "CPU arch" to profile.cpuArchitecture.abiLabel,
    "CPU model" to (profile.cpuModel ?: "hidden by kernel"),
    "Cores (visible / total)" to "${profile.availableProcessors} / ${profile.totalCpuCores}",
    "Page size" to (profile.pageSizeKb?.let { "$it KiB" } ?: "unknown"),
    "SoC" to listOfNotNull(profile.socManufacturer, profile.socModel).joinToString(" ").ifEmpty { "unknown" },
    "RAM total / free" to "${profile.totalRamMb} / ${profile.availableRamMb} MB",
    "Low RAM device" to profile.isLowRamDevice.toString(),
    "Free storage" to "${profile.availableStorageMb} MB",
    "GPU vendor" to "${profile.gpuVendor.label} (${profile.gpuVendorSource.name.lowercase()})",
    "GPU hint" to (profile.gpuRendererHint ?: "not exposed"),
    "OpenGL ES" to (profile.openGlEsVersion ?: "unknown"),
    "Vulkan" to profile.vulkanVersion.toString(),
    "Vulkan level" to (profile.vulkanHardwareLevel?.toString() ?: "unknown"),
    "Vulkan extensions" to (profile.vulkanInstanceExtensions?.size?.toString() ?: "needs native probe"),
    "Battery" to (profile.batteryTemperatureC?.let { "$it °C" } ?: "unknown"),
)
