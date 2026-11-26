package com.yangshizi.todo.data.timer

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONObject
import java.util.UUID

/** A phase and its immutable attribution, saved only on state transitions. */
internal data class FocusSession(
    val id: String = UUID.randomUUID().toString(),
    val taskId: Int?,
    val taskTitle: String,
    val category: String,
    val countUp: Boolean,
    val phase: Phase,
    val totalMs: Long,
    val timeMs: Long,
    val running: Boolean = false,
    val elapsedAnchor: Long = 0,
    val wallAnchor: Long = 0,
    val bootCount: Int = -1,
    val completedAt: Long? = null
) {
    enum class Phase { WORK, SHORT_BREAK, LONG_BREAK }
    val isWork get() = phase == Phase.WORK
    val isBreak get() = !isWork
    val countsUp get() = isWork && countUp

    fun valueAt(elapsed: Long, wall: Long, boot: Int): Long {
        if (!running) return timeMs
        val delta = if (boot >= 0 && boot == bootCount && elapsed >= elapsedAnchor) {
            elapsed - elapsedAnchor
        } else {
            (wall - wallAnchor).coerceIn(0L, MAX_MS)
        }
        return if (countsUp) (timeMs + delta).coerceAtMost(MAX_MS) else (timeMs - delta).coerceAtLeast(0)
    }

    fun valueAt(context: Context): Long = valueAt(SystemClock.elapsedRealtime(), System.currentTimeMillis(), bootCount(context))

    fun resume(context: Context) = copy(
        running = true,
        elapsedAnchor = SystemClock.elapsedRealtime(),
        wallAnchor = System.currentTimeMillis(),
        bootCount = bootCount(context)
    )

    companion object {
        internal const val MAX_MS = Int.MAX_VALUE * 60_000L
        private fun bootCount(context: Context) = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
    }
}

internal object FocusSessionStore {
    const val KEY = "focus_session_snapshot"
    private fun prefs(context: Context) = context.getSharedPreferences("pomodoro_settings", Context.MODE_PRIVATE)

    fun read(context: Context): FocusSession? = decode(prefs(context).getString(KEY, null))

    fun save(context: Context, session: FocusSession?) {
        val edit = prefs(context).edit().remove("focus_start_elapsed").remove("focus_end_elapsed")
        if (session == null) edit.remove(KEY) else edit.putString(KEY, encode(session))
        if (session == null || session.isBreak || !session.running) {
            edit.putBoolean("strict_focus_active", false)
        }
        edit.apply()
    }

    fun hasSession(context: Context): Boolean = prefs(context).contains(KEY)

    fun isRunningWork(context: Context): Boolean = read(context)?.let {
        it.running && it.isWork && (it.countsUp || it.valueAt(context) > 0)
    } == true

    internal fun encode(session: FocusSession): String = JSONObject().apply {
        put("version", 2)
        put("id", session.id)
        put("taskId", session.taskId ?: JSONObject.NULL)
        put("taskTitle", session.taskTitle)
        put("category", session.category)
        put("countUp", session.countUp)
        put("phase", session.phase.name)
        put("totalMs", session.totalMs)
        put("timeMs", session.timeMs)
        put("running", session.running)
        put("elapsedAnchor", session.elapsedAnchor)
        put("wallAnchor", session.wallAnchor)
        put("bootCount", session.bootCount)
        put("completedAt", session.completedAt ?: JSONObject.NULL)
    }.toString()

    internal fun decode(raw: String?): FocusSession? = raw?.let {
        runCatching {
            val json = JSONObject(it)
            if (json.getInt("version") != 2) return null
            FocusSession(
                id = UUID.fromString(json.getString("id")).toString(),
                taskId = json.optInt("taskId").takeIf { id -> id > 0 },
                taskTitle = json.getString("taskTitle"),
                category = json.getString("category"),
                countUp = json.getBoolean("countUp"),
                phase = FocusSession.Phase.valueOf(json.getString("phase")),
                totalMs = json.getLong("totalMs"),
                timeMs = json.getLong("timeMs"),
                running = json.getBoolean("running"),
                elapsedAnchor = json.getLong("elapsedAnchor"),
                wallAnchor = json.getLong("wallAnchor"),
                bootCount = json.getInt("bootCount"),
                completedAt = json.optLong("completedAt").takeIf { whenMs -> whenMs > 0L }
            ).takeIf { session ->
                session.totalMs in 0..FocusSession.MAX_MS && session.timeMs in 0..FocusSession.MAX_MS &&
                    (if (session.countsUp) session.totalMs == 0L else session.totalMs > 0 && session.timeMs <= session.totalMs) &&
                    (!session.running || (session.wallAnchor > 0 && session.elapsedAnchor >= 0 && session.completedAt == null)) &&
                    (session.completedAt == null || session.isWork)
            }
        }.getOrNull()
    }
}
