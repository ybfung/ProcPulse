package com.example.ui.screens

import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.Formatters
import com.example.model.BatteryImpactLevel
import com.example.model.CpuMetricSource
import com.example.model.RamMetricSource
import com.example.ui.components.AppIconBadge
import com.example.ui.components.SingleMetricHistoryChart
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.viewmodel.ProcessDetailState
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessDetailScreen(
    detail: ProcessDetailState,
    iconDrawable: Drawable?,
    isTerminating: Boolean,
    isProtected: Boolean,
    onBack: () -> Unit,
    onToggleProtect: (String) -> Unit,
    onTerminateProcess: (String) -> Unit,
    onOpenSystemAppSettings: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val telemetryColors = LocalTelemetryColors.current
    val process = detail.process
    val pkg = detail.packageDetails
    val battery = detail.batteryImpact

    val cpuHistory = detail.history.map { it.cpuPercent }.ifEmpty { listOf(process.cpuPercent) }
    val ramHistoryMb = detail.history.mapNotNull { it.ramMb }
    val cpuPeak = cpuHistory.maxOrNull() ?: 0f
    val cpuAvg = if (cpuHistory.isNotEmpty()) cpuHistory.average().toFloat() else 0f
    val ramPeakMb = ramHistoryMb.maxOrNull()
    val ramAvgMb = if (ramHistoryMb.isNotEmpty()) ramHistoryMb.average().toFloat() else null

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("process_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_close)
                        )
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppIconBadge(
                            drawable = iconDrawable,
                            appName = process.appName,
                            size = 34.dp
                        )
                        Column {
                            Text(
                                text = process.appName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = process.packageName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    if (!process.isOwnProcess) {
                        IconButton(
                            onClick = { onToggleProtect(process.packageName) },
                            modifier = Modifier.testTag("detail_protect_icon_button")
                        ) {
                            Icon(
                                imageVector = if (isProtected) Icons.Filled.Shield else Icons.Outlined.Shield,
                                contentDescription = stringResource(R.string.cd_toggle_protect),
                                tint = if (isProtected) telemetryColors.ramAccent else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // 1. Live Status & Action Bar
                item(key = "detail_actions") {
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
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (process.isForeground) telemetryColors.fgBadgeBg else telemetryColors.bgBadgeBg
                                ) {
                                    Text(
                                        text = process.importanceLabel.uppercase(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (process.isForeground) telemetryColors.fgBadgeText else telemetryColors.bgBadgeText,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = buildString {
                                        append(process.pid?.let { "PID $it" } ?: "PID Sandboxed")
                                        process.uid?.let { append(" • UID $it") }
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (!process.isOwnProcess) {
                                    Button(
                                        onClick = { onTerminateProcess(process.packageName) },
                                        enabled = !isTerminating && !isProtected,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = telemetryColors.dangerAccent,
                                            contentColor = MaterialTheme.colorScheme.onError
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("detail_terminate_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteSweep,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (isProtected) "Protected" else stringResource(R.string.action_terminate_bg),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                OutlinedButton(
                                    onClick = { onOpenSystemAppSettings(process.packageName) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("detail_force_stop_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SettingsApplications,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.action_force_stop_settings),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            if (!process.isOwnProcess) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = if (isProtected) Icons.Filled.Shield else Icons.Outlined.Shield,
                                            contentDescription = null,
                                            tint = if (isProtected) telemetryColors.ramAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = "Protect from Memory Sweeps",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Text(
                                                text = "Skip this app in background sweeps, widget actions, and threshold alerts.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Switch(
                                        checked = isProtected,
                                        onCheckedChange = { onToggleProtect(process.packageName) },
                                        modifier = Modifier.testTag("detail_protect_switch")
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Historical CPU Usage Chart Card
                item(key = "cpu_history_card") {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, telemetryColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_cpu_chart_card")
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
                                        imageVector = Icons.Filled.Bolt,
                                        contentDescription = null,
                                        tint = telemetryColors.cpuAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Historical CPU Usage",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                Text(
                                    text = cpuSourceLabel(process.cpuMetricSource),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            SingleMetricHistoryChart(
                                values = cpuHistory,
                                lineColor = telemetryColors.cpuAccent,
                                maxScale = maxOf(25f, cpuPeak * 1.25f).coerceAtMost(100f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(128.dp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatSummaryPill(
                                    label = "Current",
                                    value = if (process.cpuMetricSource == CpuMetricSource.SANDBOXED) {
                                        "Protected"
                                    } else {
                                        Formatters.formatPercent(process.cpuPercent)
                                    },
                                    accent = telemetryColors.cpuAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StatSummaryPill(
                                    label = "Peak",
                                    value = Formatters.formatPercent(cpuPeak),
                                    accent = telemetryColors.warnAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StatSummaryPill(
                                    label = "Average",
                                    value = Formatters.formatPercent(cpuAvg),
                                    accent = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // 3. Historical RAM Usage Chart Card
                item(key = "ram_history_card") {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, telemetryColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_ram_chart_card")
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
                                        text = "Historical RAM Usage",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                                Text(
                                    text = ramSourceLabel(process.ramMetricSource),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (ramHistoryMb.isNotEmpty()) {
                                SingleMetricHistoryChart(
                                    values = ramHistoryMb,
                                    lineColor = telemetryColors.ramAccent,
                                    maxScale = maxOf(64f, (ramPeakMb ?: 64f) * 1.3f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(128.dp)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    StatSummaryPill(
                                        label = "Current",
                                        value = process.ramBytes?.let { Formatters.formatBytes(it) } ?: "--",
                                        accent = telemetryColors.ramAccent,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StatSummaryPill(
                                        label = "Peak",
                                        value = ramPeakMb?.let { String.format(Locale.US, "%.1f MB", it) } ?: "--",
                                        accent = telemetryColors.warnAccent,
                                        modifier = Modifier.weight(1f)
                                    )
                                    StatSummaryPill(
                                        label = "Average",
                                        value = ramAvgMb?.let { String.format(Locale.US, "%.1f MB", it) } ?: "--",
                                        accent = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            } else {
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = stringResource(R.string.inspector_note_sandbox),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Battery Impact Card
                item(key = "battery_impact_card") {
                    val impactColor = when (battery.level) {
                        BatteryImpactLevel.HIGH -> telemetryColors.dangerAccent
                        BatteryImpactLevel.MODERATE -> telemetryColors.warnAccent
                        BatteryImpactLevel.LOW -> telemetryColors.cpuAccent
                        BatteryImpactLevel.MINIMAL -> telemetryColors.ramAccent
                    }

                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, telemetryColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_battery_card")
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
                                        imageVector = if (battery.isCharging) {
                                            Icons.Filled.BatteryChargingFull
                                        } else {
                                            Icons.Filled.BatteryStd
                                        },
                                        contentDescription = null,
                                        tint = impactColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Battery Impact",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = impactColor.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = battery.level.label.uppercase(),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = impactColor,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Text(
                                text = battery.summaryReason,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Relative Activity Share",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = Formatters.formatPercent(battery.estimatedSharePercent),
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = impactColor
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (battery.estimatedSharePercent / 100f).coerceIn(0.03f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                    color = impactColor,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    strokeCap = StrokeCap.Round
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StatSummaryPill(
                                    label = "Device Draw",
                                    value = battery.deviceCurrentMa?.let { "${it.toInt()} mA" }
                                        ?: battery.batteryPercent?.let { "$it%" }
                                        ?: "--",
                                    accent = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                StatSummaryPill(
                                    label = "Temp",
                                    value = battery.batteryTempCelsius?.let {
                                        String.format(Locale.US, "%.1f°C", it)
                                    } ?: "--",
                                    accent = telemetryColors.warnAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                StatSummaryPill(
                                    label = "FG Time",
                                    value = if (battery.activeForegroundTimeMs > 0L) {
                                        Formatters.formatDurationShort(battery.activeForegroundTimeMs)
                                    } else "--",
                                    accent = telemetryColors.cpuAccent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // 5. App Package Details Card
                item(key = "package_details_card") {
                    val dateFmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, telemetryColors.cardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("detail_package_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = telemetryColors.cpuAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "App Package Details",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }

                            PackageDetailRow("Package Name", pkg.packageName)
                            PackageDetailRow("Process Name", process.processName)
                            PackageDetailRow("Version", "${pkg.versionName} (${pkg.versionCode})")
                            PackageDetailRow("Category", pkg.categoryLabel)
                            PackageDetailRow(
                                "Classification",
                                if (pkg.isSystemApp) "System Package" else "User Installed"
                            )
                            PackageDetailRow(
                                "SDK Targets",
                                "Target API ${pkg.targetSdk ?: "--"}  •  Min API ${pkg.minSdk ?: "--"}"
                            )
                            PackageDetailRow(
                                "APK Size",
                                pkg.apkSizeBytes?.let { Formatters.formatBytes(it) } ?: "--"
                            )
                            PackageDetailRow(
                                "Permissions",
                                "${pkg.requestedPermissionsCount} declared"
                            )
                            pkg.firstInstallTimeMs?.let {
                                PackageDetailRow("Installed", dateFmt.format(Date(it)))
                            }
                            pkg.lastUpdateTimeMs?.let {
                                PackageDetailRow("Last Updated", dateFmt.format(Date(it)))
                            }
                            pkg.sourceDir?.let {
                                PackageDetailRow("APK Path", it, showDivider = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatSummaryPill(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PackageDetailRow(
    label: String,
    value: String,
    showDivider: Boolean = true
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(0.38f)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(0.62f)
            )
        }
        if (showDivider) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

private fun cpuSourceLabel(source: CpuMetricSource): String = when (source) {
    CpuMetricSource.KERNEL_PROC -> "Kernel /proc"
    CpuMetricSource.SELF_RUNTIME -> "Process Runtime"
    CpuMetricSource.USAGE_ACTIVITY -> "Usage Activity"
    CpuMetricSource.SANDBOXED -> "OS Protected"
}

private fun ramSourceLabel(source: RamMetricSource): String = when (source) {
    RamMetricSource.PSS_EXACT -> "Exact PSS"
    RamMetricSource.VM_RSS -> "Kernel VmRSS"
    RamMetricSource.SANDBOXED -> "OS Protected"
}
