package com.example.ui.screens

import android.graphics.drawable.Drawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Formatters
import com.example.model.BatteryDrainTrend
import com.example.model.BatteryImpactLevel
import com.example.model.CpuMetricSource
import com.example.model.ProcessFilter
import com.example.model.ProcessInfo
import com.example.model.ProcessSort
import com.example.ui.components.AppIconBadge
import com.example.ui.components.ArcTelemetryGauge
import com.example.ui.components.DualTelemetryWaveformChart
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.viewmodel.ProcPulseUiState

@Composable
fun ProcessListScreen(
    state: ProcPulseUiState,
    getAppIcon: (String) -> Drawable?,
    onFilterChange: (ProcessFilter) -> Unit,
    onToggleSort: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onSelectAllBackground: () -> Unit,
    onClearSelection: () -> Unit,
    onTerminateSelected: () -> Unit,
    onDismissTermination: () -> Unit,
    onInspectProcess: (String) -> Unit,
    onOpenUsageAccessSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val telemetryColors = LocalTelemetryColors.current

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = if (state.selectedPackages.isNotEmpty()) 104.dp else 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Live Hero Telemetry Card
            item(key = "hero_telemetry") {
                LiveHeroTelemetryCard(state = state)
            }

            // 2. Termination result feedback banner
            item(key = "termination_banner") {
                AnimatedVisibility(
                    visible = state.lastTermination != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    state.lastTermination?.let { result ->
                        val msg = if (result.freedBytes > 0L) {
                            stringResource(
                                R.string.termination_result_freed,
                                result.signaledCount,
                                Formatters.formatBytes(result.freedBytes)
                            )
                        } else {
                            stringResource(
                                R.string.termination_result_signaled,
                                result.signaledCount
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onDismissTermination) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_close),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 3. Usage Access prompt (only if not yet granted)
            if (!state.snapshot.hasUsageStatsAccess) {
                item(key = "usage_access_banner") {
                    UsageAccessPromptCard(onGrantClick = onOpenUsageAccessSettings)
                }
            }

            // 4. Search & Filter Control Bar
            item(key = "filter_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("process_search_input"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search_processes_hint),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchChange("") }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = telemetryColors.cpuAccent,
                            unfocusedBorderColor = telemetryColors.cardBorder
                        )
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProcessFilterChip(
                            label = "${stringResource(R.string.filter_all)} (${state.snapshot.processes.size})",
                            selected = state.filter == ProcessFilter.ALL,
                            tag = "filter_all_chip",
                            onClick = { onFilterChange(ProcessFilter.ALL) }
                        )
                        ProcessFilterChip(
                            label = "${stringResource(R.string.filter_foreground)} (${state.snapshot.foregroundCount})",
                            selected = state.filter == ProcessFilter.FOREGROUND,
                            tag = "filter_fg_chip",
                            onClick = { onFilterChange(ProcessFilter.FOREGROUND) }
                        )
                        ProcessFilterChip(
                            label = "${stringResource(R.string.filter_background)} (${state.snapshot.backgroundCount})",
                            selected = state.filter == ProcessFilter.BACKGROUND,
                            tag = "filter_bg_chip",
                            onClick = { onFilterChange(ProcessFilter.BACKGROUND) }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onToggleSort,
                            modifier = Modifier.testTag("sort_toggle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Sort,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = telemetryColors.cpuAccent
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when (state.sort) {
                                    ProcessSort.CPU_DESC -> stringResource(R.string.sort_cpu_desc)
                                    ProcessSort.RAM_DESC -> stringResource(R.string.sort_ram_desc)
                                    ProcessSort.BATTERY_DESC -> stringResource(R.string.sort_battery_desc)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = telemetryColors.cpuAccent
                            )
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.selectedPackages.isNotEmpty()) {
                                TextButton(
                                    onClick = onClearSelection,
                                    modifier = Modifier.testTag("clear_selection_button")
                                ) {
                                    Text(stringResource(R.string.clear_selection))
                                }
                            }
                            TextButton(
                                onClick = onSelectAllBackground,
                                modifier = Modifier.testTag("select_all_bg_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SelectAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.select_all_bg))
                            }
                        }
                    }
                }
            }

            // 5. Process List or Empty State
            if (state.filteredProcesses.isEmpty()) {
                item(key = "empty_state") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, telemetryColors.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Memory,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(R.string.empty_processes_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = stringResource(R.string.empty_processes_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = state.filteredProcesses,
                    key = { it.id }
                ) { process ->
                    val isSelected = process.packageName in state.selectedPackages
                    val isProtected = process.packageName in state.preferences.protectedPackages
                    ProcessRowCard(
                        process = process,
                        iconDrawable = getAppIcon(process.packageName),
                        isSelected = isSelected,
                        isProtected = isProtected,
                        onToggleSelect = { onToggleSelection(process.packageName) },
                        onClick = { onInspectProcess(process.packageName) }
                    )
                }
            }
        }

        // Floating Batch Termination Bar
        AnimatedVisibility(
            visible = state.selectedPackages.isNotEmpty(),
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .widthIn(max = 680.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 8.dp,
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, telemetryColors.dangerAccent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.selected_count_format,
                                state.selectedPackages.size
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Ready to terminate background memory",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Button(
                        onClick = onTerminateSelected,
                        enabled = !state.isTerminating,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = telemetryColors.dangerAccent,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.testTag("terminate_selected_button")
                    ) {
                        if (state.isTerminating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onError
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.terminate_selected),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveHeroTelemetryCard(state: ProcPulseUiState) {
    val snap = state.snapshot
    val telemetryColors = LocalTelemetryColors.current
    val cpuColor = when {
        snap.overallCpuPercent >= 75f -> telemetryColors.dangerAccent
        snap.overallCpuPercent >= 45f -> telemetryColors.warnAccent
        else -> telemetryColors.cpuAccent
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, telemetryColors.cardBorder)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            telemetryColors.cpuAccent.copy(alpha = 0.08f),
                            MaterialTheme.colorScheme.surface,
                            telemetryColors.ramAccent.copy(alpha = 0.06f)
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(telemetryColors.ramAccent)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = snap.cpuSourceLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = stringResource(R.string.running_processes_count, snap.processes.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = telemetryColors.cpuAccent
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ArcTelemetryGauge(
                        progress = snap.overallCpuPercent / 100f,
                        valueText = Formatters.formatPercent(snap.overallCpuPercent),
                        labelText = stringResource(R.string.label_cpu),
                        accentColor = cpuColor,
                        gaugeSize = 84.dp
                    )

                    ArcTelemetryGauge(
                        progress = snap.ramUsedPercent / 100f,
                        valueText = Formatters.formatPercent(snap.ramUsedPercent),
                        labelText = stringResource(R.string.label_ram),
                        accentColor = telemetryColors.ramAccent,
                        gaugeSize = 84.dp
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        DualTelemetryWaveformChart(
                            history = state.history,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${Formatters.formatBytesCompact(snap.ramUsedBytes)} / ${Formatters.formatBytesCompact(snap.ramTotalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${Formatters.formatBytesCompact(snap.ramAvailableBytes)} free",
                                style = MaterialTheme.typography.labelSmall,
                                color = telemetryColors.ramAccent
                            )
                        }
                    }
                }

                // Overall Battery Status & Drain Trend strip
                val bat = snap.batteryDetails
                val batColor = when (bat.trend) {
                    BatteryDrainTrend.CHARGING, BatteryDrainTrend.FULL, BatteryDrainTrend.LOW_DRAIN -> telemetryColors.ramAccent
                    BatteryDrainTrend.STEADY_DRAIN -> telemetryColors.cpuAccent
                    BatteryDrainTrend.MODERATE_DRAIN -> telemetryColors.warnAccent
                    BatteryDrainTrend.HEAVY_DRAIN -> telemetryColors.dangerAccent
                }
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, batColor.copy(alpha = 0.28f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hero_battery_trend_strip")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (bat.isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
                                contentDescription = null,
                                tint = batColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = bat.levelPercent?.let { "$it%" } ?: "--",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = batColor.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = bat.trend.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = batColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        val trendDetail = when {
                            bat.isFull -> "Charged • ${bat.powerSourceLabel}"
                            bat.isCharging -> {
                                val eta = Formatters.formatMinutesEta(bat.estimatedMinutesRemaining)
                                if (eta != "--") "$eta to full" else bat.powerSourceLabel
                            }
                            else -> {
                                val parts = buildList {
                                    bat.drainPercentPerHour?.let { add(String.format(java.util.Locale.US, "-%.1f%%/h", it)) }
                                    bat.estimatedMinutesRemaining?.let { add("${Formatters.formatMinutesEta(it)} left") }
                                }
                                if (parts.isNotEmpty()) parts.joinToString(" • ") else "Monitoring drain"
                            }
                        }
                        Text(
                            text = trendDetail,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Compact hardware telemetry strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TelemetryMiniPill(
                        label = stringResource(R.string.label_cores),
                        value = "${snap.coreCount}x",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniPill(
                        label = stringResource(R.string.label_temp),
                        value = snap.batteryTempCelsius?.let { "%.1f°C".format(it) } ?: "--",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniPill(
                        label = stringResource(R.string.label_uptime),
                        value = Formatters.formatUptime(snap.uptimeSeconds),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun TelemetryMiniPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun UsageAccessPromptCard(onGrantClick: () -> Unit) {
    val telemetryColors = LocalTelemetryColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
        ),
        border = BorderStroke(1.dp, telemetryColors.warnAccent.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = telemetryColors.warnAccent,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.usage_access_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.usage_access_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onGrantClick,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("grant_usage_access_button")
            ) {
                Text(
                    text = stringResource(R.string.usage_access_grant),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun ProcessFilterChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    val telemetryColors = LocalTelemetryColors.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        modifier = Modifier.testTag(tag),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = telemetryColors.cpuAccent
        )
    )
}

@Composable
private fun ProcessRowCard(
    process: ProcessInfo,
    iconDrawable: Drawable?,
    isSelected: Boolean,
    isProtected: Boolean,
    onToggleSelect: () -> Unit,
    onClick: () -> Unit
) {
    val telemetryColors = LocalTelemetryColors.current
    val loadColor = when {
        process.cpuPercent >= 50f -> telemetryColors.dangerAccent
        process.cpuPercent >= 20f -> telemetryColors.warnAccent
        else -> telemetryColors.cpuAccent
    }
    val borderColor = when {
        isSelected -> telemetryColors.dangerAccent.copy(alpha = 0.75f)
        isProtected -> telemetryColors.ramAccent.copy(alpha = 0.55f)
        else -> telemetryColors.cardBorder
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("process_card_${process.packageName}")
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIconBadge(
                drawable = iconDrawable,
                appName = process.appName,
                size = 42.dp
            )

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = process.appName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (process.isForeground) telemetryColors.fgBadgeBg else telemetryColors.bgBadgeBg
                    ) {
                        Text(
                            text = if (process.isOwnProcess) {
                                stringResource(R.string.badge_self)
                            } else if (process.isForeground) {
                                stringResource(R.string.badge_fg)
                            } else {
                                stringResource(R.string.badge_bg)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (process.isForeground) telemetryColors.fgBadgeText else telemetryColors.bgBadgeText,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (isProtected) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = null,
                                    tint = telemetryColors.ramAccent,
                                    modifier = Modifier.size(10.dp)
                                )
                                Text(
                                    text = stringResource(R.string.badge_protected),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = telemetryColors.ramAccent
                                )
                            }
                        }
                    }
                }

                Text(
                    text = buildString {
                        append(process.packageName)
                        process.pid?.let { append(" • PID $it") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Live CPU, RAM & Battery telemetry row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = loadColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                        val cpuLabel = if (process.cpuMetricSource == CpuMetricSource.SANDBOXED) {
                            process.importanceLabel
                        } else {
                            Formatters.formatPercent(process.cpuPercent)
                        }
                        Text(
                            text = cpuLabel,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = loadColor,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(6.dp))
                        LinearProgressIndicator(
                            progress = { (process.cpuPercent / 100f).coerceIn(0.03f, 1f) },
                            modifier = Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = loadColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            strokeCap = StrokeCap.Round
                        )
                    }

                    val ramLabel = process.ramBytes?.let { Formatters.formatBytesCompact(it) }
                        ?: "OS"
                    Text(
                        text = ramLabel,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily
                        ),
                        color = if (process.ramBytes != null) {
                            telemetryColors.ramAccent
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )

                    val batteryColor = when (process.batteryImpactLevel) {
                        BatteryImpactLevel.HIGH -> telemetryColors.dangerAccent
                        BatteryImpactLevel.MODERATE -> telemetryColors.warnAccent
                        BatteryImpactLevel.LOW -> telemetryColors.cpuAccent
                        BatteryImpactLevel.MINIMAL -> telemetryColors.ramAccent
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.testTag("process_battery_${process.packageName}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BatteryStd,
                            contentDescription = null,
                            tint = batteryColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = Formatters.formatPercent(process.batteryUsagePercent),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Medium
                            ),
                            color = batteryColor,
                            maxLines = 1
                        )
                    }
                }
            }

            // Full 48.dp touch-target Checkbox for multi-select termination (guarded for own & protected apps)
            Checkbox(
                checked = isSelected,
                onCheckedChange = { if (!process.isOwnProcess && !isProtected) onToggleSelect() },
                enabled = !process.isOwnProcess && !isProtected,
                modifier = Modifier.testTag("select_process_${process.packageName}"),
                colors = CheckboxDefaults.colors(
                    checkedColor = telemetryColors.dangerAccent,
                    checkmarkColor = MaterialTheme.colorScheme.onError
                )
            )
        }
    }
}
