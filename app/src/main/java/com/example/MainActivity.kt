package com.example

import android.Manifest
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon as AndroidIcon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.ListAlt
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ListAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.ProcPulseTileService
import com.example.service.ProcessMonitorService
import com.example.ui.screens.ControlsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ProcessDetailScreen
import com.example.ui.screens.ProcessListScreen
import com.example.ui.screens.SystemScreen
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.ProcPulseTheme
import com.example.viewmodel.ProcPulseViewModel
import com.example.widget.ProcPulseWidgetProvider
import kotlinx.coroutines.launch

private enum class MainTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    PROCESSES(R.string.nav_processes, Icons.Filled.ListAlt, Icons.Outlined.ListAlt, "nav_processes"),
    SYSTEM(R.string.nav_system, Icons.Filled.DeveloperBoard, Icons.Outlined.DeveloperBoard, "nav_system"),
    HISTORY(R.string.nav_history, Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    CONTROLS(R.string.nav_controls, Icons.Filled.Tune, Icons.Outlined.Tune, "nav_controls")
}

class MainActivity : ComponentActivity() {

    private val viewModel: ProcPulseViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleInspectIntent(intent)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val detailState by viewModel.detailState.collectAsStateWithLifecycle()

            ProcPulseTheme(themeMode = uiState.preferences.themeMode) {
                ProcPulseAppShell(
                    viewModel = viewModel,
                    onOpenUsageAccess = { openUsageAccessSettings() },
                    onOpenAppSettings = { pkg -> openSystemAppDetails(pkg) },
                    detailState = detailState
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleInspectIntent(intent)
    }

    private fun handleInspectIntent(intent: Intent?) {
        val pkg = intent?.getStringExtra(ProcessMonitorService.EXTRA_INSPECT_PACKAGE)
        if (!pkg.isNullOrBlank()) {
            viewModel.openProcessDetail(pkg)
        }
    }

    private fun openUsageAccessSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }

    private fun openSystemAppDetails(packageName: String) {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProcPulseAppShell(
    viewModel: ProcPulseViewModel,
    detailState: com.example.viewmodel.ProcessDetailState?,
    onOpenUsageAccess: () -> Unit,
    onOpenAppSettings: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val eventHistory by viewModel.eventHistory.collectAsStateWithLifecycle()
    val totalFreedBytes by viewModel.totalFreedBytes.collectAsStateWithLifecycle()
    val batteryHistory by viewModel.batteryHistory.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    var currentTab by rememberSaveable { mutableStateOf(MainTab.PROCESSES) }
    var pendingEnableShade by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingEnableShade) {
                viewModel.setShadeMonitorEnabled(true)
            }
        } else {
            coroutineScope.launch {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.shade_permission_needed)
                )
            }
        }
        pendingEnableShade = false
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun requestShadeToggle(enable: Boolean) {
        if (!enable) {
            viewModel.setShadeMonitorEnabled(false)
            return
        }
        if (hasNotificationPermission()) {
            viewModel.setShadeMonitorEnabled(true)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingEnableShade = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestPinHomeWidget() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val provider = ComponentName(context, ProcPulseWidgetProvider::class.java)
            if (appWidgetManager.isRequestPinAppWidgetSupported) {
                appWidgetManager.requestPinAppWidget(provider, null, null)
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.widget_pin_requested))
                }
                return
            }
        }
        coroutineScope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.widget_pin_unavailable))
        }
    }

    fun requestAddQuickSettingsTile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val statusBarManager = context.getSystemService(StatusBarManager::class.java)
            if (statusBarManager != null) {
                statusBarManager.requestAddTileService(
                    ComponentName(context, ProcPulseTileService::class.java),
                    context.getString(R.string.qs_tile_label),
                    AndroidIcon.createWithResource(context, R.drawable.ic_stat_procpulse),
                    ContextCompat.getMainExecutor(context)
                ) { resultCode ->
                    val message = when (resultCode) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED,
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                            context.getString(R.string.qs_tile_added)
                        else -> context.getString(R.string.qs_tile_manual_hint)
                    }
                    coroutineScope.launch { snackbarHostState.showSnackbar(message) }
                }
                return
            }
        }
        coroutineScope.launch {
            snackbarHostState.showSnackbar(context.getString(R.string.qs_tile_manual_hint))
        }
    }

    // Lifecycle integration: refresh on resume; auto-start pull-down shade monitor when minimized
    DisposableEffect(lifecycleOwner, uiState.preferences.autoStartShadeOnMinimize) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.refreshNow()
                    viewModel.syncShadeRunningState()
                }
                Lifecycle.Event.ON_STOP -> {
                    val prefs = uiState.preferences
                    if ((prefs.autoStartShadeOnMinimize || prefs.shadeMonitorEnabled) &&
                        hasNotificationPermission() &&
                        !ProcessMonitorService.isServiceRunning
                    ) {
                        runCatching { ProcessMonitorService.start(context) }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show full-screen Process Detail View when a process is tapped
    if (detailState != null) {
        val isProtected = detailState.process.packageName in uiState.preferences.protectedPackages
        ProcessDetailScreen(
            detail = detailState,
            iconDrawable = viewModel.getAppIcon(detailState.process.packageName),
            isTerminating = uiState.isTerminating,
            isProtected = isProtected,
            onBack = { viewModel.closeProcessDetail() },
            onToggleProtect = { pkg -> viewModel.toggleProtectedPackage(pkg) },
            onTerminateProcess = { pkg -> viewModel.terminateSingle(pkg) },
            onOpenSystemAppSettings = onOpenAppSettings
        )
        return
    }

    // Back handler on secondary tabs returns to primary Processes tab
    if (currentTab != MainTab.PROCESSES) {
        BackHandler { currentTab = MainTab.PROCESSES }
    }

    val telemetryColors = LocalTelemetryColors.current

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.procpulse_icon_1797468723671),
                                contentDescription = stringResource(R.string.cd_app_icon),
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { requestShadeToggle(!uiState.isShadeServiceRunning) },
                            modifier = Modifier.testTag("topbar_shade_toggle")
                        ) {
                            Icon(
                                imageVector = if (uiState.isShadeServiceRunning) {
                                    Icons.Filled.NotificationsActive
                                } else {
                                    Icons.Filled.NotificationsNone
                                },
                                contentDescription = stringResource(R.string.cd_toggle_shade),
                                tint = if (uiState.isShadeServiceRunning) {
                                    telemetryColors.ramAccent
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = { viewModel.refreshNow() },
                            modifier = Modifier.testTag("topbar_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.cd_refresh),
                                tint = telemetryColors.cpuAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        MainTab.PROCESSES -> ProcessListScreen(
                            state = uiState,
                            getAppIcon = viewModel::getAppIcon,
                            onFilterChange = viewModel::setFilter,
                            onToggleSort = viewModel::toggleSort,
                            onSearchChange = viewModel::setSearchQuery,
                            onToggleSelection = viewModel::toggleProcessSelection,
                            onSelectAllBackground = viewModel::selectAllBackground,
                            onClearSelection = viewModel::clearSelection,
                            onTerminateSelected = viewModel::terminateSelected,
                            onDismissTermination = viewModel::dismissTerminationBanner,
                            onInspectProcess = viewModel::openProcessDetail,
                            onOpenUsageAccessSettings = onOpenUsageAccess
                        )

                        MainTab.SYSTEM -> SystemScreen(
                            state = uiState,
                            batteryHistory = batteryHistory,
                            onSweepAllBackground = viewModel::sweepAllBackground
                        )

                        MainTab.HISTORY -> HistoryScreen(
                            events = eventHistory,
                            totalFreedBytes = totalFreedBytes,
                            onClearHistory = viewModel::clearEventHistory
                        )

                        MainTab.CONTROLS -> ControlsScreen(
                            state = uiState,
                            getAppIcon = viewModel::getAppIcon,
                            onToggleShadeMonitor = { enable -> requestShadeToggle(enable) },
                            onToggleAutoMinimize = viewModel::setAutoStartShadeOnMinimize,
                            onToggleThresholdAlerts = { enable ->
                                viewModel.setThresholdAlertsEnabled(enable)
                                if (enable) {
                                    if (hasNotificationPermission()) {
                                        if (!ProcessMonitorService.isServiceRunning) {
                                            viewModel.setShadeMonitorEnabled(true)
                                        }
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        pendingEnableShade = true
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                            },
                            onCpuThresholdChange = viewModel::setCpuAlertThresholdPercent,
                            onRamThresholdChange = viewModel::setRamAlertThresholdMb,
                            onPinWidgetClick = { requestPinHomeWidget() },
                            onAddQuickSettingsTileClick = { requestAddQuickSettingsTile() },
                            onRemoveProtectedPackage = viewModel::removeProtectedPackage,
                            onOpenUsageAccess = onOpenUsageAccess,
                            onRefreshIntervalChange = viewModel::setRefreshIntervalMs,
                            onThemeModeChange = viewModel::setThemeMode
                        )
                    }
                }
            }
        }
    }
}
