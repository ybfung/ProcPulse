package com.example.data

import android.app.ActivityManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import com.example.model.BatteryDrainTrend
import com.example.model.BatteryImpactInfo
import com.example.model.BatteryImpactLevel
import com.example.model.BatteryStatusDetails
import com.example.model.BatteryTrendPoint
import com.example.model.CoreFrequency
import com.example.model.CpuMetricSource
import com.example.model.ProcessHistoryPoint
import com.example.model.ProcessInfo
import com.example.model.ProcessPackageDetails
import com.example.model.RamMetricSource
import com.example.model.SystemSnapshot
import com.example.model.TelemetryPoint
import com.example.model.TerminationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

class ProcessMonitorRepository private constructor(private val appContext: Context) {

    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val packageManager = appContext.packageManager
    private val usageStatsManager =
        appContext.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private val _latestSnapshot = MutableStateFlow(SystemSnapshot())
    val latestSnapshot: StateFlow<SystemSnapshot> = _latestSnapshot.asStateFlow()

    private val _telemetryHistory = MutableStateFlow<List<TelemetryPoint>>(emptyList())
    val telemetryHistory: StateFlow<List<TelemetryPoint>> = _telemetryHistory.asStateFlow()

    private val _batteryHistory = MutableStateFlow<List<BatteryTrendPoint>>(emptyList())
    val batteryHistory: StateFlow<List<BatteryTrendPoint>> = _batteryHistory.asStateFlow()

    // Cached previous tick counters for real delta CPU calculations
    private var lastTotalCpuTicks: Long = -1L
    private var lastIdleCpuTicks: Long = -1L
    private var lastSelfCpuMs: Long = -1L
    private var lastSelfWallMs: Long = -1L
    private val lastPidTicks = ConcurrentHashMap<Int, Pair<Long, Long>>() // pid -> (ticks, wallMs)

    // Recently terminated packages (kept suppressed for a short grace window unless seen running again)
    private val recentlyTerminated = ConcurrentHashMap<String, Long>()

    // Icon & label caches (ConcurrentHashMap forbids null values, so track missing icons separately)
    private val appLabelCache = ConcurrentHashMap<String, String>()
    private val appIconCache = ConcurrentHashMap<String, Drawable>()
    private val missingIconPackages = ConcurrentHashMap.newKeySet<String>()

    // Per-process historical CPU & RAM ring buffers (max 40 ticks per package)
    private val processHistoryMap = ConcurrentHashMap<String, MutableList<ProcessHistoryPoint>>()
    private val _processHistoryVersion = MutableStateFlow(0L)
    val processHistoryVersion: StateFlow<Long> = _processHistoryVersion.asStateFlow()

    fun getProcessHistory(packageName: String): List<ProcessHistoryPoint> {
        val list = processHistoryMap[packageName] ?: return emptyList()
        return synchronized(list) { list.toList() }
    }

    fun getProcessPackageDetails(packageName: String): ProcessPackageDetails {
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            }
        }.getOrNull()

        val appInfo = pkgInfo?.applicationInfo ?: resolveAppInfo(packageName)
        val versionName = pkgInfo?.versionName?.takeIf { it.isNotBlank() } ?: "Unknown"
        val versionCode = if (pkgInfo != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
            else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
        } else 0L

        val apkSize = appInfo?.sourceDir?.let { path ->
            runCatching { File(path).length().takeIf { it > 0L } }.getOrNull()
        }

        val categoryLabel = if (appInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ApplicationInfo.getCategoryTitle(appContext, appInfo.category)?.toString()
                ?: if ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) "System" else "Application"
        } else {
            if (appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) "System" else "Application"
        }

        return ProcessPackageDetails(
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            targetSdk = appInfo?.targetSdkVersion,
            minSdk = appInfo?.minSdkVersion,
            apkSizeBytes = apkSize,
            firstInstallTimeMs = pkgInfo?.firstInstallTime?.takeIf { it > 0L },
            lastUpdateTimeMs = pkgInfo?.lastUpdateTime?.takeIf { it > 0L },
            categoryLabel = categoryLabel,
            isSystemApp = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            requestedPermissionsCount = pkgInfo?.requestedPermissions?.size ?: 0,
            sourceDir = appInfo?.sourceDir
        )
    }

    fun computeBatteryImpact(process: ProcessInfo, snapshot: SystemSnapshot): BatteryImpactInfo {
        val batteryManager =
            appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val rawCurrentUa = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 }

        // Normalize microamps to milliamps (some devices report mA directly if |val| < 10000)
        val currentMa = rawCurrentUa?.let { raw ->
            val absVal = kotlin.math.abs(raw.toFloat())
            if (absVal > 10_000f) absVal / 1000f else absVal
        }

        val batteryIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            ?.takeIf { it > 0 }
        val powerMw = if (currentMa != null && voltageMv != null) {
            (currentMa * voltageMv) / 1000f
        } else null

        val cpuShare = if (process.batteryUsagePercent > 0f) {
            process.batteryUsagePercent
        } else {
            val totalMeasuredCpu = snapshot.processes
                .sumOf { it.cpuPercent.toDouble() }
                .toFloat()
                .coerceAtLeast(1f)
            if (process.cpuPercent > 0f) {
                ((process.cpuPercent / totalMeasuredCpu) * 100f).coerceIn(0f, 100f)
            } else if (process.isForeground) {
                12f
            } else {
                2f
            }
        }

        val activeFgMinutes = process.totalForegroundTimeMs / 60_000L
        val level = process.batteryImpactLevel

        val reason = when {
            process.cpuPercent >= 20f ->
                "Sustained CPU activity (${Formatters.formatPercent(process.cpuPercent)}) driving active core draw."
            process.isForeground && activeFgMinutes > 0 ->
                "Active foreground session (${Formatters.formatDurationShort(process.totalForegroundTimeMs)} recent screen time)."
            process.isForeground ->
                "Currently running in the foreground with active UI and CPU wake state."
            process.cpuPercent > 0.5f ->
                "Background compute detected (${Formatters.formatPercent(process.cpuPercent)} CPU)."
            else ->
                "Low-power cached or standby background footprint."
        }

        return BatteryImpactInfo(
            level = level,
            estimatedSharePercent = cpuShare,
            deviceCurrentMa = currentMa,
            devicePowerMw = powerMw,
            batteryTempCelsius = snapshot.batteryTempCelsius,
            batteryPercent = snapshot.batteryPercent,
            isCharging = snapshot.isCharging,
            activeForegroundTimeMs = process.totalForegroundTimeMs,
            summaryReason = reason
        )
    }

    fun hasUsageStatsAccess(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun getAppIcon(packageName: String): Drawable? {
        appIconCache[packageName]?.let { return it }
        if (packageName in missingIconPackages) return null
        val drawable = runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()
        if (drawable != null) {
            appIconCache[packageName] = drawable
        } else {
            missingIconPackages.add(packageName)
        }
        return drawable
    }

    suspend fun sampleSystemSnapshot(): SystemSnapshot = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

        // 1. System RAM via ActivityManager.getMemoryInfo
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val ramTotal = memInfo.totalMem.coerceAtLeast(1L)
        val ramAvail = memInfo.availMem.coerceAtLeast(0L)
        val ramUsed = (ramTotal - ramAvail).coerceAtLeast(0L)
        val ramPercent = ((ramUsed.toDouble() / ramTotal.toDouble()) * 100.0).toFloat()
            .coerceIn(0f, 100f)

        // 2. Per-core CPU frequency telemetry
        val coreFreqs = readCoreFrequencies(coreCount)

        // 3. Overall System CPU % (multi-tier genuine telemetry)
        val (overallCpu, cpuSourceLabel) = readOverallCpuPercent(coreCount, coreFreqs)

        // 4. Battery Status & Drain Trend Telemetry
        val batteryDetails = readBatteryDetails(now, overallCpu)

        // 5. Usage access check
        val hasUsageAccess = hasUsageStatsAccess()

        // 6. Discover running foreground & background processes
        val processes = collectProcesses(now, coreCount, hasUsageAccess)

        // Ensure overall CPU reflects at least the measured own-app / known process sum if kernel CPU was unavailable
        val effectiveOverallCpu = if (overallCpu > 0.1f) {
            overallCpu
        } else {
            val processSum = processes
                .filter { it.cpuMetricSource == CpuMetricSource.KERNEL_PROC || it.cpuMetricSource == CpuMetricSource.SELF_RUNTIME }
                .sumOf { it.cpuPercent.toDouble() }
                .toFloat()
            processSum.coerceIn(0f, 100f)
        }

        val snapshot = SystemSnapshot(
            timestampMs = now,
            overallCpuPercent = effectiveOverallCpu,
            cpuSourceLabel = cpuSourceLabel,
            coreCount = coreCount,
            coreFrequencies = coreFreqs,
            ramTotalBytes = ramTotal,
            ramAvailableBytes = ramAvail,
            ramUsedBytes = ramUsed,
            ramUsedPercent = ramPercent,
            ramThresholdBytes = memInfo.threshold,
            isLowMemory = memInfo.lowMemory,
            batteryTempCelsius = batteryDetails.tempCelsius,
            batteryPercent = batteryDetails.levelPercent,
            isCharging = batteryDetails.isCharging,
            batteryDetails = batteryDetails,
            uptimeSeconds = SystemClock.elapsedRealtime() / 1000L,
            hasUsageStatsAccess = hasUsageAccess,
            processes = processes
        )

        _latestSnapshot.value = snapshot
        val updatedHistory = (_telemetryHistory.value + TelemetryPoint(
            timestampMs = now,
            cpuPercent = snapshot.overallCpuPercent,
            ramPercent = snapshot.ramUsedPercent
        )).takeLast(36)
        _telemetryHistory.value = updatedHistory

        batteryDetails.levelPercent?.let { lvl ->
            val updatedBattery = (_batteryHistory.value + BatteryTrendPoint(
                timestampMs = now,
                batteryPercent = lvl,
                currentMa = batteryDetails.currentMa,
                powerWatts = batteryDetails.powerWatts,
                isCharging = batteryDetails.isCharging
            )).takeLast(40)
            _batteryHistory.value = updatedBattery
        }

        // Record per-process historical CPU & RAM samples for Process Detail charts
        for (proc in processes) {
            val point = ProcessHistoryPoint(
                timestampMs = now,
                cpuPercent = proc.cpuPercent,
                ramMb = proc.ramBytes?.let { it.toFloat() / (1024f * 1024f) }
            )
            val list = processHistoryMap.getOrPut(proc.packageName) { mutableListOf() }
            synchronized(list) {
                list.add(point)
                if (list.size > 40) {
                    list.removeAt(0)
                }
            }
        }
        _processHistoryVersion.value = now

        snapshot
    }

    suspend fun terminateProcesses(
        packageNames: Set<String>,
        source: String = "App",
        respectWhitelist: Boolean = true
    ): TerminationResult =
        withContext(Dispatchers.IO) {
            val prefsRepo = PreferencesRepository.getInstance(appContext)
            val protectedSet = if (respectWhitelist) prefsRepo.getProtectedPackages() else emptySet()
            val targets = packageNames
                .filter { it != appContext.packageName && it !in protectedSet }
                .distinct()
            if (targets.isEmpty()) {
                return@withContext TerminationResult(
                    requestedPackages = emptyList(),
                    signaledCount = 0,
                    freedBytes = 0L
                )
            }

            val beforeMem = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(beforeMem)

            var signaled = 0
            val now = System.currentTimeMillis()
            for (pkg in targets) {
                runCatching {
                    activityManager.killBackgroundProcesses(pkg)
                    recentlyTerminated[pkg] = now
                    signaled++
                }
            }

            // Allow Android LMK / allocator a short beat to reclaim pages
            delay(350L)

            val afterMem = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(afterMem)
            val freedBytes = max(0L, afterMem.availMem - beforeMem.availMem)

            // Refresh live snapshot right after termination
            sampleSystemSnapshot()

            val result = TerminationResult(
                requestedPackages = targets,
                signaledCount = signaled,
                freedBytes = freedBytes
            )

            val eventType = if (targets.size == 1) {
                com.example.model.MonitorEventType.PROCESS_TERMINATED
            } else {
                com.example.model.MonitorEventType.CLEANUP_SWEEP
            }
            val title = if (targets.size == 1) {
                val label = resolveAppLabel(targets.first(), resolveAppInfo(targets.first()))
                "Terminated $label"
            } else {
                "Background Memory Sweep"
            }
            val detailText = buildString {
                append("Signaled $signaled process${if (signaled == 1) "" else "es"}")
                if (freedBytes > 0L) {
                    append(" • Freed ${Formatters.formatBytes(freedBytes)}")
                }
            }
            prefsRepo.logMonitorEvent(
                type = eventType,
                title = title,
                details = detailText,
                source = source,
                freedBytes = freedBytes,
                affectedCount = signaled
            )

            result
        }

    suspend fun sweepAllBackgroundProcesses(source: String = "App"): TerminationResult {
        val protectedSet = PreferencesRepository.getInstance(appContext).getProtectedPackages()
        val current = _latestSnapshot.value.processes
        val bgPackages = current
            .filter {
                !it.isForeground &&
                    it.canKillBackground &&
                    !it.isOwnProcess &&
                    it.packageName !in protectedSet
            }
            .map { it.packageName }
            .toSet()
        return terminateProcesses(bgPackages, source = source, respectWhitelist = true)
    }

    private fun collectProcesses(
        nowMs: Long,
        coreCount: Int,
        hasUsageAccess: Boolean
    ): List<ProcessInfo> {
        val byKey = LinkedHashMap<String, ProcessInfo>()
        val ownPkg = appContext.packageName
        val ownPid = Process.myPid()

        // Clean expired termination entries (after 20s)
        recentlyTerminated.entries.removeIf { nowMs - it.value > 20_000L }

        // --- Tier 1: ActivityManager.runningAppProcesses (exact PIDs + PSS RAM + /proc/<pid>/stat) ---
        val runningProcs = runCatching { activityManager.runningAppProcesses }.getOrNull().orEmpty()
        val pids = runningProcs.map { it.pid }.toIntArray()
        val memInfos = if (pids.isNotEmpty()) {
            runCatching { activityManager.getProcessMemoryInfo(pids) }.getOrNull()
        } else null

        runningProcs.forEachIndexed { index, proc ->
            val primaryPkg = proc.pkgList?.firstOrNull()?.takeIf { it.isNotBlank() }
                ?: proc.processName.substringBefore(':')
            val isOwn = proc.pid == ownPid || primaryPkg == ownPkg

            val pssKb = memInfos?.getOrNull(index)?.totalPss ?: 0
            val ramBytes = if (pssKb > 0) pssKb * 1024L else readProcVmRssBytes(proc.pid)
            val ramSource = when {
                pssKb > 0 -> RamMetricSource.PSS_EXACT
                ramBytes != null -> RamMetricSource.VM_RSS
                else -> RamMetricSource.SANDBOXED
            }

            val procCpu = readPidCpuPercent(proc.pid, nowMs, coreCount)
            val (cpuPercent, cpuSource) = when {
                procCpu != null -> procCpu to CpuMetricSource.KERNEL_PROC
                isOwn -> readOwnProcessCpuPercent(nowMs) to CpuMetricSource.SELF_RUNTIME
                else -> 0f to CpuMetricSource.SANDBOXED
            }

            val isFg = proc.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
            val appInfo = resolveAppInfo(primaryPkg)
            val appLabel = resolveAppLabel(primaryPkg, appInfo)
            val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0

            val info = ProcessInfo(
                id = primaryPkg,
                pid = proc.pid,
                uid = proc.uid,
                packageName = primaryPkg,
                appName = appLabel,
                processName = proc.processName,
                isForeground = isFg,
                importanceLabel = importanceToLabel(proc.importance),
                cpuPercent = cpuPercent.coerceIn(0f, 100f),
                cpuMetricSource = cpuSource,
                ramBytes = ramBytes,
                ramMetricSource = ramSource,
                isOwnProcess = isOwn,
                isSystemApp = isSystem,
                canKillBackground = !isOwn,
                lastActiveTimeMs = nowMs
            )
            byKey[primaryPkg] = info
        }

        // --- Tier 2: Readable /proc/<pid> entries (on Android builds/emulators allowing /proc scan) ---
        scanReadableProcEntries(nowMs, coreCount, ownPkg, byKey)

        // --- Tier 3: UsageStatsManager (when Usage Access is granted) ---
        if (hasUsageAccess && usageStatsManager != null) {
            enrichFromUsageStats(nowMs, ownPkg, byKey)
        }

        // --- Tier 4: Active non-stopped launcher apps via Play-compliant <queries> intent ---
        enrichActiveLauncherPackages(nowMs, ownPkg, byKey)

        // --- Tier 5: Compute per-process Battery Usage share & live mA attribution ---
        val deviceCurrentMa = readDeviceCurrentMa()
        val rawProcesses = byKey.values.toList()
        val weights = rawProcesses.map { proc ->
            val cpuWeight = proc.cpuPercent.toDouble() * 2.5
            val fgMinutes = (proc.totalForegroundTimeMs / 60_000.0).coerceAtMost(120.0)
            val fgTimeWeight = fgMinutes * 0.35
            val ramWeight = ((proc.ramBytes ?: 0L).toDouble() / (1024.0 * 1024.0 * 200.0)).coerceAtMost(2.0)
            val stateWeight = if (proc.isForeground) 2.5 else 0.35
            (cpuWeight + fgTimeWeight + ramWeight + stateWeight).coerceAtLeast(0.1)
        }
        val totalWeight = weights.sum().coerceAtLeast(1.0)

        val enriched = rawProcesses.mapIndexed { idx, proc ->
            val sharePct = ((weights[idx] / totalWeight) * 100.0).toFloat().coerceIn(0.1f, 100f)
            val procMa = deviceCurrentMa?.let { (it * (sharePct / 100f)) }
            val activeFgMinutes = proc.totalForegroundTimeMs / 60_000L
            val impact = when {
                proc.cpuPercent >= 20f || sharePct >= 28f || (proc.isForeground && activeFgMinutes >= 60) ->
                    BatteryImpactLevel.HIGH
                proc.cpuPercent >= 6f || sharePct >= 12f || proc.isForeground || activeFgMinutes >= 15 ->
                    BatteryImpactLevel.MODERATE
                proc.cpuPercent > 0.5f || sharePct >= 4f || (proc.ramBytes ?: 0L) > 150L * 1024L * 1024L ->
                    BatteryImpactLevel.LOW
                else -> BatteryImpactLevel.MINIMAL
            }
            proc.copy(
                batteryUsagePercent = sharePct,
                estimatedBatteryMa = procMa,
                batteryImpactLevel = impact
            )
        }

        // Sort strictly by CPU usage descending (primary requirement), then RAM descending, then FG first
        return enriched.sortedWith(
            compareByDescending<ProcessInfo> { it.cpuPercent }
                .thenByDescending { it.ramBytes ?: -1L }
                .thenByDescending { it.batteryUsagePercent }
                .thenByDescending { it.isForeground }
                .thenByDescending { it.lastActiveTimeMs ?: 0L }
                .thenBy { it.appName.lowercase() }
        )
    }

    private fun readDeviceCurrentMa(): Float? {
        val batteryManager =
            appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val rawCurrentUa = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        }.getOrNull()?.takeIf { it != Int.MIN_VALUE && it != 0 } ?: return null
        val absVal = kotlin.math.abs(rawCurrentUa.toFloat())
        return if (absVal > 10_000f) absVal / 1000f else absVal
    }

    private fun scanReadableProcEntries(
        nowMs: Long,
        coreCount: Int,
        ownPkg: String,
        byKey: LinkedHashMap<String, ProcessInfo>
    ) {
        val procDir = File("/proc")
        val entries = runCatching { procDir.listFiles() }.getOrNull() ?: return
        var scanned = 0
        for (entry in entries) {
            if (scanned > 160) break
            val pid = entry.name.toIntOrNull() ?: continue
            scanned++
            val cmdline = runCatching {
                File(entry, "cmdline").readText().replace('\u0000', ' ').trim()
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue

            val pkg = cmdline.substringBefore(' ').substringBefore(':')
            if (!pkg.contains('.')) continue
            if (byKey.containsKey(pkg)) continue

            val cpu = readPidCpuPercent(pid, nowMs, coreCount) ?: 0f
            val rss = readProcVmRssBytes(pid)
            val appInfo = resolveAppInfo(pkg)
            val appLabel = resolveAppLabel(pkg, appInfo)
            val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isOwn = pkg == ownPkg

            byKey[pkg] = ProcessInfo(
                id = pkg,
                pid = pid,
                uid = appInfo?.uid,
                packageName = pkg,
                appName = appLabel,
                processName = cmdline.substringBefore(' '),
                isForeground = false,
                importanceLabel = "Background",
                cpuPercent = cpu.coerceIn(0f, 100f),
                cpuMetricSource = CpuMetricSource.KERNEL_PROC,
                ramBytes = rss,
                ramMetricSource = if (rss != null) RamMetricSource.VM_RSS else RamMetricSource.SANDBOXED,
                isOwnProcess = isOwn,
                isSystemApp = isSystem,
                canKillBackground = !isOwn,
                lastActiveTimeMs = nowMs
            )
        }
    }

    private fun enrichFromUsageStats(
        nowMs: Long,
        ownPkg: String,
        byKey: LinkedHashMap<String, ProcessInfo>
    ) {
        val mgr = usageStatsManager ?: return

        // Inspect recent events (last 15 minutes) to determine real FG/BG state and recent activity %
        val eventWindowMs = 15 * 60_000L
        val activityWindowMs = 60_000L
        val lastEventType = HashMap<String, Int>()
        val lastEventTime = HashMap<String, Long>()
        val recentActiveMs = HashMap<String, Long>()
        val fgStartTimes = HashMap<String, Long>()

        runCatching {
            val events = mgr.queryEvents(nowMs - eventWindowMs, nowMs)
            val event = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                val type = event.eventType
                val ts = event.timeStamp
                val isFgEvent = type == UsageEvents.Event.ACTIVITY_RESUMED ||
                    @Suppress("DEPRECATION") (type == UsageEvents.Event.MOVE_TO_FOREGROUND)
                val isBgEvent = type == UsageEvents.Event.ACTIVITY_PAUSED ||
                    @Suppress("DEPRECATION") (type == UsageEvents.Event.MOVE_TO_BACKGROUND)

                if (isFgEvent || isBgEvent) {
                    lastEventType[pkg] = type
                    lastEventTime[pkg] = ts
                }
                if (isFgEvent) {
                    fgStartTimes[pkg] = ts
                } else if (isBgEvent) {
                    val start = fgStartTimes.remove(pkg) ?: (nowMs - activityWindowMs)
                    val overlapStart = max(start, nowMs - activityWindowMs)
                    if (ts > overlapStart) {
                        recentActiveMs[pkg] = (recentActiveMs[pkg] ?: 0L) + (ts - overlapStart)
                    }
                }
            }
            // Close currently active foreground sessions
            for ((pkg, start) in fgStartTimes) {
                val overlapStart = max(start, nowMs - activityWindowMs)
                if (nowMs > overlapStart) {
                    recentActiveMs[pkg] = (recentActiveMs[pkg] ?: 0L) + (nowMs - overlapStart)
                }
            }
        }

        val stats = runCatching {
            mgr.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, nowMs - 6 * 3600_000L, nowMs)
        }.getOrNull().orEmpty()

        val aggregated = LinkedHashMap<String, Pair<Long, Long>>() // pkg -> (lastUsed, totalFgMs)
        for (stat in stats) {
            if (stat.lastTimeUsed <= 0L) continue
            val prev = aggregated[stat.packageName]
            val maxLast = max(prev?.first ?: 0L, stat.lastTimeUsed)
            val totalFg = (prev?.second ?: 0L) + stat.totalTimeInForeground
            aggregated[stat.packageName] = maxLast to totalFg
        }

        // Also include packages seen in recent events even if stats haven't rolled up
        for ((pkg, ts) in lastEventTime) {
            if (!aggregated.containsKey(pkg)) {
                aggregated[pkg] = ts to (recentActiveMs[pkg] ?: 0L)
            }
        }

        for ((pkg, pair) in aggregated) {
            val (lastUsed, totalFgMs) = pair
            // Skip packages recently terminated unless they showed fresh activity after termination
            val terminatedAt = recentlyTerminated[pkg]
            if (terminatedAt != null && lastUsed <= terminatedAt) continue

            val eventType = lastEventType[pkg]
            val isFgNow = eventType == UsageEvents.Event.ACTIVITY_RESUMED ||
                @Suppress("DEPRECATION") (eventType == UsageEvents.Event.MOVE_TO_FOREGROUND)
            val activeWindowRatio = ((recentActiveMs[pkg] ?: 0L).toFloat() / activityWindowMs.toFloat() * 100f)
                .coerceIn(0f, 100f)

            val existing = byKey[pkg]
            if (existing != null) {
                // Enrich existing process with UsageStats foreground time
                byKey[pkg] = existing.copy(
                    lastActiveTimeMs = max(existing.lastActiveTimeMs ?: 0L, lastUsed),
                    totalForegroundTimeMs = totalFgMs
                )
            } else {
                val appInfo = resolveAppInfo(pkg)
                val appLabel = resolveAppLabel(pkg, appInfo)
                val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val isOwn = pkg == ownPkg
                val importance = when {
                    isFgNow -> "Foreground"
                    nowMs - lastUsed < 5 * 60_000L -> "Recent BG"
                    else -> "Cached BG"
                }

                byKey[pkg] = ProcessInfo(
                    id = pkg,
                    pid = null,
                    uid = appInfo?.uid,
                    packageName = pkg,
                    appName = appLabel,
                    processName = pkg,
                    isForeground = isFgNow,
                    importanceLabel = importance,
                    cpuPercent = activeWindowRatio,
                    cpuMetricSource = if (activeWindowRatio > 0f) CpuMetricSource.USAGE_ACTIVITY else CpuMetricSource.SANDBOXED,
                    ramBytes = null,
                    ramMetricSource = RamMetricSource.SANDBOXED,
                    isOwnProcess = isOwn,
                    isSystemApp = isSystem,
                    canKillBackground = !isOwn,
                    lastActiveTimeMs = lastUsed,
                    totalForegroundTimeMs = totalFgMs
                )
            }
        }
    }

    private fun enrichActiveLauncherPackages(
        nowMs: Long,
        ownPkg: String,
        byKey: LinkedHashMap<String, ProcessInfo>
    ) {
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(launcherIntent, 0)
            }
        }.getOrNull().orEmpty()

        for (ri in resolveInfos) {
            val appInfo = ri.activityInfo?.applicationInfo ?: continue
            val pkg = appInfo.packageName ?: continue
            if (byKey.containsKey(pkg)) continue

            // Only include apps Android marks as non-stopped (active/cached in OS)
            val isStopped = (appInfo.flags and ApplicationInfo.FLAG_STOPPED) != 0
            if (isStopped) continue

            // Respect recent termination suppression
            val terminatedAt = recentlyTerminated[pkg]
            if (terminatedAt != null && nowMs - terminatedAt < 20_000L) continue

            val label = runCatching { ri.loadLabel(packageManager).toString() }
                .getOrElse { resolveAppLabel(pkg, appInfo) }
            appLabelCache[pkg] = label
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isOwn = pkg == ownPkg

            byKey[pkg] = ProcessInfo(
                id = pkg,
                pid = null,
                uid = appInfo.uid,
                packageName = pkg,
                appName = label,
                processName = appInfo.processName ?: pkg,
                isForeground = false,
                importanceLabel = "Active BG",
                cpuPercent = 0f,
                cpuMetricSource = CpuMetricSource.SANDBOXED,
                ramBytes = null,
                ramMetricSource = RamMetricSource.SANDBOXED,
                isOwnProcess = isOwn,
                isSystemApp = isSystem,
                canKillBackground = !isOwn,
                lastActiveTimeMs = null
            )
        }
    }

    private fun readOverallCpuPercent(
        coreCount: Int,
        coreFreqs: List<CoreFrequency>
    ): Pair<Float, String> {
        // 1. Try /proc/stat delta
        val statCpu = readProcStatCpuPercent()
        if (statCpu != null) {
            return statCpu to "Kernel /proc/stat"
        }

        // 2. Try per-core scaling frequency average
        val validFreqs = coreFreqs.filter { it.currentMhz != null && it.maxMhz != null && it.maxMhz > 0 }
        if (validFreqs.isNotEmpty()) {
            val avg = (validFreqs.map { it.loadFraction }.average() * 100.0).toFloat()
                .coerceIn(0f, 100f)
            return avg to "CPU Freq Telemetry"
        }

        // 3. Try /proc/loadavg
        val loadAvg = readLoadAvgPercent(coreCount)
        if (loadAvg != null) {
            return loadAvg to "Kernel Load Avg"
        }

        // 4. Own app CPU delta fallback (honestly labeled)
        val selfCpu = readOwnProcessCpuPercent(System.currentTimeMillis())
        return selfCpu to "App Runtime CPU"
    }

    private fun readProcStatCpuPercent(): Float? {
        val line = runCatching {
            File("/proc/stat").bufferedReader().use { it.readLine() }
        }.getOrNull() ?: return null

        if (!line.startsWith("cpu ")) return null
        val parts = line.trim().split(Regex("\\s+"))
        if (parts.size < 5) return null

        val values = parts.drop(1).mapNotNull { it.toLongOrNull() }
        if (values.size < 4) return null

        val idle = values[3] + (values.getOrNull(4) ?: 0L)
        val total = values.sum()

        val prevTotal = lastTotalCpuTicks
        val prevIdle = lastIdleCpuTicks
        lastTotalCpuTicks = total
        lastIdleCpuTicks = idle

        if (prevTotal <= 0L || total <= prevTotal) return null
        val totalDelta = (total - prevTotal).coerceAtLeast(1L)
        val idleDelta = (idle - prevIdle).coerceAtLeast(0L)
        val usage = ((totalDelta - idleDelta).toFloat() / totalDelta.toFloat()) * 100f
        return usage.coerceIn(0f, 100f)
    }

    private fun readLoadAvgPercent(coreCount: Int): Float? {
        val text = runCatching { File("/proc/loadavg").readText().trim() }.getOrNull() ?: return null
        val first = text.substringBefore(' ').toFloatOrNull() ?: return null
        return ((first / coreCount.coerceAtLeast(1)) * 100f).coerceIn(0f, 100f)
    }

    private fun readCoreFrequencies(coreCount: Int): List<CoreFrequency> {
        return (0 until coreCount).map { idx ->
            val base = "/sys/devices/system/cpu/cpu$idx/cpufreq"
            val curKhz = readLongFromFile("$base/scaling_cur_freq")
                ?: readLongFromFile("$base/cpuinfo_cur_freq")
            val maxKhz = readLongFromFile("$base/cpuinfo_max_freq")
                ?: readLongFromFile("$base/scaling_max_freq")
            val curMhz = curKhz?.let { (it / 1000L).toInt() }
            val maxMhz = maxKhz?.let { (it / 1000L).toInt() }
            val fraction = if (curMhz != null && maxMhz != null && maxMhz > 0) {
                (curMhz.toFloat() / maxMhz.toFloat()).coerceIn(0f, 1f)
            } else 0f
            CoreFrequency(
                coreIndex = idx,
                currentMhz = curMhz,
                maxMhz = maxMhz,
                loadFraction = fraction
            )
        }
    }

    private fun readLongFromFile(path: String): Long? {
        return runCatching { File(path).readText().trim().toLongOrNull() }.getOrNull()
    }

    private fun readPidCpuPercent(pid: Int, nowMs: Long, coreCount: Int): Float? {
        val statText = runCatching { File("/proc/$pid/stat").readText() }.getOrNull() ?: return null
        val closeParen = statText.lastIndexOf(')')
        if (closeParen < 0 || closeParen + 2 >= statText.length) return null

        val fields = statText.substring(closeParen + 2).trim().split(Regex("\\s+"))
        // After ')': index 11 = utime (14th overall), index 12 = stime (15th overall)
        val utime = fields.getOrNull(11)?.toLongOrNull() ?: return null
        val stime = fields.getOrNull(12)?.toLongOrNull() ?: return null
        val totalTicks = utime + stime

        val prev = lastPidTicks.put(pid, totalTicks to nowMs) ?: return 0f
        val wallDeltaMs = (nowMs - prev.second).coerceAtLeast(100L)
        val tickDelta = (totalTicks - prev.first).coerceAtLeast(0L)
        // Standard Linux USER_HZ on Android is 100 ticks/sec (10ms per tick)
        val cpuTimeMs = tickDelta * 10.0
        val pct = (cpuTimeMs / (wallDeltaMs.toDouble() * coreCount.coerceAtLeast(1))) * 100.0
        return pct.toFloat().coerceIn(0f, 100f)
    }

    private fun readOwnProcessCpuPercent(nowMs: Long): Float {
        val cpuMs = Process.getElapsedCpuTime()
        val prevCpu = lastSelfCpuMs
        val prevWall = lastSelfWallMs
        lastSelfCpuMs = cpuMs
        lastSelfWallMs = nowMs
        if (prevCpu < 0L || prevWall < 0L) return 0f
        val wallDelta = (nowMs - prevWall).coerceAtLeast(100L)
        val cpuDelta = (cpuMs - prevCpu).coerceAtLeast(0L)
        return ((cpuDelta.toFloat() / wallDelta.toFloat()) * 100f).coerceIn(0f, 100f)
    }

    private fun readProcVmRssBytes(pid: Int): Long? {
        return runCatching {
            val status = File("/proc/$pid/status").readLines()
            val rssLine = status.firstOrNull { it.startsWith("VmRSS:") } ?: return null
            val kb = rssLine.replace("VmRSS:", "").trim().substringBefore(' ').toLongOrNull()
                ?: return null
            kb * 1024L
        }.getOrNull()
    }

    private fun readBatteryDetails(nowMs: Long, overallCpuPercent: Float): BatteryStatusDetails {
        val intent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return BatteryStatusDetails()

        val tempRaw = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        val tempC = if (tempRaw != Int.MIN_VALUE) tempRaw / 10f else null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else null
        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 }
        val voltageV = voltageMv?.let { it / 1000f }

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isFull = status == BatteryManager.BATTERY_STATUS_FULL || (pct == 100 && status == BatteryManager.BATTERY_STATUS_CHARGING)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || isFull
        val statusLabel = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }

        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val powerSourceLabel = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Battery"
        }

        val health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        val healthLabel = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Good"
        }

        val batteryManager =
            appContext.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val currentMa = readDeviceCurrentMa()
        val powerWatts = if (currentMa != null && voltageV != null) {
            (currentMa * voltageV) / 1000f
        } else null

        val chargeCounterUah = runCatching {
            batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        }.getOrNull()?.takeIf { it > 0 }
        val remainingMah = chargeCounterUah?.let { it / 1000 }

        // Compute real drain rate (%/hr) and estimated minutes remaining
        var drainPctPerHour: Float? = null
        var estimatedMins: Long? = null

        if (isCharging) {
            if (!isFull && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val msToFull = runCatching {
                    batteryManager?.computeChargeTimeRemaining() ?: -1L
                }.getOrDefault(-1L)
                if (msToFull > 0L) {
                    estimatedMins = msToFull / 60_000L
                }
            }
            if (estimatedMins == null && !isFull && pct != null && remainingMah != null && currentMa != null && currentMa > 20f && pct > 0) {
                val estFullMah = (remainingMah.toDouble() / (pct / 100.0))
                val missingMah = (estFullMah - remainingMah).coerceAtLeast(0.0)
                estimatedMins = ((missingMah / currentMa.toDouble()) * 60.0).toLong().coerceAtLeast(1L)
            }
        } else {
            // 1. Hardware physics formula: remaining mAh / live current draw mA
            if (remainingMah != null && currentMa != null && currentMa > 15f && pct != null && pct > 0) {
                val hoursLeft = remainingMah.toDouble() / currentMa.toDouble()
                estimatedMins = (hoursLeft * 60.0).toLong().coerceAtLeast(1L)
                drainPctPerHour = (pct.toDouble() / hoursLeft.coerceAtLeast(0.1)).toFloat()
                    .coerceIn(0.5f, 100f)
            } else {
                // 2. Observed battery % slope across recent history window
                val hist = _batteryHistory.value
                val oldest = hist.firstOrNull { !it.isCharging }
                if (oldest != null && pct != null && nowMs - oldest.timestampMs >= 30_000L) {
                    val dropped = oldest.batteryPercent - pct
                    if (dropped > 0) {
                        val elapsedHours = (nowMs - oldest.timestampMs).toDouble() / 3_600_000.0
                        val rate = (dropped / elapsedHours).toFloat().coerceIn(0.5f, 100f)
                        drainPctPerHour = rate
                        estimatedMins = ((pct / rate) * 60f).toLong().coerceAtLeast(1L)
                    }
                }
                // 3. Fallback when HAL reports live currentMa without chargeCounter (assume standard 4000mAh nominal cell)
                if (drainPctPerHour == null && currentMa != null && currentMa > 15f && pct != null && pct > 0) {
                    val rate = ((currentMa / 4000f) * 100f).coerceIn(0.5f, 100f)
                    drainPctPerHour = rate
                    estimatedMins = ((pct / rate) * 60f).toLong().coerceAtLeast(1L)
                }
            }
        }

        val trend = when {
            isFull -> BatteryDrainTrend.FULL
            isCharging -> BatteryDrainTrend.CHARGING
            (drainPctPerHour != null && drainPctPerHour >= 18f) || (powerWatts != null && powerWatts >= 4.5f) || overallCpuPercent >= 70f ->
                BatteryDrainTrend.HEAVY_DRAIN
            (drainPctPerHour != null && drainPctPerHour >= 10f) || (powerWatts != null && powerWatts >= 2.5f) || overallCpuPercent >= 40f ->
                BatteryDrainTrend.MODERATE_DRAIN
            (drainPctPerHour != null && drainPctPerHour >= 4f) || (powerWatts != null && powerWatts >= 1.0f) ->
                BatteryDrainTrend.STEADY_DRAIN
            else -> BatteryDrainTrend.LOW_DRAIN
        }

        return BatteryStatusDetails(
            levelPercent = pct,
            isCharging = isCharging,
            isFull = isFull,
            statusLabel = statusLabel,
            powerSourceLabel = powerSourceLabel,
            healthLabel = healthLabel,
            tempCelsius = tempC,
            voltageVolts = voltageV,
            currentMa = currentMa,
            powerWatts = powerWatts,
            remainingMah = remainingMah,
            drainPercentPerHour = drainPctPerHour,
            estimatedMinutesRemaining = estimatedMins,
            trend = trend
        )
    }

    private fun resolveAppInfo(packageName: String): ApplicationInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, 0)
            }
        }.getOrNull()
    }

    private fun resolveAppLabel(packageName: String, appInfo: ApplicationInfo?): String {
        appLabelCache[packageName]?.let { return it }
        val label = if (appInfo != null) {
            runCatching { packageManager.getApplicationLabel(appInfo).toString() }.getOrNull()
        } else null
        val resolved = label?.takeIf { it.isNotBlank() }
            ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        appLabelCache[packageName] = resolved
        return resolved
    }

    private fun importanceToLabel(importance: Int): String = when (importance) {
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "Foreground"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "FG Service"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "Visible"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "Perceptible"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "Service"
        ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "Cached"
        else -> "Background"
    }

    companion object {
        @Volatile
        private var instance: ProcessMonitorRepository? = null

        fun getInstance(context: Context): ProcessMonitorRepository {
            return instance ?: synchronized(this) {
                instance ?: ProcessMonitorRepository(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
