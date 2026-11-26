package com.yangshizi.todo.data.sync

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Civil all-day dates encoded at UTC midnight, independent of DST and UTC offset. */
internal object CalendarEventPlan {
    private val utc: TimeZone get() = TimeZone.getTimeZone("UTC")
    const val DAY_MILLIS = 86_400_000L
    const val DURATION = "P1D"
    const val OWNER_MARKER = "[todowork:task-sync:v1]"
    const val LEGACY_MARKER = "(来自 💡洋柿子ToDo Pomodoro Planner 任务同步)"

    data class Plan(val startMillis: Long, val recurrenceRule: String)

    fun create(
        nowMillis: Long,
        dueDateMillis: Long,
        localZone: TimeZone,
        existingStartMillis: Long? = null,
        existingZone: TimeZone = localZone
    ): Plan? {
        // Preserve an existing UTC-midnight start, including when the device has changed zones.
        // Older app versions wrote local midnight; migrate that civil date, not today's date.
        val start = existingStartMillis?.let {
            if (Math.floorMod(it, DAY_MILLIS) == 0L) it else utcMidnight(it, existingZone)
        } ?: utcMidnight(nowMillis, localZone)
        val due = utcMidnight(dueDateMillis, localZone)
        if (due < start) return null
        val until = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = utc }.format(due)
        return Plan(start, "FREQ=DAILY;UNTIL=$until")
    }

    fun utcMidnight(timestamp: Long, localZone: TimeZone): Long {
        val local = Calendar.getInstance(localZone).apply { timeInMillis = timestamp }
        return Calendar.getInstance(utc).apply {
            clear()
            set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    fun isOwned(appPackage: String?, description: String?, expectedPackage: String): Boolean {
        // A conflicting owner is never overridden by a copied description marker.
        if (!appPackage.isNullOrBlank()) return appPackage == expectedPackage
        return description?.let { it.endsWith(OWNER_MARKER) || it.endsWith(LEGACY_MARKER) } == true
    }

    fun writableVisible(visible: Int, accessLevel: Int): Boolean = visible == 1 && accessLevel >= 500
}
