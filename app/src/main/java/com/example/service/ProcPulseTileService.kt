package com.example.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.R
import com.example.data.Formatters
import com.example.data.ProcessMonitorRepository
import com.example.widget.ProcPulseWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ProcPulseTileService : TileService() {

    private var tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        if (!tileScope.coroutineContext[kotlinx.coroutines.Job]!!.isActive) {
            tileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        }
        refreshTileStats()
    }

    override fun onStopListening() {
        tileScope.cancel()
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        tile.state = Tile.STATE_ACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = "Sweeping RAM…"
        } else {
            tile.label = "Sweeping…"
        }
        tile.updateTile()

        tileScope.launch {
            val repo = ProcessMonitorRepository.getInstance(applicationContext)
            val result = repo.sweepAllBackgroundProcesses(source = "QS Tile")
            val snap = repo.latestSnapshot.value
            ProcPulseWidgetProvider.pushSnapshotToAllWidgets(applicationContext, snap)

            val feedback = if (result.freedBytes > 0L) {
                "Freed ${Formatters.formatBytesCompact(result.freedBytes)}"
            } else if (result.signaledCount > 0) {
                "Swept ${result.signaledCount} procs"
            } else {
                "Memory clean"
            }

            qsTile?.let { currentTile ->
                currentTile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    currentTile.label = getString(R.string.qs_tile_label)
                    currentTile.subtitle = feedback
                } else {
                    currentTile.label = feedback
                }
                currentTile.updateTile()
            }

            delay(2500L)
            refreshTileStats()
        }
    }

    private fun refreshTileStats() {
        tileScope.launch {
            val repo = ProcessMonitorRepository.getInstance(applicationContext)
            val snap = repo.sampleSystemSnapshot()
            val cpuStr = Formatters.formatPercent(snap.overallCpuPercent)
            val freeStr = Formatters.formatBytesCompact(snap.ramAvailableBytes)

            qsTile?.let { tile ->
                tile.state = if (ProcessMonitorService.isServiceRunning || snap.ramUsedPercent < 85f) {
                    Tile.STATE_ACTIVE
                } else {
                    Tile.STATE_INACTIVE
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.label = getString(R.string.qs_tile_label)
                    tile.subtitle = "CPU $cpuStr • $freeStr free"
                } else {
                    tile.label = "CPU $cpuStr • $freeStr"
                }
                tile.updateTile()
            }
        }
    }
}
