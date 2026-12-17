package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.Formatters
import com.example.data.PreferencesRepository
import com.example.data.ProcessMonitorRepository
import com.example.model.CpuMetricSource
import com.example.model.ProcessInfo
import com.example.model.SystemSnapshot
import com.example.model.UserPreferences
import com.example.widget.ProcPulseWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

class ProcessMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private lateinit var repository: ProcessMonitorRepository
    private lateinit var prefsRepository: PreferencesRepository
    private lateinit var notificationManager: NotificationManager
    private var lastStatusNote: String? = null
    private val lastAlertSentMs = ConcurrentHashMap<String, Long>()

    override fun onCreate() {
        super.onCreate()
        repository = ProcessMonitorRepository.getInstance(this)
        prefsRepository = PreferencesRepository.getInstance(this)
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    prefsRepository.setShadeMonitorEnabled(false)
                }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_REFRESH -> {
                startForegroundInternal(repository.latestSnapshot.value)
                serviceScope.launch {
                    lastStatusNote = null
                    val snap = repository.sampleSystemSnapshot()
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(snap))
                    ProcPulseWidgetProvider.pushSnapshotToAllWidgets(this@ProcessMonitorService, snap)
                }
                startMonitoringLoopIfNeeded()
                return START_STICKY
            }

            ACTION_FREE_RAM -> {
                startForegroundInternal(repository.latestSnapshot.value)
                serviceScope.launch {
                    val result = repository.sweepAllBackgroundProcesses(source = "Shade")
                    lastStatusNote = if (result.freedBytes > 0L) {
                        "Freed ${Formatters.formatBytes(result.freedBytes)} (${result.signaledCount} procs)"
                    } else {
                        "Signaled ${result.signaledCount} background proc(s)"
                    }
                    val snap = repository.latestSnapshot.value
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(snap))
                    ProcPulseWidgetProvider.pushSnapshotToAllWidgets(this@ProcessMonitorService, snap)
                }
                startMonitoringLoopIfNeeded()
                return START_STICKY
            }

            ACTION_TERMINATE_PACKAGE -> {
                val targetPkg = intent.getStringExtra(EXTRA_PACKAGE_NAME)
                val alertNotifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
                if (alertNotifId > 0) {
                    notificationManager.cancel(alertNotifId)
                }
                if (isServiceRunning) {
                    startForegroundInternal(repository.latestSnapshot.value)
                }
                if (!targetPkg.isNullOrBlank()) {
                    serviceScope.launch {
                        val result = repository.terminateProcesses(
                            packageNames = setOf(targetPkg),
                            source = "Shade",
                            respectWhitelist = false
                        )
                        lastStatusNote = if (result.freedBytes > 0L) {
                            "Terminated $targetPkg • Freed ${Formatters.formatBytes(result.freedBytes)}"
                        } else {
                            "Signaled $targetPkg to terminate"
                        }
                        val snap = repository.latestSnapshot.value
                        if (isServiceRunning) {
                            notificationManager.notify(NOTIFICATION_ID, buildNotification(snap))
                        }
                        ProcPulseWidgetProvider.pushSnapshotToAllWidgets(
                            this@ProcessMonitorService,
                            snap
                        )
                    }
                }
                return if (isServiceRunning) START_STICKY else START_NOT_STICKY
            }

            else -> {
                isServiceRunning = true
                startForegroundInternal(repository.latestSnapshot.value)
                startMonitoringLoopIfNeeded()
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        isServiceRunning = false
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundInternal(snapshot: SystemSnapshot) {
        val notification = buildNotification(snapshot)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startMonitoringLoopIfNeeded() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            var tick = 0
            while (isActive) {
                val prefs = runCatching {
                    prefsRepository.preferencesFlow.first()
                }.getOrDefault(UserPreferences())
                val interval = prefs.refreshIntervalMs.coerceAtLeast(2000L)

                val snap = repository.sampleSystemSnapshot()
                notificationManager.notify(NOTIFICATION_ID, buildNotification(snap))

                if (prefs.thresholdAlertsEnabled) {
                    evaluateProcessThresholds(snap, prefs)
                }

                if (tick % 3 == 0) {
                    ProcPulseWidgetProvider.pushSnapshotToAllWidgets(this@ProcessMonitorService, snap)
                }
                if (tick % 5 == 0) {
                    lastStatusNote = null
                }
                tick++
                delay(interval)
            }
        }
    }

    private suspend fun evaluateProcessThresholds(snapshot: SystemSnapshot, prefs: UserPreferences) {
        val now = System.currentTimeMillis()
        val cpuLimit = prefs.cpuAlertThresholdPercent.toFloat()
        val ramLimitBytes = prefs.ramAlertThresholdMb.toLong() * 1024L * 1024L

        for (proc in snapshot.processes) {
            if (proc.isOwnProcess || proc.packageName in prefs.protectedPackages) continue
            val cpuBreached = proc.cpuMetricSource != CpuMetricSource.SANDBOXED &&
                proc.cpuPercent >= cpuLimit
            val ramBreached = proc.ramBytes != null && proc.ramBytes >= ramLimitBytes

            if (!cpuBreached && !ramBreached) continue

            val lastSent = lastAlertSentMs[proc.packageName] ?: 0L
            if (now - lastSent < ALERT_COOLDOWN_MS) continue

            lastAlertSentMs[proc.packageName] = now
            val reasons = buildList {
                if (cpuBreached) {
                    add("CPU ${Formatters.formatPercent(proc.cpuPercent)} (>${prefs.cpuAlertThresholdPercent}%)")
                }
                if (ramBreached && proc.ramBytes != null) {
                    add("RAM ${Formatters.formatBytes(proc.ramBytes)} (>${prefs.ramAlertThresholdMb} MB)")
                }
            }.joinToString(" • ")

            prefsRepository.logMonitorEvent(
                type = com.example.model.MonitorEventType.THRESHOLD_ALERT,
                title = "Threshold Alert: ${proc.appName}",
                details = reasons,
                source = "Monitor",
                affectedCount = 1
            )
            postThresholdAlert(proc, reasons)
        }
    }

    private fun postThresholdAlert(
        process: ProcessInfo,
        reasons: String
    ) {
        val alertId = ALERT_NOTIFICATION_BASE_ID + abs(process.packageName.hashCode() % 500)

        val inspectIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_INSPECT_PACKAGE, process.packageName)
        }
        val inspectPending = PendingIntent.getActivity(
            this,
            alertId,
            inspectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val terminateIntent = Intent(this, ProcessMonitorService::class.java).apply {
            action = ACTION_TERMINATE_PACKAGE
            putExtra(EXTRA_PACKAGE_NAME, process.packageName)
            putExtra(EXTRA_NOTIFICATION_ID, alertId)
        }
        val terminatePending = PendingIntent.getService(
            this,
            alertId + 1000,
            terminateIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alertNotification = NotificationCompat.Builder(this, CHANNEL_ALERTS_ID)
            .setSmallIcon(R.drawable.ic_stat_procpulse)
            .setContentTitle("Threshold Alert: ${process.appName}")
            .setContentText(reasons)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$reasons\nTap Terminate to stop this background process and reclaim memory.")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(inspectPending)
            .addAction(0, "Terminate Process", terminatePending)
            .build()

        notificationManager.notify(alertId, alertNotification)
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val shadeChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            val alertChannel = NotificationChannel(
                CHANNEL_ALERTS_ID,
                "Process Threshold Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a running process exceeds configured CPU or RAM thresholds."
            }
            notificationManager.createNotificationChannel(shadeChannel)
            notificationManager.createNotificationChannel(alertChannel)
        }
    }

    private fun buildNotification(snapshot: SystemSnapshot): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            200,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshPending = PendingIntent.getService(
            this,
            201,
            Intent(this, ProcessMonitorService::class.java).apply { action = ACTION_REFRESH },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val freeRamPending = PendingIntent.getService(
            this,
            202,
            Intent(this, ProcessMonitorService::class.java).apply { action = ACTION_FREE_RAM },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            203,
            Intent(this, ProcessMonitorService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cpuText = Formatters.formatPercent(snapshot.overallCpuPercent)
        val ramUsed = Formatters.formatBytesCompact(snapshot.ramUsedBytes)
        val ramTotal = Formatters.formatBytesCompact(snapshot.ramTotalBytes)
        val title = "CPU $cpuText  •  RAM $ramUsed / $ramTotal (${Formatters.formatPercent(snapshot.ramUsedPercent)})"

        val topProcess = snapshot.processes.firstOrNull()
        val collapsedSub = lastStatusNote
            ?: if (topProcess != null) {
                "Top: ${topProcess.appName} • ${snapshot.processes.size} active (pull down for list)"
            } else {
                "Pull down to monitor active processes"
            }

        val inboxStyle = NotificationCompat.InboxStyle()
            .setBigContentTitle(title)
            .setSummaryText(
                lastStatusNote
                    ?: "${snapshot.foregroundCount} FG • ${snapshot.backgroundCount} BG • Tap to manage"
            )

        snapshot.processes.take(6).forEachIndexed { idx, proc ->
            val stateTag = if (proc.isForeground) "FG" else "BG"
            val cpuStr = if (proc.cpuMetricSource == CpuMetricSource.SANDBOXED) {
                proc.importanceLabel
            } else {
                "CPU ${Formatters.formatPercent(proc.cpuPercent)}"
            }
            val ramStr = proc.ramBytes?.let { Formatters.formatBytesCompact(it) } ?: "Active"
            inboxStyle.addLine("${idx + 1}. [$stateTag] ${proc.appName}  —  $cpuStr  •  $ramStr")
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_procpulse)
            .setContentTitle(title)
            .setContentText(collapsedSub)
            .setStyle(inboxStyle)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.notif_action_refresh), refreshPending)
            .addAction(0, getString(R.string.notif_action_free_ram), freeRamPending)
            .addAction(0, getString(R.string.notif_action_stop), stopPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "procpulse_live_monitor"
        const val CHANNEL_ALERTS_ID = "procpulse_threshold_alerts"
        const val NOTIFICATION_ID = 4091
        const val ALERT_NOTIFICATION_BASE_ID = 5200
        private const val ALERT_COOLDOWN_MS = 120_000L

        const val ACTION_START = "com.example.service.ACTION_START"
        const val ACTION_REFRESH = "com.example.service.ACTION_REFRESH"
        const val ACTION_FREE_RAM = "com.example.service.ACTION_FREE_RAM"
        const val ACTION_STOP = "com.example.service.ACTION_STOP"
        const val ACTION_TERMINATE_PACKAGE = "com.example.service.ACTION_TERMINATE_PACKAGE"

        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
        const val EXTRA_INSPECT_PACKAGE = "extra_inspect_package"

        @Volatile
        var isServiceRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, ProcessMonitorService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ProcessMonitorService::class.java))
        }
    }
}
