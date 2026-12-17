package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.MonitorEventRecord
import com.example.model.MonitorEventType
import com.example.model.UserPreferences
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.procPulseDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "procpulse_prefs"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val SHADE_MONITOR_ENABLED = booleanPreferencesKey("shade_monitor_enabled")
        val AUTO_START_SHADE_ON_MINIMIZE = booleanPreferencesKey("auto_start_shade_on_minimize")
        val REFRESH_INTERVAL_MS = longPreferencesKey("refresh_interval_ms")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THRESHOLD_ALERTS_ENABLED = booleanPreferencesKey("threshold_alerts_enabled")
        val CPU_ALERT_THRESHOLD_PERCENT = intPreferencesKey("cpu_alert_threshold_percent")
        val RAM_ALERT_THRESHOLD_MB = intPreferencesKey("ram_alert_threshold_mb")
        val PROTECTED_PACKAGES = stringSetPreferencesKey("protected_packages")
        val EVENT_HISTORY_JSON = stringPreferencesKey("event_history_json")
        val TOTAL_FREED_BYTES = longPreferencesKey("total_freed_bytes")
    }

    val preferencesFlow: Flow<UserPreferences> = context.procPulseDataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val themeMode = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.DARK)
        UserPreferences(
            shadeMonitorEnabled = prefs[Keys.SHADE_MONITOR_ENABLED] ?: false,
            autoStartShadeOnMinimize = prefs[Keys.AUTO_START_SHADE_ON_MINIMIZE] ?: true,
            refreshIntervalMs = (prefs[Keys.REFRESH_INTERVAL_MS] ?: 2000L).coerceIn(1000L, 10000L),
            themeMode = themeMode,
            thresholdAlertsEnabled = prefs[Keys.THRESHOLD_ALERTS_ENABLED] ?: true,
            cpuAlertThresholdPercent = (prefs[Keys.CPU_ALERT_THRESHOLD_PERCENT] ?: 50).coerceIn(10, 95),
            ramAlertThresholdMb = (prefs[Keys.RAM_ALERT_THRESHOLD_MB] ?: 250).coerceIn(50, 2048),
            protectedPackages = prefs[Keys.PROTECTED_PACKAGES] ?: emptySet()
        )
    }

    val eventHistoryFlow: Flow<List<MonitorEventRecord>> = context.procPulseDataStore.data.map { prefs ->
        parseEventHistory(prefs[Keys.EVENT_HISTORY_JSON])
    }

    val totalFreedBytesFlow: Flow<Long> = context.procPulseDataStore.data.map { prefs ->
        prefs[Keys.TOTAL_FREED_BYTES] ?: 0L
    }

    suspend fun getProtectedPackages(): Set<String> {
        return runCatching { preferencesFlow.first().protectedPackages }.getOrDefault(emptySet())
    }

    suspend fun setShadeMonitorEnabled(enabled: Boolean) {
        context.procPulseDataStore.edit { it[Keys.SHADE_MONITOR_ENABLED] = enabled }
    }

    suspend fun setAutoStartShadeOnMinimize(enabled: Boolean) {
        context.procPulseDataStore.edit { it[Keys.AUTO_START_SHADE_ON_MINIMIZE] = enabled }
    }

    suspend fun setRefreshIntervalMs(intervalMs: Long) {
        context.procPulseDataStore.edit {
            it[Keys.REFRESH_INTERVAL_MS] = intervalMs.coerceIn(1000L, 10000L)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.procPulseDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setThresholdAlertsEnabled(enabled: Boolean) {
        context.procPulseDataStore.edit { it[Keys.THRESHOLD_ALERTS_ENABLED] = enabled }
    }

    suspend fun setCpuAlertThresholdPercent(percent: Int) {
        context.procPulseDataStore.edit {
            it[Keys.CPU_ALERT_THRESHOLD_PERCENT] = percent.coerceIn(10, 95)
        }
    }

    suspend fun setRamAlertThresholdMb(ramMb: Int) {
        context.procPulseDataStore.edit {
            it[Keys.RAM_ALERT_THRESHOLD_MB] = ramMb.coerceIn(50, 2048)
        }
    }

    suspend fun toggleProtectedPackage(packageName: String) {
        context.procPulseDataStore.edit { prefs ->
            val current = prefs[Keys.PROTECTED_PACKAGES] ?: emptySet()
            prefs[Keys.PROTECTED_PACKAGES] = if (packageName in current) {
                current - packageName
            } else {
                current + packageName
            }
        }
    }

    suspend fun removeProtectedPackage(packageName: String) {
        context.procPulseDataStore.edit { prefs ->
            val current = prefs[Keys.PROTECTED_PACKAGES] ?: emptySet()
            prefs[Keys.PROTECTED_PACKAGES] = current - packageName
        }
    }

    suspend fun logMonitorEvent(
        type: MonitorEventType,
        title: String,
        details: String,
        source: String,
        freedBytes: Long = 0L,
        affectedCount: Int = 0
    ) {
        val newRecord = MonitorEventRecord(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            type = type,
            title = title,
            details = details,
            source = source,
            freedBytes = freedBytes.coerceAtLeast(0L),
            affectedCount = affectedCount.coerceAtLeast(0)
        )
        context.procPulseDataStore.edit { prefs ->
            val existing = parseEventHistory(prefs[Keys.EVENT_HISTORY_JSON])
            val updated = (listOf(newRecord) + existing).take(MAX_HISTORY_RECORDS)
            prefs[Keys.EVENT_HISTORY_JSON] = serializeEventHistory(updated)
            if (freedBytes > 0L) {
                prefs[Keys.TOTAL_FREED_BYTES] = (prefs[Keys.TOTAL_FREED_BYTES] ?: 0L) + freedBytes
            }
        }
    }

    suspend fun clearEventHistory() {
        context.procPulseDataStore.edit { prefs ->
            prefs[Keys.EVENT_HISTORY_JSON] = "[]"
        }
    }

    private fun parseEventHistory(raw: String?): List<MonitorEventRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val typeStr = obj.optString("type", MonitorEventType.CLEANUP_SWEEP.name)
                    val type = runCatching { MonitorEventType.valueOf(typeStr) }
                        .getOrDefault(MonitorEventType.CLEANUP_SWEEP)
                    add(
                        MonitorEventRecord(
                            id = obj.optString("id", i.toString()),
                            timestampMs = obj.optLong("ts", 0L),
                            type = type,
                            title = obj.optString("title", ""),
                            details = obj.optString("details", ""),
                            source = obj.optString("source", "App"),
                            freedBytes = obj.optLong("freed", 0L),
                            affectedCount = obj.optInt("count", 0)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeEventHistory(records: List<MonitorEventRecord>): String {
        val array = JSONArray()
        records.forEach { rec ->
            array.put(
                JSONObject().apply {
                    put("id", rec.id)
                    put("ts", rec.timestampMs)
                    put("type", rec.type.name)
                    put("title", rec.title)
                    put("details", rec.details)
                    put("source", rec.source)
                    put("freed", rec.freedBytes)
                    put("count", rec.affectedCount)
                }
            )
        }
        return array.toString()
    }

    companion object {
        private const val MAX_HISTORY_RECORDS = 100

        @Volatile
        private var instance: PreferencesRepository? = null

        fun getInstance(context: Context): PreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: PreferencesRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
