package dev.decklite.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when (val current = state) {
                UiState.Loading -> Loading()
                is UiState.Failed -> Failure(current.message, viewModel::refresh)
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
    Section("Linux runtime")
    val installed = runtime is RuntimeState.Ready
    KeyValue(
        "State",
        when (val current = runtime) {
            RuntimeState.NotInstalled -> "not installed"
            is RuntimeState.Ready -> "installed (${current.marker.fileCount} files)"
            is RuntimeState.Broken -> "broken"
        },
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
    }
    probeOutput.takeLast(8).forEach { line ->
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
    Section("Wine stack")
    KeyValue(
        "State",
        when (stack) {
            is StackState.Complete -> "ready (${stack.installed.size} components)"
            is StackState.Incomplete -> "${stack.installed.size} installed, ${stack.missing.size} missing"
        },
    )
    stack.installed.toSortedMap().forEach { (id, version) ->
        KeyValue(id, version)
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
private fun Loading() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text("Reading device capabilities", modifier = Modifier.padding(top = 16.dp))
    }
}

@Composable
private fun Failure(message: String, onRetry: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        Text("Hardware probe failed", style = MaterialTheme.typography.headlineSmall)
        Text(message, modifier = Modifier.padding(vertical = 12.dp))
        TextButton(onClick = onRetry) { Text("Retry") }
    }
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
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("DeckLite · Diagnostics", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onRefresh) { Text("Refresh") }
            }
        }
        item {
            Column {
                Section("Device class")
                KeyValue("Capability", config.capability.name)
                KeyValue("Preset in use", config.memory.preset.name)
                KeyValue("Translation", config.engine.translator.label)
                KeyValue("Graphics", config.engine.graphics.label)
                KeyValue("DXVK", config.engine.dxvkRelease?.tag ?: "not supported")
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
        item { Section("Detected hardware") }
        items(hardwareRows(profile)) { row -> KeyValue(row.first, row.second) }
        item { Section("CPU and memory plan") }
        item { KeyValue("Guest threads", config.cpu.guestThreads.toString()) }
        item { KeyValue("Android reserved", "${config.memory.reservedForAndroidMb} MB") }
        item { KeyValue("Guest RAM budget", "${config.memory.maxGuestRamMb} MB") }
        item { KeyValue("DynaCache limit", "${config.memory.dynaCacheLimitMb} MB") }
        item { KeyValue("Shader cache", "${config.shaderCache.sizeLimitMb} MB") }
        if (config.warnings.isNotEmpty()) {
            item { Section("Warnings") }
            items(config.warnings) { warning ->
                Text(
                    text = warning,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (config.notes.isNotEmpty()) {
            item { Section("Notes") }
            items(config.notes) { note ->
                Text(
                    text = note,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item { Section("Launch environment") }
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

@Composable
private fun Section(title: String) {
    Column(modifier = Modifier.padding(top = 14.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun KeyValue(key: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(key, style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
        )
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
