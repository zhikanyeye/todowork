package com.yangshizi.todo.data.sync

import android.util.Log
import com.yangshizi.todo.data.database.PomodoroLogEntity
import com.yangshizi.todo.data.database.TaskEntity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

object BackupHelper {
    private const val TAG = "BackupHelper"
    const val CURRENT_BACKUP_VERSION = 1
    private const val MAX_IMPORTED_LOG_MINUTES = 24 * 60L
    private const val MIN_VALID_TIMESTAMP_MS = 946684800000L // 2000-01-01
    private const val MAX_VALID_TIMESTAMP_MS = 4102444799000L // 2099-12-31
    private val cloudTransport = BackupCloudTransport()


    // Serialize database lists to JSON string
    fun serializeData(tasks: List<TaskEntity>, logs: List<PomodoroLogEntity>): String {
        try {
            val root = JSONObject().put("version", CURRENT_BACKUP_VERSION)
            
            val tasksArray = JSONArray()
            tasks.forEach { task ->
                val jt = JSONObject().apply {
                    put("id", task.id)
                    put("title", task.title)
                    put("description", task.description)
                    put("isCompleted", task.isCompleted)
                    put("category", task.category)
                    put("dueDate", task.dueDate ?: JSONObject.NULL)
                    put("estimatedPomodoros", task.estimatedPomodoros)
                    put("completedPomodoros", task.completedPomodoros)
                    put("timerMode", task.timerMode)
                    put("workDurationMin", task.workDurationMin ?: JSONObject.NULL)
                    put("breakDurationMin", task.breakDurationMin ?: JSONObject.NULL)
                    put("longBreakDurationMin", task.longBreakDurationMin ?: JSONObject.NULL)
                    put("lastUpdated", task.lastUpdated)
                }
                tasksArray.put(jt)
            }
            root.put("tasks", tasksArray)

            val logsArray = JSONArray()
            logs.forEach { log ->
                val jlog = JSONObject().apply {
                    put("id", log.id)
                    put("taskId", log.taskId ?: JSONObject.NULL)
                    put("taskTitle", log.taskTitle)
                    put("timestamp", log.timestamp)
                    put("durationMinutes", log.durationMinutes)
                    put("category", log.category)
                }
                logsArray.put(jlog)
            }
            root.put("logs", logsArray)
            root.put("backupTime", System.currentTimeMillis())

            return root.toString(2)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to serialize backup data", e)
            return ""
        }
    }

    data class RestoreValidation(
        val data: Pair<List<TaskEntity>, List<PomodoroLogEntity>>? = null,
        val error: String? = null
    ) {
        val isValid: Boolean get() = data != null
    }

    /** Safe entry point used by existing destructive restore callers. No record is silently skipped. */
    fun deserializeData(jsonString: String): Pair<List<TaskEntity>, List<PomodoroLogEntity>>? =
        validateForRestore(jsonString).data

    /** UI/VM callers can inspect the error and counts before asking the repository to replace data. */
    fun validateForRestore(jsonString: String): RestoreValidation {
        return try {
            require(jsonString.length <= BackupCloudTransport.MAX_BACKUP_BYTES &&
                jsonString.toByteArray(Charsets.UTF_8).size <= BackupCloudTransport.MAX_BACKUP_BYTES) {
                "Backup exceeds size limit"
            }
            require(BackupJsonSyntax.isCompleteJson(jsonString)) { "Incomplete or invalid JSON" }
            val root = JSONObject(jsonString)
            val versioned = root.has("version")
            if (versioned) require(root.strictLong("version") == CURRENT_BACKUP_VERSION.toLong()) {
                "Unsupported backup version"
            }
            // Full snapshots only: a missing collection must not erase the other local collection.
            val tasksArray = root.requiredArray(if (versioned) listOf("tasks") else listOf("tasks", "taskList", "todos"))
            val logsArray = root.requiredArray(if (versioned) listOf("logs") else listOf("logs", "pomodoroLogs", "history", "records", "focusLogs"))
            val tasks = (0 until tasksArray.length()).map { index ->
                val task = tasksArray.optJSONObject(index) ?: error("Invalid task at index $index")
                validateTask(task, versioned)
                val parsed = parseTask(task) ?: error("Invalid task at index $index")
                if (versioned) parsed.copy(
                    dueDate = task.strictNullableLong("dueDate"),
                    lastUpdated = task.strictLong("lastUpdated")
                ) else parsed
            }
            val logs = (0 until logsArray.length()).map { index ->
                val log = logsArray.optJSONObject(index) ?: error("Invalid log at index $index")
                validateLog(log, versioned)
                val parsed = parseLog(log) ?: error("Invalid log at index $index")
                if (versioned) parsed.copy(timestamp = log.strictLong("timestamp")) else parsed
            }
            require(tasks.map { it.id }.filter { it > 0 }.let { it.size == it.toSet().size }) { "Duplicate task IDs" }
            require(logs.map { it.id }.filter { it > 0 }.let { it.size == it.toSet().size }) { "Duplicate log IDs" }
            RestoreValidation(tasks to logs)
        } catch (e: Exception) {
            RestoreValidation(error = e.message ?: "Invalid backup")
        }
    }

    private fun JSONObject.requiredArray(names: List<String>): JSONArray {
        val present = names.filter(::has)
        require(present.size == 1) { "Missing or ambiguous ${names.first()} collection" }
        return opt(present.single()) as? JSONArray ?: error("Invalid ${names.first()} collection")
    }

    private fun JSONObject.strictLong(name: String): Long {
        val value = opt(name)
        require(value is Int || value is Long) { "Invalid integer: $name" }
        return (value as Number).toLong()
    }

    private fun JSONObject.strictNullableLong(name: String): Long? =
        if (isNull(name)) null else strictLong(name)

    private fun validateTask(task: JSONObject, versioned: Boolean) {
        validateStrings(task, listOf("title", "name", "taskTitle", "description", "note", "remark", "category", "type", "timerMode"))
        require(listOf("title", "name", "taskTitle").any { task.opt(it) is String }) { "Task title missing" }
        validateIntegers(task, listOf("id", "taskId"), 0, Int.MAX_VALUE.toLong())
        validateIntegers(task, listOf("estimatedPomodoros", "estimatePomodoros"), 1, 999)
        validateIntegers(task, listOf("completedPomodoros", "pomodoros", "finishedPomodoros"), 0, 999_999)
        validateIntegers(task, listOf("workDurationMin", "breakDurationMin", "longBreakDurationMin"), 1, Int.MAX_VALUE.toLong(), nullable = true)
        listOf("isCompleted", "completed").filter(task::has).forEach {
            require(task.opt(it) is Boolean) { "Invalid boolean: $it" }
        }
        if (task.has("timerMode")) require(task.opt("timerMode") in listOf("countdown", "countup")) { "Invalid timer mode" }
        listOf("dueDate", "deadline", "lastUpdated", "updatedAt").filter(task::has).forEach {
            if (!task.isNull(it)) require(normalizeTimestamp(task.strictLong(it)) != null) { "Invalid timestamp: $it" }
        }
        if (versioned) {
            require(listOf("id", "title", "description", "isCompleted", "category", "dueDate", "estimatedPomodoros", "completedPomodoros", "timerMode", "workDurationMin", "breakDurationMin", "longBreakDurationMin", "lastUpdated").all(task::has)) { "Incomplete versioned task" }
            require(task.strictLong("lastUpdated") in MIN_VALID_TIMESTAMP_MS..MAX_VALID_TIMESTAMP_MS)
            task.strictNullableLong("dueDate")?.let { require(it in MIN_VALID_TIMESTAMP_MS..MAX_VALID_TIMESTAMP_MS) }
        }
        // calendarEventId is intentionally ignored, even in legacy input: IDs belong to one device.
    }

    private fun validateLog(log: JSONObject, versioned: Boolean) {
        validateStrings(log, listOf("taskTitle", "title", "taskName", "name", "category", "type", "tag"))
        require(listOf("taskTitle", "title", "taskName", "name").any { log.opt(it) is String }) { "Log title missing" }
        validateIntegers(log, listOf("id", "logId"), 0, Int.MAX_VALUE.toLong())
        validateIntegers(log, listOf("taskId"), 1, Int.MAX_VALUE.toLong(), nullable = true)
        val durationNames = listOf("durationMinutes", "minutes", "focusMinutes", "elapsedMinutes", "workMinutes", "durationSeconds", "seconds", "elapsedSeconds", "durationMillis", "milliseconds", "elapsedMillis", "duration", "elapsed", "length")
        require(durationNames.any(log::has)) { "Log duration missing" }
        validateIntegers(log, durationNames, 1, Long.MAX_VALUE)
        val duration = readDurationMinutes(log)
        require(duration != null) { "Invalid log duration" }
        require(readTimestamp(log) != null) { "Invalid log timestamp" }
        if (versioned) {
            require(listOf("id", "taskId", "taskTitle", "timestamp", "durationMinutes", "category").all(log::has)) { "Incomplete versioned log" }
            require(log.strictLong("timestamp") in MIN_VALID_TIMESTAMP_MS..MAX_VALID_TIMESTAMP_MS)
            require(log.strictLong("durationMinutes") in 1..MAX_IMPORTED_LOG_MINUTES)
        }
    }

    private fun validateStrings(obj: JSONObject, names: List<String>) {
        names.filter(obj::has).forEach { require(obj.opt(it) is String) { "Invalid string: $it" } }
    }

    private fun validateIntegers(obj: JSONObject, names: List<String>, min: Long, max: Long, nullable: Boolean = false) {
        names.filter(obj::has).forEach { name ->
            if (!(nullable && obj.isNull(name))) require(obj.strictLong(name) in min..max) { "Out of range: $name" }
        }
    }

    /** Tolerant, non-destructive legacy migration only. Never use to authorize replace-all restore. */
    fun normalizeLegacyData(jsonString: String): Pair<List<TaskEntity>, List<PomodoroLogEntity>>? {
        try {
            val trimmed = jsonString.trim()
            val root = if (trimmed.startsWith("[")) {
                JSONObject().put("logs", JSONArray(trimmed))
            } else {
                JSONObject(trimmed)
            }
            
            val tasksList = mutableListOf<TaskEntity>()
            val tasksArray = root.optArray("tasks", "taskList", "todos")
            if (tasksArray != null) {
                for (i in 0 until tasksArray.length()) {
                    val jt = tasksArray.optJSONObject(i) ?: continue
                    parseTask(jt)?.let(tasksList::add)
                }
            }

            val logsList = mutableListOf<PomodoroLogEntity>()
            val logsArray = root.optArray("logs", "pomodoroLogs", "history", "records", "focusLogs")
            if (logsArray != null) {
                for (i in 0 until logsArray.length()) {
                    val jl = logsArray.optJSONObject(i) ?: continue
                    parseLog(jl)?.let(logsList::add)
                }
            }

            return Pair(tasksList, logsList)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to deserialize backup data", e)
            return null
        }
    }

    private fun parseTask(jt: JSONObject): TaskEntity? {
        return kotlin.runCatching {
            val title = jt.cleanString("title", "name", "taskTitle", default = "未命名任务")
            TaskEntity(
                id = jt.intOrNull("id", "taskId")?.takeIf { it > 0 } ?: 0,
                title = title,
                description = jt.cleanString("description", "note", "remark", default = ""),
                isCompleted = jt.optBoolean("isCompleted", jt.optBoolean("completed", false)),
                category = jt.cleanString("category", "type", default = "工作"),
                dueDate = jt.longOrNull("dueDate", "deadline")?.let(::normalizeTimestamp),
                estimatedPomodoros = jt.intOrNull("estimatedPomodoros", "estimatePomodoros")
                    ?.coerceIn(1, 999)
                    ?: 1,
                completedPomodoros = jt.intOrNull("completedPomodoros", "pomodoros", "finishedPomodoros")
                    ?.coerceIn(0, 999_999)
                    ?: 0,
                timerMode = jt.cleanString("timerMode", default = "countdown").let {
                    if (it == "countup") "countup" else "countdown"
                },
                workDurationMin = jt.intOrNull("workDurationMin")?.takeIf { it > 0 },
                breakDurationMin = jt.intOrNull("breakDurationMin")?.takeIf { it > 0 },
                longBreakDurationMin = jt.intOrNull("longBreakDurationMin")?.takeIf { it > 0 },
                calendarEventId = null,
                lastUpdated = jt.longOrNull("lastUpdated", "updatedAt")
                    ?.let(::normalizeTimestamp)
                    ?: System.currentTimeMillis()
            )
        }.getOrNull()
    }

    private fun parseLog(jl: JSONObject): PomodoroLogEntity? {
        return kotlin.runCatching {
            val timestamp = readTimestamp(jl) ?: return null
            val durationMinutes = readDurationMinutes(jl) ?: return null
            PomodoroLogEntity(
                id = jl.intOrNull("id", "logId")?.takeIf { it > 0 } ?: 0,
                taskId = jl.intOrNull("taskId")?.takeIf { it > 0 },
                taskTitle = jl.cleanString("taskTitle", "title", "taskName", "name", default = "自由专注"),
                timestamp = timestamp,
                durationMinutes = durationMinutes,
                category = jl.cleanString("category", "type", "tag", default = "工作")
            )
        }.getOrNull()
    }

    private fun readTimestamp(obj: JSONObject): Long? {
        val raw = obj.longOrNull("timestamp", "time", "createdAt", "startTime", "completedAt", "endTime", "date")
        if (raw != null) return normalizeTimestamp(raw)

        val dateText = obj.cleanStringOrNull("timestamp", "time", "createdAt", "startTime", "completedAt", "endTime", "date")
        return dateText?.let(::parseDateTimestamp)?.let(::normalizeTimestamp)
    }

    private fun readDurationMinutes(obj: JSONObject): Int? {
        val explicitMinutes = obj.longOrNull(
            "durationMinutes",
            "minutes",
            "focusMinutes",
            "elapsedMinutes",
            "workMinutes"
        )
        if (explicitMinutes != null) return normalizeDurationMinutes(explicitMinutes)

        val seconds = obj.longOrNull("durationSeconds", "seconds", "elapsedSeconds")
        if (seconds != null) return normalizeDurationMinutes(ceilDiv(seconds, 60L))

        val millis = obj.longOrNull("durationMillis", "milliseconds", "elapsedMillis")
        if (millis != null) return normalizeDurationMinutes(ceilDiv(millis, 60_000L))

        val ambiguous = obj.longOrNull("duration", "elapsed", "length") ?: return 25
        val inferredMinutes = when {
            ambiguous > MAX_IMPORTED_LOG_MINUTES * 60L -> ceilDiv(ambiguous, 60_000L)
            ambiguous > MAX_IMPORTED_LOG_MINUTES -> ceilDiv(ambiguous, 60L)
            else -> ambiguous
        }
        return normalizeDurationMinutes(inferredMinutes)
    }

    private fun normalizeTimestamp(raw: Long): Long? {
        if (raw == Long.MIN_VALUE || raw == 0L) return null
        val abs = if (raw < 0) -raw else raw
        val millis = when {
            abs in 1L..99_999_999_999L -> raw * 1000L
            abs > 99_999_999_999_999L -> raw / 1000L
            else -> raw
        }
        return millis.takeIf { it in MIN_VALID_TIMESTAMP_MS..MAX_VALID_TIMESTAMP_MS }
    }

    private fun normalizeDurationMinutes(minutes: Long): Int? {
        if (minutes <= 0L) return null
        return minutes.coerceAtMost(MAX_IMPORTED_LOG_MINUTES).toInt()
    }

    private fun parseDateTimestamp(value: String): Long? {
        val patterns = listOf(
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd"
        )
        return patterns.firstNotNullOfOrNull { pattern ->
            kotlin.runCatching {
                SimpleDateFormat(pattern, Locale.US).parse(value)?.time
            }.getOrNull()
        }
    }

    private fun JSONObject.optArray(vararg names: String): JSONArray? {
        for (name in names) {
            val value = opt(name)
            if (value is JSONArray) return value
        }
        return null
    }

    private fun JSONObject.cleanString(vararg names: String, default: String): String {
        return cleanStringOrNull(*names) ?: default
    }

    private fun JSONObject.cleanStringOrNull(vararg names: String): String? {
        for (name in names) {
            if (!has(name) || isNull(name)) continue
            val raw = opt(name)
            if (raw is String) return raw
        }
        return null
    }

    private fun JSONObject.longOrNull(vararg names: String): Long? {
        for (name in names) {
            if (!has(name) || isNull(name)) continue
            val value = opt(name)
            when (value) {
                is Number -> return value.toLong()
                is String -> value.trim().toLongOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun JSONObject.intOrNull(vararg names: String): Int? {
        val value = longOrNull(*names) ?: return null
        return value.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()
    }

    private fun ceilDiv(value: Long, divisor: Long): Long {
        if (value <= 0L) return 0L
        return value / divisor + if (value % divisor == 0L) 0L else 1L
    }

    /** Uploads only validated snapshots; email is retained for source compatibility, never transmitted. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun uploadToCloud(jsonString: String, email: String): String? =
        cloudTransport.upload(jsonString) { validateForRestore(it).isValid }

    /** Bare codes are ambiguous across providers and intentionally no longer accepted. */
    suspend fun downloadFromCloud(blobId: String): String? =
        cloudTransport.download(blobId) { validateForRestore(it).isValid }
}
