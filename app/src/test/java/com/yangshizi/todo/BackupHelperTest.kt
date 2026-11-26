package com.yangshizi.todo

import com.yangshizi.todo.data.sync.BackupHelper
import com.yangshizi.todo.data.database.TaskEntity
import com.yangshizi.todo.data.database.PomodoroLogEntity
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupHelperTest {

  @Test
  fun `legacy history entries are normalized safely`() {
    val json =
      """
      {
        "history": [
          {
            "logId": 9,
            "taskName": "旧任务",
            "createdAt": 1719820800,
            "duration": 1500000,
            "type": "学习"
          },
          {
            "taskName": "坏记录",
            "timestamp": 0,
            "durationMinutes": 25,
            "category": "工作"
          }
        ]
      }
      """.trimIndent()

    val parsed = BackupHelper.normalizeLegacyData(json)

    assertNotNull(parsed)
    val logs = parsed!!.second
    assertEquals(1, logs.size)
    assertEquals("旧任务", logs[0].taskTitle)
    assertEquals(1719820800000L, logs[0].timestamp)
    assertEquals(25, logs[0].durationMinutes)
    assertEquals("学习", logs[0].category)
  }

  @Test
  fun `raw log arrays can be restored as local history`() {
    val json =
      """
      [
        {
          "title": "自由专注",
          "timestamp": 1719820800000,
          "durationMinutes": 30,
          "category": "工作"
        }
      ]
      """.trimIndent()

    val parsed = BackupHelper.normalizeLegacyData(json)

    assertNotNull(parsed)
    assertEquals(0, parsed!!.first.size)
    assertEquals(1, parsed.second.size)
    assertEquals(30, parsed.second[0].durationMinutes)
  }

  @Test
  fun `per task durations round trip through backup`() {
    val json =
      """
      {
        "tasks": [
          {
            "id": 1,
            "title": "自定义时长任务",
            "isCompleted": false,
            "category": "学习",
            "estimatedPomodoros": 3,
            "completedPomodoros": 1,
            "timerMode": "countdown",
            "workDurationMin": 45,
            "breakDurationMin": 8,
            "longBreakDurationMin": 20,
            "lastUpdated": 1719820800000
          },
          {
            "id": 2,
            "title": "旧版任务无时长字段",
            "isCompleted": false,
            "category": "工作",
            "estimatedPomodoros": 1,
            "timerMode": "countdown",
            "lastUpdated": 1719820800000
          }
        ]
      }
      """.trimIndent()

    val parsed = BackupHelper.normalizeLegacyData(json)

    assertNotNull(parsed)
    val tasks = parsed!!.first
    assertEquals(2, tasks.size)

    // 新备份：自定义时长完整还原
    assertEquals(45, tasks[0].workDurationMin)
    assertEquals(8, tasks[0].breakDurationMin)
    assertEquals(20, tasks[0].longBreakDurationMin)

    // 旧备份：无时长字段解析为 null（跟随全局设置）
    assertEquals(null, tasks[1].workDurationMin)
    assertEquals(null, tasks[1].breakDurationMin)
    assertEquals(null, tasks[1].longBreakDurationMin)

    // 序列化后再解析，字段保持一致
    val serialized = BackupHelper.serializeData(tasks, emptyList())
    val reparsed = BackupHelper.deserializeData(serialized)
    assertNotNull(reparsed)
    assertEquals(45, reparsed!!.first[0].workDurationMin)
    assertEquals(null, reparsed.first[1].longBreakDurationMin)
  }

  @Test
  fun `versioned round trip preserves strings exactly and drops device calendar ids`() {
    val text = "  \n" + "长文本😀\\\"".repeat(100) + "\t  "
    val task = TaskEntity(id = 7, title = text, description = text, category = "undefined",
      calendarEventId = 42L, lastUpdated = 1719820800000L)
    val log = PomodoroLogEntity(id = 3, taskId = 7, taskTitle = "null", category = "",
      timestamp = 1719820800000L)
    val json = BackupHelper.serializeData(listOf(task), listOf(log))
    val root = JSONObject(json)
    assertEquals(BackupHelper.CURRENT_BACKUP_VERSION, root.getInt("version"))
    assertFalse(root.getJSONArray("tasks").getJSONObject(0).has("calendarEventId"))
    val parsed = BackupHelper.deserializeData(json)!!
    assertEquals(task.copy(calendarEventId = null), parsed.first.single())
    assertEquals(log, parsed.second.single())
    root.getJSONArray("tasks").getJSONObject(0).put("calendarEventId", 999)
    assertNull(BackupHelper.deserializeData(root.toString())!!.first.single().calendarEventId)
    assertNull(BackupHelper.normalizeLegacyData(root.toString())!!.first.single().calendarEventId)
  }

  @Test
  fun `restore rejects unrecognized partial malformed and unsupported snapshots`() {
    val invalid = listOf("{}", "[]", "null", "<html>challenge</html>",
      """{"tasks":[],"logs":[]} trailing""",
      """{"tasks":[],"logs":[],}""", """{'tasks':[],'logs':[]}""",
      """{"tasks":[],"tasks":[],"logs":[]}""",
      """{"tasks":[]} """, """{"logs":[]} """,
      """{"tasks":null,"logs":[]} """, """{"tasks":{},"logs":[]} """,
      """{"version":2,"tasks":[],"logs":[]} """,
      """{"version":1.0,"tasks":[],"logs":[]} """,
      """{"tasks":[{"title":"valid"},null],"logs":[]} """,
      """{"tasks":[{"title":"valid"},{"title":4}],"logs":[]} """,
      """{"tasks":[],"logs":[{"title":"bad","timestamp":0,"durationMinutes":25}]} """)
    invalid.forEach { json ->
      assertNull(json, BackupHelper.deserializeData(json))
      assertFalse(json, BackupHelper.validateForRestore(json).isValid)
      assertNotNull(BackupHelper.validateForRestore(json).error)
    }
  }

  @Test
  fun `restore validates every record and rejects duplicate ids and coercions`() {
    val json = BackupHelper.serializeData(listOf(TaskEntity(id = 1, title = "good")), emptyList())
    val invalidFields = listOf("id" to 1.5, "estimatedPomodoros" to 0,
      "completedPomodoros" to -1, "isCompleted" to "false", "workDurationMin" to -1,
      "description" to JSONObject.NULL, "lastUpdated" to 0, "dueDate" to "oops")
    invalidFields.forEach { (key, value) ->
      val root = JSONObject(json)
      root.getJSONArray("tasks").getJSONObject(0).put(key, value)
      assertFalse(key, BackupHelper.validateForRestore(root.toString()).isValid)
    }
    val root = JSONObject(json)
    root.getJSONArray("tasks").put(root.getJSONArray("tasks").getJSONObject(0))
    assertFalse(BackupHelper.validateForRestore(root.toString()).isValid)
  }

  @Test
  fun `recognized complete legacy snapshots remain supported without truncating strings`() {
    val json = """{"todos":[{"name":"  ","description":"null","calendarEventId":3}],"history":[{"taskName":"legacy","createdAt":1719820800,"duration":1500000}]}"""
    val result = BackupHelper.validateForRestore(json)
    assertTrue(result.error, result.isValid)
    assertEquals("  ", result.data!!.first.single().title)
    assertEquals("null", result.data.first.single().description)
    assertNull(result.data.first.single().calendarEventId)
    assertEquals(25, result.data.second.single().durationMinutes)
    assertTrue(BackupHelper.validateForRestore("""{"version":1,"tasks":[],"logs":[]}""").isValid)
  }
}
