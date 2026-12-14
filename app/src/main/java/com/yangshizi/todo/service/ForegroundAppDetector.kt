package com.yangshizi.todo.service

import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build

/** Shared foreground-package lookup for activity and service guard layers. */
object ForegroundAppDetector {
    fun currentPackage(context: Context): String? {
        val usage = context.getSystemService(UsageStatsManager::class.java)
        val end = System.currentTimeMillis()
        val fromEvents = runCatching {
            val events = usage?.queryEvents(end - 4000, end) ?: return@runCatching null
            val event = UsageEvents.Event()
            var latest: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) latest = event.packageName
                } else if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    latest = event.packageName
                }
            }
            latest
        }.getOrNull()
        if (fromEvents != null) return fromEvents

        val fromStats = runCatching {
            val start = end - 20_000
            usage?.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
                ?.maxByOrNull { it.lastTimeUsed }
                ?.takeIf { it.lastTimeUsed >= start }
                ?.packageName
        }.getOrNull()
        if (fromStats != null) return fromStats

        @Suppress("DEPRECATION")
        return runCatching {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.getRunningTasks(1).firstOrNull()?.topActivity?.packageName
        }.getOrNull()
    }

    fun isAllowedForeground(context: Context, ownPackage: String): Boolean {
        val current = currentPackage(context)
        return current == ownPackage || (current != null && WhitelistManager.getInstance(context).isWhitelisted(current))
    }
}
