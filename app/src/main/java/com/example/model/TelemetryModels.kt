package com.example.model

import com.example.ui.theme.ThemeMode

enum class CpuMetricSource {
    KERNEL_PROC,
    SELF_RUNTIME,
    USAGE_ACTIVITY,
    SANDBOXED
}

enum class RamMetricSource {
    PSS_EXACT,
    VM_RSS,
    SANDBOXED
}

enum class ProcessFilter {
    ALL,
    FOREGROUND,
    BACKGROUND
}

enum class ProcessSort {
    CPU_DESC,
    RAM_DESC,
    BATTERY_DESC
}

data class CoreFrequency(
    val coreIndex: Int,
    val currentMhz: Int?,
    val maxMhz: Int?,
    val loadFraction: Float
)

data class ProcessInfo(
    val id: String,
    val pid: Int?,
    val uid: Int?,
    val packageName: String,
    val appName: String,
    val processName: String,
    val isForeground: Boolean,
    val importanceLabel: String,
    val cpuPercent: Float,
    val cpuMetricSource: CpuMetricSource,
    val ramBytes: Long?,
    val ramMetricSource: RamMetricSource,
    val isOwnProcess: Boolean,
    val isSystemApp: Boolean,
    val canKillBackground: Boolean,
    val lastActiveTimeMs: Long? = null,
    val totalForegroundTimeMs: Long = 0L,
    val batteryUsagePercent: Float = 0f,
    val estimatedBatteryMa: Float? = null,
    val batteryImpactLevel: BatteryImpactLevel = BatteryImpactLevel.MINIMAL
)

data class TelemetryPoint(
    val timestampMs: Long,
    val cpuPercent: Float,
    val ramPercent: Float
)

data class SystemSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val overallCpuPercent: Float = 0f,
    val cpuSourceLabel: String = "Initializing",
    val coreCount: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
    val coreFrequencies: List<CoreFrequency> = emptyList(),
    val ramTotalBytes: Long = 0L,
    val ramAvailableBytes: Long = 0L,
    val ramUsedBytes: Long = 0L,
    val ramUsedPercent: Float = 0f,
    val ramThresholdBytes: Long = 0L,
    val isLowMemory: Boolean = false,
    val batteryTempCelsius: Float? = null,
    val batteryPercent: Int? = null,
    val isCharging: Boolean = false,
    val batteryDetails: BatteryStatusDetails = BatteryStatusDetails(),
    val uptimeSeconds: Long = 0L,
    val hasUsageStatsAccess: Boolean = false,
    val processes: List<ProcessInfo> = emptyList()
) {
    val foregroundCount: Int get() = processes.count { it.isForeground }
    val backgroundCount: Int get() = processes.count { !it.isForeground }
}

enum class BatteryDrainTrend(val label: String) {
    CHARGING("Charging"),
    FULL("Full"),
    LOW_DRAIN("Low Drain"),
    STEADY_DRAIN("Steady Drain"),
    MODERATE_DRAIN("Moderate Drain"),
    HEAVY_DRAIN("Heavy Drain")
}

data class BatteryTrendPoint(
    val timestampMs: Long,
    val batteryPercent: Int,
    val currentMa: Float?,
    val powerWatts: Float?,
    val isCharging: Boolean
)

data class BatteryStatusDetails(
    val levelPercent: Int? = null,
    val isCharging: Boolean = false,
    val isFull: Boolean = false,
    val statusLabel: String = "Unknown",
    val powerSourceLabel: String = "Battery",
    val healthLabel: String = "Good",
    val tempCelsius: Float? = null,
    val voltageVolts: Float? = null,
    val currentMa: Float? = null,
    val powerWatts: Float? = null,
    val remainingMah: Int? = null,
    val drainPercentPerHour: Float? = null,
    val estimatedMinutesRemaining: Long? = null,
    val trend: BatteryDrainTrend = BatteryDrainTrend.LOW_DRAIN
)

data class TerminationResult(
    val requestedPackages: List<String>,
    val signaledCount: Int,
    val freedBytes: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

data class UserPreferences(
    val shadeMonitorEnabled: Boolean = false,
    val autoStartShadeOnMinimize: Boolean = true,
    val refreshIntervalMs: Long = 2000L,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val thresholdAlertsEnabled: Boolean = true,
    val cpuAlertThresholdPercent: Int = 50,
    val ramAlertThresholdMb: Int = 250,
    val protectedPackages: Set<String> = emptySet()
)

enum class MonitorEventType {
    CLEANUP_SWEEP,
    PROCESS_TERMINATED,
    THRESHOLD_ALERT
}

data class MonitorEventRecord(
    val id: String,
    val timestampMs: Long,
    val type: MonitorEventType,
    val title: String,
    val details: String,
    val source: String,
    val freedBytes: Long = 0L,
    val affectedCount: Int = 0
)

data class ProcessHistoryPoint(
    val timestampMs: Long,
    val cpuPercent: Float,
    val ramMb: Float?
)

enum class BatteryImpactLevel(val label: String) {
    MINIMAL("Minimal"),
    LOW("Low"),
    MODERATE("Moderate"),
    HIGH("High")
}

data class BatteryImpactInfo(
    val level: BatteryImpactLevel,
    val estimatedSharePercent: Float,
    val deviceCurrentMa: Float?,
    val devicePowerMw: Float?,
    val batteryTempCelsius: Float?,
    val batteryPercent: Int?,
    val isCharging: Boolean,
    val activeForegroundTimeMs: Long,
    val summaryReason: String
)

data class ProcessPackageDetails(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val targetSdk: Int?,
    val minSdk: Int?,
    val apkSizeBytes: Long?,
    val firstInstallTimeMs: Long?,
    val lastUpdateTimeMs: Long?,
    val categoryLabel: String,
    val isSystemApp: Boolean,
    val requestedPermissionsCount: Int,
    val sourceDir: String?
)

