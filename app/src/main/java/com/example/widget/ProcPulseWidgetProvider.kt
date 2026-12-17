package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.Formatters
import com.example.data.ProcessMonitorRepository
import com.example.model.CpuMetricSource
import com.example.model.SystemSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ProcPulseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repo = ProcessMonitorRepository.getInstance(context)
                val snapshot = repo.sampleSystemSnapshot()
                appWidgetIds.forEach { widgetId ->
                    updateWidgetViews(context, appWidgetManager, widgetId, snapshot)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_WIDGET_REFRESH, ACTION_WIDGET_SWEEP -> {
                val pendingResult = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        val repo = ProcessMonitorRepository.getInstance(context)
                        val snapshot = if (intent.action == ACTION_WIDGET_SWEEP) {
                            repo.sweepAllBackgroundProcesses(source = "Widget")
                            repo.latestSnapshot.value
                        } else {
                            repo.sampleSystemSnapshot()
                        }
                        pushSnapshotToAllWidgets(context, snapshot)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_WIDGET_REFRESH = "com.example.ACTION_WIDGET_REFRESH"
        const val ACTION_WIDGET_SWEEP = "com.example.ACTION_WIDGET_SWEEP"

        fun pushSnapshotToAllWidgets(context: Context, snapshot: SystemSnapshot) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, ProcPulseWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            ids.forEach { id ->
                updateWidgetViews(context, manager, id, snapshot)
            }
        }

        private fun updateWidgetViews(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            snapshot: SystemSnapshot
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_procpulse)

            // Launch app when tapping widget container
            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val launchPending = PendingIntent.getActivity(
                context,
                101,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, launchPending)

            // Refresh button
            val refreshIntent = Intent(context, ProcPulseWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_REFRESH
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                102,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPending)

            // Quick Free RAM button
            val sweepIntent = Intent(context, ProcPulseWidgetProvider::class.java).apply {
                action = ACTION_WIDGET_SWEEP
            }
            val sweepPending = PendingIntent.getBroadcast(
                context,
                103,
                sweepIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_sweep, sweepPending)

            // Overall system CPU & RAM
            val cpuInt = snapshot.overallCpuPercent.toInt().coerceIn(0, 100)
            val ramInt = snapshot.ramUsedPercent.toInt().coerceIn(0, 100)
            views.setTextViewText(R.id.widget_cpu_value, Formatters.formatPercent(snapshot.overallCpuPercent))
            views.setProgressBar(R.id.widget_cpu_progress, 100, cpuInt, false)

            val ramSummary = "${Formatters.formatBytesCompact(snapshot.ramUsedBytes)}/${Formatters.formatBytesCompact(snapshot.ramTotalBytes)}"
            views.setTextViewText(R.id.widget_ram_value, ramSummary)
            views.setProgressBar(R.id.widget_ram_progress, 100, ramInt, false)

            // Top 4 processes ordered by CPU/RAM
            val topProcs = snapshot.processes.take(4)
            val rowIds = listOf(
                Triple(R.id.widget_row_1, R.id.widget_proc1_name, R.id.widget_proc1_cpu to R.id.widget_proc1_ram),
                Triple(R.id.widget_row_2, R.id.widget_proc2_name, R.id.widget_proc2_cpu to R.id.widget_proc2_ram),
                Triple(R.id.widget_row_3, R.id.widget_proc3_name, R.id.widget_proc3_cpu to R.id.widget_proc3_ram),
                Triple(R.id.widget_row_4, R.id.widget_proc4_name, R.id.widget_proc4_cpu to R.id.widget_proc4_ram)
            )

            rowIds.forEachIndexed { index, (rowId, nameId, metricIds) ->
                val proc = topProcs.getOrNull(index)
                if (proc != null) {
                    views.setViewVisibility(rowId, View.VISIBLE)
                    val tag = if (proc.isForeground) "FG" else "BG"
                    views.setTextViewText(nameId, "[$tag] ${proc.appName}")
                    val cpuStr = if (proc.cpuMetricSource == CpuMetricSource.SANDBOXED) {
                        proc.importanceLabel
                    } else {
                        "CPU ${Formatters.formatPercent(proc.cpuPercent)}"
                    }
                    val ramStr = proc.ramBytes?.let { Formatters.formatBytesCompact(it) } ?: "Active"
                    views.setTextViewText(metricIds.first, cpuStr)
                    views.setTextViewText(metricIds.second, ramStr)
                } else {
                    views.setViewVisibility(rowId, if (index == 0) View.VISIBLE else View.GONE)
                    if (index == 0) {
                        views.setTextViewText(nameId, "Tap refresh to scan")
                        views.setTextViewText(metricIds.first, "")
                        views.setTextViewText(metricIds.second, "")
                    }
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
