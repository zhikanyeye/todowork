package com.yangshizi.todo

import com.yangshizi.todo.data.sync.CalendarEventPlan
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.*
import org.junit.Test

class CalendarEventPlanTest {
    private fun instant(text: String): Long = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(text)!!.time

    @Test
    fun `positive offset uses local date at UTC midnight not the previous UTC date`() {
        val plan = CalendarEventPlan.create(instant("2026-11-20T12:30:00Z"), instant("2026-11-21T12:30:00Z"),
            TimeZone.getTimeZone("Pacific/Kiritimati"))!!
        assertEquals(instant("2026-11-21T00:00:00Z"), plan.startMillis)
        assertEquals("FREQ=DAILY;UNTIL=20261122", plan.recurrenceRule)
        assertEquals("P1D", CalendarEventPlan.DURATION)
    }

    @Test
    fun `negative offset uses previous local date with inclusive all day until`() {
        val plan = CalendarEventPlan.create(instant("2026-11-21T01:00:00Z"), instant("2026-11-22T01:00:00Z"),
            TimeZone.getTimeZone("America/Los_Angeles"))!!
        assertEquals(instant("2026-11-20T00:00:00Z"), plan.startMillis)
        assertEquals("FREQ=DAILY;UNTIL=20261121", plan.recurrenceRule)
    }

    @Test
    fun `DST spring and fall transitions keep UTC midnight and calendar day duration`() {
        val zone = TimeZone.getTimeZone("America/New_York")
        listOf("2026-03-08", "2026-11-01").forEach { date ->
            val plan = CalendarEventPlan.create(instant("${date}T12:00:00Z"), instant("${date}T23:00:00Z"), zone)!!
            assertEquals(instant("${date}T00:00:00Z"), plan.startMillis)
            assertEquals("FREQ=DAILY;UNTIL=${date.replace("-", "")}", plan.recurrenceRule)
        }
    }

    @Test
    fun `update retains start across zone changes and normalizes legacy local midnight`() {
        val start = instant("2026-11-10T00:00:00Z")
        val zone = TimeZone.getTimeZone("America/Los_Angeles")
        val plan = CalendarEventPlan.create(instant("2026-11-21T12:00:00Z"), instant("2026-11-23T12:00:00Z"), zone, start)!!
        assertEquals(start, plan.startMillis)
        val migrated = CalendarEventPlan.create(instant("2026-11-21T12:00:00Z"), instant("2026-11-23T12:00:00Z"), zone,
            instant("2026-11-09T16:00:00Z"), TimeZone.getTimeZone("Asia/Shanghai"))!!
        assertEquals(start, migrated.startMillis)
    }

    @Test
    fun `due before retained start fails and same day succeeds`() {
        val start = instant("2026-11-21T00:00:00Z")
        val zone = TimeZone.getTimeZone("UTC")
        assertNull(CalendarEventPlan.create(start, start - 1, zone))
        assertNull(CalendarEventPlan.create(start + CalendarEventPlan.DAY_MILLIS, start - 1, zone, start))
        assertNotNull(CalendarEventPlan.create(start, start, zone))
    }

    @Test
    fun `ownership and writable visibility fail closed`() {
        assertTrue(CalendarEventPlan.isOwned("our.app", "user edited description", "our.app"))
        assertTrue(CalendarEventPlan.isOwned(null, "details\n${CalendarEventPlan.LEGACY_MARKER}", "our.app"))
        assertTrue(CalendarEventPlan.isOwned(null, "details\n${CalendarEventPlan.OWNER_MARKER}", "our.app"))
        assertFalse(CalendarEventPlan.isOwned("other.app", CalendarEventPlan.OWNER_MARKER, "our.app"))
        assertFalse(CalendarEventPlan.isOwned(null, "unrelated", "our.app"))
        assertFalse(CalendarEventPlan.writableVisible(0, 700))
        assertFalse(CalendarEventPlan.writableVisible(1, 200))
        assertTrue(CalendarEventPlan.writableVisible(1, 500))
    }
}
