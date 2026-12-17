package com.example.data

import java.util.Locale

object Formatters {
    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb)
        }
    }

    fun formatBytesCompact(bytes: Long): String {
        if (bytes <= 0L) return "0M"
        val mb = bytes / (1024.0 * 1024.0)
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.1fG", gb)
            mb >= 100.0 -> String.format(Locale.US, "%.0fM", mb)
            else -> String.format(Locale.US, "%.1fM", mb)
        }
    }

    fun formatPercent(value: Float): String {
        val clamped = value.coerceIn(0f, 100f)
        return if (clamped >= 10f || clamped == 0f) {
            String.format(Locale.US, "%.0f%%", clamped)
        } else {
            String.format(Locale.US, "%.1f%%", clamped)
        }
    }

    fun formatUptime(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        return if (hours > 0) {
            "${hours}h ${minutes}m"
        } else {
            "${minutes}m ${seconds % 60}s"
        }
    }

    fun formatMhz(mhz: Int?): String {
        if (mhz == null || mhz <= 0) return "--"
        return if (mhz >= 1000) {
            String.format(Locale.US, "%.2f GHz", mhz / 1000f)
        } else {
            "$mhz MHz"
        }
    }

    fun formatDurationShort(ms: Long): String {
        if (ms <= 0L) return "0s"
        val totalSec = ms / 1000L
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            hours > 0 -> "${hours}h ${mins}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatMinutesEta(totalMinutes: Long?): String {
        if (totalMinutes == null || totalMinutes <= 0L) return "--"
        val capped = totalMinutes.coerceAtMost(99L * 60L)
        val hours = capped / 60L
        val mins = capped % 60L
        return when {
            hours >= 24L -> ">24h"
            hours > 0L -> "~${hours}h ${mins}m"
            else -> "~${mins}m"
        }
    }
}
