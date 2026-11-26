package com.yangshizi.todo

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import androidx.test.core.app.ApplicationProvider
import com.yangshizi.todo.data.sync.CalendarEventPlan
import com.yangshizi.todo.data.sync.CalendarSyncHelper
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CalendarSyncHelperTest {
    private lateinit var context: Context
    private lateinit var provider: FakeCalendar

    class FakeCalendar : ContentProvider() {
        val calendars = mutableListOf<Map<String, Any?>>()
        val events = mutableMapOf<Long, Map<String, Any?>>()
        val inserted = mutableListOf<ContentValues>()
        val updated = mutableListOf<ContentValues>()
        var deletes = 0
        var updateCount = 1
        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            val columns = projection ?: emptyArray()
            val id = uri.lastPathSegment?.toLongOrNull()
            val rows = if (uri.pathSegments.first() == "calendars") {
                calendars.filter { id == null || it["_id"] == id }
            } else listOfNotNull(events[id])
            return MatrixCursor(columns).apply {
                rows.forEach { row -> addRow(columns.map { row[it] }.toTypedArray()) }
            }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            inserted.add(ContentValues(values))
            return Uri.withAppendedPath(CalendarContract.Events.CONTENT_URI, "99")
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            updated.add(ContentValues(values))
            return updateCount
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deletes++
            return 1
        }
    }

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        provider = FakeCalendar()
        ShadowContentResolver.registerProviderInternal(CalendarContract.AUTHORITY, provider)
    }

    private fun calendar(id: Long, primary: Int = 0, visible: Int = 1, access: Int = 500) =
        mapOf("_id" to id, "isPrimary" to primary, "visible" to visible, "calendar_access_level" to access)

    private fun event(start: Long, calendarId: Long = 7, owned: Boolean = true) = mapOf(
        "dtstart" to start, "calendar_id" to calendarId, "eventTimezone" to "UTC", "deleted" to 0,
        "description" to if (owned) CalendarEventPlan.OWNER_MARKER else "personal event",
        "customAppPackage" to if (owned) context.packageName else "another.app")

    @Test
    fun `new recurrence uses UTC midnight P1D no DTEND and writable visible calendar`() {
        provider.calendars.addAll(listOf(calendar(1, primary = 1, access = 200),
            calendar(2, primary = 1, visible = 0), calendar(7)))
        val due = System.currentTimeMillis() + 5 * CalendarEventPlan.DAY_MILLIS
        assertEquals(99L, CalendarSyncHelper.syncTaskToCalendar(context, "task", "details", due, null))
        val values = provider.inserted.single()
        assertEquals(7L, values.getAsLong(CalendarContract.Events.CALENDAR_ID))
        assertEquals("UTC", values.getAsString(CalendarContract.Events.EVENT_TIMEZONE))
        assertEquals("P1D", values.getAsString(CalendarContract.Events.DURATION))
        assertNull(values.get(CalendarContract.Events.DTEND))
        assertEquals(0L, values.getAsLong(CalendarContract.Events.DTSTART) % CalendarEventPlan.DAY_MILLIS)
        assertTrue(values.getAsString(CalendarContract.Events.RRULE).matches(Regex("FREQ=DAILY;UNTIL=\\d{8}")))
    }

    @Test
    fun `no eligible calendar or permission fails without id one fallback`() {
        assertNull(CalendarSyncHelper.syncTaskToCalendar(context, "task", "", System.currentTimeMillis(), null))
        assertTrue(provider.inserted.isEmpty())
        provider.calendars.add(calendar(7))
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.WRITE_CALENDAR)
        assertNull(CalendarSyncHelper.syncTaskToCalendar(context, "task", "", System.currentTimeMillis(), null))
        assertTrue(provider.inserted.isEmpty())
    }

    @Test
    fun `update retains start and calendar instead of moving into new default`() {
        val now = System.currentTimeMillis()
        val start = CalendarEventPlan.utcMidnight(now - 10 * CalendarEventPlan.DAY_MILLIS, TimeZone.getDefault())
        provider.events[4] = event(start)
        provider.calendars.addAll(listOf(calendar(7), calendar(8, primary = 1)))
        assertEquals(4L, CalendarSyncHelper.syncTaskToCalendar(context, "updated", "", now, 4))
        val values = provider.updated.single()
        assertEquals(start, values.getAsLong(CalendarContract.Events.DTSTART))
        assertFalse(values.containsKey(CalendarContract.Events.CALENDAR_ID))
        assertTrue(provider.inserted.isEmpty())
    }

    @Test
    fun `unowned or missing existing events never update delete or insert replacement`() {
        provider.calendars.add(calendar(7))
        provider.events[4] = event(System.currentTimeMillis(), owned = false)
        listOf(4L, 5L).forEach { id ->
            assertNull(CalendarSyncHelper.syncTaskToCalendar(context, "task", "", System.currentTimeMillis(), id))
            CalendarSyncHelper.removeCalendarEvent(context, id)
        }
        assertTrue(provider.updated.isEmpty())
        assertTrue(provider.inserted.isEmpty())
        assertEquals(0, provider.deletes)
    }

    @Test
    fun `due before existing start and zero row update return failure without insertion`() {
        val start = CalendarEventPlan.utcMidnight(System.currentTimeMillis(), TimeZone.getDefault())
        provider.calendars.add(calendar(7))
        provider.events[4] = event(start)
        assertNull(CalendarSyncHelper.syncTaskToCalendar(context, "task", "", start - 2 * CalendarEventPlan.DAY_MILLIS, 4))
        assertTrue(provider.updated.isEmpty())
        provider.updateCount = 0
        assertNull(CalendarSyncHelper.syncTaskToCalendar(context, "task", "", start + 2 * CalendarEventPlan.DAY_MILLIS, 4))
        assertEquals(1, provider.updated.size)
        assertTrue(provider.inserted.isEmpty())
        CalendarSyncHelper.removeCalendarEvent(context, 4)
        assertEquals(1, provider.deletes)
    }
}
