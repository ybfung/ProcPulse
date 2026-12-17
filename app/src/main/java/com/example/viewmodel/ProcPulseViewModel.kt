package com.example.viewmodel

import android.app.Application
import android.graphics.drawable.Drawable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.PreferencesRepository
import com.example.data.ProcessMonitorRepository
import com.example.model.BatteryImpactInfo
import com.example.model.MonitorEventRecord
import com.example.model.ProcessFilter
import com.example.model.ProcessHistoryPoint
import com.example.model.ProcessInfo
import com.example.model.ProcessPackageDetails
import com.example.model.ProcessSort
import com.example.model.SystemSnapshot
import com.example.model.TelemetryPoint
import com.example.model.TerminationResult
import com.example.model.UserPreferences
import com.example.service.ProcessMonitorService
import com.example.ui.theme.ThemeMode
import com.example.widget.ProcPulseWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProcessDetailState(
    val process: ProcessInfo,
    val history: List<ProcessHistoryPoint>,
    val packageDetails: ProcessPackageDetails,
    val batteryImpact: BatteryImpactInfo
)

data class ProcPulseUiState(
    val snapshot: SystemSnapshot = SystemSnapshot(),
    val history: List<TelemetryPoint> = emptyList(),
    val filteredProcesses: List<ProcessInfo> = emptyList(),
    val selectedPackages: Set<String> = emptySet(),
    val filter: ProcessFilter = ProcessFilter.ALL,
    val sort: ProcessSort = ProcessSort.CPU_DESC,
    val searchQuery: String = "",
    val isRefreshing: Boolean = false,
    val isTerminating: Boolean = false,
    val lastTermination: TerminationResult? = null,
    val preferences: UserPreferences = UserPreferences(),
    val isShadeServiceRunning: Boolean = false,
    val inspectedPackageName: String? = null
)

class ProcPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = ProcessMonitorRepository.getInstance(application)
    private val prefsRepo = PreferencesRepository.getInstance(application)

    private val _selectedPackages = MutableStateFlow<Set<String>>(emptySet())
    private val _filter = MutableStateFlow(ProcessFilter.ALL)
    private val _sort = MutableStateFlow(ProcessSort.CPU_DESC)
    private val _searchQuery = MutableStateFlow("")
    private val _isRefreshing = MutableStateFlow(false)
    private val _isTerminating = MutableStateFlow(false)
    private val _lastTermination = MutableStateFlow<TerminationResult?>(null)
    private val _isShadeRunning = MutableStateFlow(ProcessMonitorService.isServiceRunning)
    private val _inspectedPackageName = MutableStateFlow<String?>(null)
    private val _detailState = MutableStateFlow<ProcessDetailState?>(null)
    val detailState: StateFlow<ProcessDetailState?> = _detailState.asStateFlow()

    private val preferencesState: StateFlow<UserPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPreferences()
    )

    val eventHistory: StateFlow<List<MonitorEventRecord>> = prefsRepo.eventHistoryFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    val totalFreedBytes: StateFlow<Long> = prefsRepo.totalFreedBytesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = 0L
    )

    val batteryHistory: StateFlow<List<com.example.model.BatteryTrendPoint>> = repo.batteryHistory

    private var pollingJob: Job? = null
    private var widgetSyncCounter = 0

    private val filterControlsFlow = combine(
        _selectedPackages,
        _filter,
        _sort,
        _searchQuery,
        _inspectedPackageName
    ) { selected, filter, sort, query, inspected ->
        FilterControls(selected, filter, sort, query, inspected)
    }

    private val statusFlow = combine(
        _isRefreshing,
        _isTerminating,
        _lastTermination,
        _isShadeRunning,
        preferencesState
    ) { refreshing, terminating, lastTerm, shadeRunning, prefs ->
        StatusBundle(refreshing, terminating, lastTerm, shadeRunning, prefs)
    }

    val uiState: StateFlow<ProcPulseUiState> = combine(
        repo.latestSnapshot,
        repo.telemetryHistory,
        filterControlsFlow,
        statusFlow
    ) { snapshot, history, controls, status ->
        val filtered = applyFilterAndSort(
            processes = snapshot.processes,
            filter = controls.filter,
            sort = controls.sort,
            query = controls.searchQuery
        )
        val validSelection = controls.selected.intersect(snapshot.processes.map { it.packageName }.toSet())
        ProcPulseUiState(
            snapshot = snapshot,
            history = history,
            filteredProcesses = filtered,
            selectedPackages = validSelection,
            filter = controls.filter,
            sort = controls.sort,
            searchQuery = controls.searchQuery,
            isRefreshing = status.isRefreshing,
            isTerminating = status.isTerminating,
            lastTermination = status.lastTermination,
            preferences = status.preferences,
            isShadeServiceRunning = status.isShadeRunning,
            inspectedPackageName = controls.inspectedPackageName
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ProcPulseUiState()
    )

    init {
        startLivePolling()
        observeInspectedProcess()
    }

    private fun startLivePolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                val snap = repo.sampleSystemSnapshot()
                _isShadeRunning.value = ProcessMonitorService.isServiceRunning
                widgetSyncCounter++
                if (widgetSyncCounter % 3 == 1) {
                    ProcPulseWidgetProvider.pushSnapshotToAllWidgets(getApplication(), snap)
                }
                val interval = preferencesState.value.refreshIntervalMs.coerceIn(1000L, 10000L)
                delay(interval)
            }
        }
    }

    private fun observeInspectedProcess() {
        viewModelScope.launch {
            combine(
                _inspectedPackageName,
                repo.latestSnapshot,
                repo.processHistoryVersion
            ) { pkgName, snapshot, _ ->
                pkgName to snapshot
            }.collect { (pkgName, snapshot) ->
                if (pkgName == null) {
                    _detailState.value = null
                    return@collect
                }
                val process = snapshot.processes.firstOrNull { it.packageName == pkgName }
                    ?: _detailState.value?.process
                    ?: return@collect

                val computed = withContext(Dispatchers.IO) {
                    val history = repo.getProcessHistory(pkgName)
                    val pkgDetails = repo.getProcessPackageDetails(pkgName)
                    val battery = repo.computeBatteryImpact(process, snapshot)
                    ProcessDetailState(
                        process = process,
                        history = history,
                        packageDetails = pkgDetails,
                        batteryImpact = battery
                    )
                }
                _detailState.value = computed
            }
        }
    }

    fun getAppIcon(packageName: String): Drawable? = repo.getAppIcon(packageName)

    fun refreshNow() {
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val snap = repo.sampleSystemSnapshot()
                _isShadeRunning.value = ProcessMonitorService.isServiceRunning
                ProcPulseWidgetProvider.pushSnapshotToAllWidgets(getApplication(), snap)
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun setFilter(filter: ProcessFilter) {
        _filter.value = filter
    }

    fun toggleSort() {
        _sort.update {
            when (it) {
                ProcessSort.CPU_DESC -> ProcessSort.RAM_DESC
                ProcessSort.RAM_DESC -> ProcessSort.BATTERY_DESC
                ProcessSort.BATTERY_DESC -> ProcessSort.CPU_DESC
            }
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleProcessSelection(packageName: String) {
        if (packageName == getApplication<Application>().packageName) return
        if (packageName in preferencesState.value.protectedPackages) return
        _selectedPackages.update { current ->
            if (packageName in current) current - packageName else current + packageName
        }
    }

    fun selectAllBackground() {
        val protectedSet = preferencesState.value.protectedPackages
        val bgPkgs = uiState.value.filteredProcesses
            .filter {
                !it.isForeground &&
                    it.canKillBackground &&
                    !it.isOwnProcess &&
                    it.packageName !in protectedSet
            }
            .map { it.packageName }
            .toSet()
        _selectedPackages.value = bgPkgs
    }

    fun toggleProtectedPackage(packageName: String) {
        viewModelScope.launch {
            prefsRepo.toggleProtectedPackage(packageName)
            _selectedPackages.update { it - packageName }
        }
    }

    fun removeProtectedPackage(packageName: String) {
        viewModelScope.launch {
            prefsRepo.removeProtectedPackage(packageName)
        }
    }

    fun clearEventHistory() {
        viewModelScope.launch {
            prefsRepo.clearEventHistory()
        }
    }

    fun clearSelection() {
        _selectedPackages.value = emptySet()
    }

    fun openProcessDetail(packageName: String) {
        _inspectedPackageName.value = packageName
    }

    fun closeProcessDetail() {
        _inspectedPackageName.value = null
        _detailState.value = null
    }

    fun terminateSelected() {
        val targets = _selectedPackages.value
        if (targets.isEmpty() || _isTerminating.value) return
        viewModelScope.launch {
            _isTerminating.value = true
            try {
                val result = repo.terminateProcesses(targets)
                _selectedPackages.value = emptySet()
                _lastTermination.value = result
                ProcPulseWidgetProvider.pushSnapshotToAllWidgets(
                    getApplication(),
                    repo.latestSnapshot.value
                )
            } finally {
                _isTerminating.value = false
            }
        }
    }

    fun terminateSingle(packageName: String) {
        if (_isTerminating.value) return
        viewModelScope.launch {
            _isTerminating.value = true
            try {
                val result = repo.terminateProcesses(setOf(packageName))
                _selectedPackages.update { it - packageName }
                _lastTermination.value = result
                ProcPulseWidgetProvider.pushSnapshotToAllWidgets(
                    getApplication(),
                    repo.latestSnapshot.value
                )
            } finally {
                _isTerminating.value = false
            }
        }
    }

    fun sweepAllBackground() {
        if (_isTerminating.value) return
        viewModelScope.launch {
            _isTerminating.value = true
            try {
                val result = repo.sweepAllBackgroundProcesses()
                _selectedPackages.value = emptySet()
                _lastTermination.value = result
                ProcPulseWidgetProvider.pushSnapshotToAllWidgets(
                    getApplication(),
                    repo.latestSnapshot.value
                )
            } finally {
                _isTerminating.value = false
            }
        }
    }

    fun dismissTerminationBanner() {
        _lastTermination.value = null
    }

    fun setShadeMonitorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setShadeMonitorEnabled(enabled)
            if (enabled) {
                ProcessMonitorService.start(getApplication())
            } else {
                ProcessMonitorService.stop(getApplication())
            }
            delay(150L)
            _isShadeRunning.value = ProcessMonitorService.isServiceRunning
        }
    }

    fun setAutoStartShadeOnMinimize(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoStartShadeOnMinimize(enabled)
        }
    }

    fun setRefreshIntervalMs(intervalMs: Long) {
        viewModelScope.launch {
            prefsRepo.setRefreshIntervalMs(intervalMs)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            prefsRepo.setThemeMode(mode)
        }
    }

    fun setThresholdAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setThresholdAlertsEnabled(enabled)
        }
    }

    fun setCpuAlertThresholdPercent(percent: Int) {
        viewModelScope.launch {
            prefsRepo.setCpuAlertThresholdPercent(percent)
        }
    }

    fun setRamAlertThresholdMb(ramMb: Int) {
        viewModelScope.launch {
            prefsRepo.setRamAlertThresholdMb(ramMb)
        }
    }

    fun syncShadeRunningState() {
        _isShadeRunning.value = ProcessMonitorService.isServiceRunning
    }

    private fun applyFilterAndSort(
        processes: List<ProcessInfo>,
        filter: ProcessFilter,
        sort: ProcessSort,
        query: String
    ): List<ProcessInfo> {
        val trimmed = query.trim().lowercase()
        val filtered = processes.filter { proc ->
            val matchesFilter = when (filter) {
                ProcessFilter.ALL -> true
                ProcessFilter.FOREGROUND -> proc.isForeground
                ProcessFilter.BACKGROUND -> !proc.isForeground
            }
            val matchesQuery = trimmed.isEmpty() ||
                proc.appName.lowercase().contains(trimmed) ||
                proc.packageName.lowercase().contains(trimmed) ||
                proc.processName.lowercase().contains(trimmed)
            matchesFilter && matchesQuery
        }

        return when (sort) {
            ProcessSort.CPU_DESC -> filtered.sortedWith(
                compareByDescending<ProcessInfo> { it.cpuPercent }
                    .thenByDescending { it.ramBytes ?: -1L }
                    .thenByDescending { it.batteryUsagePercent }
                    .thenByDescending { it.isForeground }
                    .thenBy { it.appName.lowercase() }
            )

            ProcessSort.RAM_DESC -> filtered.sortedWith(
                compareByDescending<ProcessInfo> { it.ramBytes ?: -1L }
                    .thenByDescending { it.cpuPercent }
                    .thenByDescending { it.batteryUsagePercent }
                    .thenByDescending { it.isForeground }
                    .thenBy { it.appName.lowercase() }
            )

            ProcessSort.BATTERY_DESC -> filtered.sortedWith(
                compareByDescending<ProcessInfo> { it.batteryUsagePercent }
                    .thenByDescending { it.cpuPercent }
                    .thenByDescending { it.ramBytes ?: -1L }
                    .thenByDescending { it.isForeground }
                    .thenBy { it.appName.lowercase() }
            )
        }
    }

    private data class FilterControls(
        val selected: Set<String>,
        val filter: ProcessFilter,
        val sort: ProcessSort,
        val searchQuery: String,
        val inspectedPackageName: String?
    )

    private data class StatusBundle(
        val isRefreshing: Boolean,
        val isTerminating: Boolean,
        val lastTermination: TerminationResult?,
        val isShadeRunning: Boolean,
        val preferences: UserPreferences
    )
}
