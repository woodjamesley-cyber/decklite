package dev.decklite.core.hardware.probe

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Reads hardware data from public Android APIs and world readable proc/sys files.
 *
 * Nothing here needs root. Anything that fails is recorded in [RawProbeData.probeFailures]
 * instead of being replaced with a made up value.
 */
class AndroidHardwareProbe(private val context: Context) : HardwareProbeSource {

    override fun collect(): RawProbeData {
        val failures = ArrayList<String>()
        val packageManager = context.packageManager
        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)

        val properties = LinkedHashMap<String, String>()
        PROPERTY_KEYS.forEach { key ->
            readProperty(key, failures)?.let { properties[key] = it }
        }

        val socManufacturer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MANUFACTURER?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            properties["ro.soc.manufacturer"]
        }
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

        return RawProbeData(
            apiLevel = Build.VERSION.SDK_INT,
            kernelVersion = System.getProperty("os.version"),
            supportedAbis = Build.SUPPORTED_ABIS?.toList() ?: emptyList(),
            availableProcessors = Runtime.getRuntime().availableProcessors(),
            pageSizeBytes = readPageSize(failures),
            cpuInfoText = readTextFile("/proc/cpuinfo", failures),
            memInfoText = readTextFile("/proc/meminfo", failures),
            cpuPossibleText = readTextFile("/sys/devices/system/cpu/possible", failures),
            socManufacturer = socManufacturer,
            socModel = socModel,
            systemProperties = properties,
            vulkanHardwareVersionEncoded = detectVulkanVersion(packageManager),
            vulkanHardwareLevel = detectVulkanLevel(packageManager),
            vulkanComputeSupported = packageManager.hasSystemFeature(
                PackageManager.FEATURE_VULKAN_HARDWARE_COMPUTE,
            ),
            glEsVersionEncoded = readGlEsVersion(activityManager, failures),
            activityTotalRamBytes = memoryInfo.totalMem,
            activityAvailableRamBytes = memoryInfo.availMem,
            activityThresholdBytes = memoryInfo.threshold,
            isLowRamDevice = activityManager.isLowRamDevice,
            availableStorageBytes = readAvailableStorage(failures),
            batteryTemperatureC = readBatteryTemperature(failures),
            probeFailures = failures.toList(),
        )
    }

    /**
     * `android.hardware.vulkan.version` reports the highest Vukan API version the device
     * supports, encoded as `major << 22 | minor << 12`. `hasSystemFeature(name, version)`
     * checks "at least this version", so the newest match is the device capability.
     */
    private fun detectVulkanVersion(packageManager: PackageManager): Int? {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)) {
            return null
        }
        VULKAN_CANDIDATES.forEach { (major, minor) ->
            val encoded = (major shl 22) or (minor shl 12)
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, encoded)) {
                return encoded
            }
        }
        return 1 shl 22
    }

    private fun detectVulkanLevel(packageManager: PackageManager): Int? {
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL)) {
            return null
        }
        for (level in 3 downTo 0) {
            if (packageManager.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL, level)) {
                return level
            }
        }
        return null
    }

    private fun readGlEsVersion(
        activityManager: ActivityManager,
        failures: MutableList<String>,
    ): Int? = try {
        activityManager.deviceConfigurationInfo.reqGlEsVersion
    } catch (e: RuntimeException) {
        failures += "GLES version not readable: ${e.javaClass.simpleName}"
        null
    }

    private fun readPageSize(failures: MutableList<String>): Int? = try {
        Os.sysconf(OsConstants._SC_PAGESIZE).toInt()
    } catch (e: RuntimeException) {
        failures += "Page size not readable: ${e.javaClass.simpleName}"
        null
    }

    private fun readAvailableStorage(failures: MutableList<String>): Long = try {
        StatFs(context.filesDir.absolutePath).availableBytes
    } catch (e: RuntimeException) {
        failures += "Free storage not readable: ${e.javaClass.simpleName}"
        0L
    }

    private fun readBatteryTemperature(failures: MutableList<String>): Float? = try {
        val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val tenths = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?: Int.MIN_VALUE
        if (tenths == Int.MIN_VALUE) null else tenths / 10f
    } catch (e: RuntimeException) {
        failures += "Battery temperature not readable: ${e.javaClass.simpleName}"
        null
    }

    private fun readTextFile(path: String, failures: MutableList<String>): String? {
        val file = File(path)
        return try {
            if (!file.exists() || !file.canRead()) {
                failures += "$path is not readable on this device"
                null
            } else {
                file.readText()
            }
        } catch (e: Exception) {
            failures += "$path: ${e.javaClass.simpleName}"
            null
        }
    }

    /**
     * Reads a system property through `/system/bin/getprop`. Reflection on
     * `android.os.SystemProperties` is blocked for apps, so the binary is the stable route.
     */
    private fun readProperty(key: String, failures: MutableList<String>): String? {
        return try {
            val process = ProcessBuilder("getprop", key)
                .redirectErrorStream(true)
                .start()
            val text = process.inputStream.bufferedReader().use { it.readText() }.trim()
            if (!process.waitFor(PROPERTY_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                failures += "getprop $key timed out"
            }
            text.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            failures += "getprop $key failed: ${e.javaClass.simpleName}"
            null
        }
    }

    companion object {
        const val PROPERTY_TIMEOUT_MS = 1500L

        val PROPERTY_KEYS = listOf(
            "ro.hardware.egl",
            "ro.hardware.vulkan",
            "ro.board.platform",
            "ro.product.board",
            "ro.soc.manufacturer",
            "ro.opengles.version",
        )

        private val VULKAN_CANDIDATES = listOf(1 to 4, 1 to 3, 1 to 2, 1 to 1)
    }
}
