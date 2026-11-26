package com.yangshizi.todo.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "pomodoro_logs", indices = [Index(value = ["sessionId"], unique = true)])
data class PomodoroLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val taskId: Int? = null,
    val taskTitle: String,
    val timestamp: Long = System.currentTimeMillis(),
    val durationMinutes: Int = 25,
    val category: String = "工作",
    val sessionId: String? = null
)
