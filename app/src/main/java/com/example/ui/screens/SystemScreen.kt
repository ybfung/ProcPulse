package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Formatters
import com.example.model.BatteryDrainTrend
import com.example.model.BatteryTrendPoint
import com.example.ui.components.BatteryDrainTrendChart
import com.example.ui.components.DualTelemetryWaveformChart
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.viewmodel.ProcPulseUiState
import java.util.Locale

@Composable
fun SystemScreen(
    state: ProcPulseUiState,
    batteryHistory: List<BatteryTrendPoint>,
    onSweepAllBackground: () -> Unit,
    modifier: Modifier = Modifier
) {
    val snap = state.snapshot
    val telemetryColors = LocalTelemetryColors.current

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Live System Waveform Card
            item(key = "sys_waveform") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, telemetryColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.system_hardware_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = snap.cpuSourceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = telemetryColors.cpuAccent
                            )
                        }

                        DualTelemetryWaveformChart(
                            history = state.history,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(132.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = null,
                                    tint = telemetryColors.cpuAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "CPU ${Formatters.formatPercent(snap.overallCpuPercent)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = telemetryColors.cpuAccent
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Memory,
                                    contentDescription = null,
                                    tint = telemetryColors.ramAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "RAM ${Formatters.formatPercent(snap.ramUsedPercent)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = telemetryColors.ramAccent
                                )
                            }
                        }
                    }
                }
            }

            // 2. Memory Allocation & Quick Sweep Card
            item(key = "sys_memory") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, telemetryColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Memory,
                                    contentDescription = null,
                                    tint = telemetryColors.ramAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.system_memory_map_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            if (snap.isLowMemory) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "LOW MEMORY",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = telemetryColors.dangerAccent,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        LinearProgressIndicator(
                            progress = { (snap.ramUsedPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp)),
                            color = if (snap.ramUsedPercent > 85f) telemetryColors.dangerAccent else telemetryColors.ramAccent,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            strokeCap = StrokeCap.Round
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MemoryMetricBox(
                                label = stringResource(R.string.label_used),
                                value = Formatters.formatBytes(snap.ramUsedBytes),
                                modifier = Modifier.weight(1f)
                            )
                            MemoryMetricBox(
                                label = stringResource(R.string.label_free),
                                value = Formatters.formatBytes(snap.ramAvailableBytes),
                                modifier = Modifier.weight(1f)
                            )
                            MemoryMetricBox(
                                label = "Total",
                                value = Formatters.formatBytes(snap.ramTotalBytes),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.system_low_mem_threshold),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = Formatters.formatBytes(snap.ramThresholdBytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Button(
                            onClick = onSweepAllBackground,
                            enabled = !state.isTerminating && snap.backgroundCount > 0,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = telemetryColors.ramAccent,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("system_sweep_bg_button")
                        ) {
                            if (state.isTerminating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${stringResource(R.string.system_quick_sweep)} (${snap.backgroundCount})",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // 3. Per-Core CPU Frequencies Card
            item(key = "sys_cores") {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, telemetryColors.cardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.DeveloperBoard,
                                    contentDescription = null,
                                    tint = telemetryColors.cpuAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.system_cpu_cores_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Text(
                                text = "${snap.coreCount} Cores",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        snap.coreFrequencies.forEach { core ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "CPU ${core.coreIndex}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(48.dp)
                                )
                                LinearProgressIndicator(
                                    progress = { core.loadFraction.coerceIn(0.05f, 1f) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = if (core.loadFraction > 0.8f) telemetryColors.warnAccent else telemetryColors.cpuAccent,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    strokeCap = StrokeCap.Round
                                )
                                Text(
                                    text = Formatters.formatMhz(core.currentMhz),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.width(76.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Overall Battery Status & Drain Trend Card
            item(key = "sys_battery_trend") {
                val bat = snap.batteryDetails
                val trendColor = when (bat.trend) {
                    BatteryDrainTrend.CHARGING, BatteryDrainTrend.FULL, BatteryDrainTrend.LOW_DRAIN -> telemetryColors.ramAccent
                    BatteryDrainTrend.STEADY_DRAIN -> telemetryColors.cpuAccent
                    BatteryDrainTrend.MODERATE_DRAIN -> telemetryColors.warnAccent
                    BatteryDrainTrend.HEAVY_DRAIN -> telemetryColors.dangerAccent
                }

                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, telemetryColors.cardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("system_battery_trend_card")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (bat.isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                                    contentDescription = null,
                                    tint = trendColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Battery Status & Drain Trend",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = trendColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = bat.trend.label.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = trendColor,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }

                        // Battery Charge Level Bar
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${bat.levelPercent?.let { "$it%" } ?: "--"} • ${bat.statusLabel} (${bat.powerSourceLabel})",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = bat.remainingMah?.let { "$it mAh" } ?: bat.healthLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            LinearProgressIndicator(
                                progress = { ((bat.levelPercent ?: 0) / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = trendColor,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                strokeCap = StrokeCap.Round
                            )
                        }

                        // Live Battery Drain / Charge Trajectory Chart
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Observed Level",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (bat.isCharging) "Projected Charge →" else "Projected Drain →",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = trendColor
                                )
                            }
                            BatteryDrainTrendChart(
                                history = batteryHistory,
                                drainPercentPerHour = bat.drainPercentPerHour,
                                isCharging = bat.isCharging,
                                accentColor = trendColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(104.dp)
                            )
                        }

                        // Primary Drain Metrics Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MemoryMetricBox(
                                label = if (bat.isCharging) "Charge Status" else "Drain Rate",
                                value = if (bat.isFull) {
                                    "100% Full"
                                } else if (bat.isCharging) {
                                    bat.powerSourceLabel
                                } else {
                                    bat.drainPercentPerHour?.let {
                                        String.format(Locale.US, "-%.1f%%/hr", it)
                                    } ?: "Sampling…"
                                },
                                modifier = Modifier.weight(1f)
                            )
                            MemoryMetricBox(
                                label = if (bat.isCharging) "Time to Full" else "Est. Time Left",
                                value = if (bat.isFull) {
                                    "Full"
                                } else {
                                    Formatters.formatMinutesEta(bat.estimatedMinutesRemaining)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            MemoryMetricBox(
                                label = "Power Draw",
                                value = when {
                                    bat.powerWatts != null -> String.format(Locale.US, "%.1f W", bat.powerWatts)
                                    bat.currentMa != null -> "${bat.currentMa.toInt()} mA"
                                    else -> "--"
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Secondary Hardware & Thermal Strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Thermostat,
                                        contentDescription = null,
                                        tint = telemetryColors.warnAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = bat.tempCelsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = "Temp • ${bat.healthLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Bolt,
                                        contentDescription = null,
                                        tint = telemetryColors.cpuAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = bat.voltageVolts?.let { String.format(Locale.US, "%.2f V", it) } ?: "--",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = bat.currentMa?.let { "${it.toInt()} mA" } ?: "Voltage",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Schedule,
                                        contentDescription = null,
                                        tint = telemetryColors.ramAccent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = Formatters.formatUptime(snap.uptimeSeconds),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                    Text(
                                        text = stringResource(R.string.label_uptime),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
