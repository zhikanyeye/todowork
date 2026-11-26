package com.yangshizi.todo.data.sync

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.TimeZone

object CalendarSyncHelper {
    private const val TAG = "CalendarSyncHelper"

    fun hasCalendarPermission(context: Context): Boolean {
        val writePerm = ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_CALENDAR)
        val readPerm = ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CALENDAR)
        return writePerm == PackageManager.PERMISSION_GRANTED && readPerm == PackageManager.PERMISSION_GRANTED
    }

    private fun getDefaultCalendarId(context: Context): Long? {
        var fallback: Long? = null
        context.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.VISIBLE, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL),
            "${CalendarContract.Calendars.VISIBLE} = ? AND ${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?",
            arrayOf("1", CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${CalendarContract.Calendars._ID} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                if (!CalendarEventPlan.writableVisible(cursor.getInt(2), cursor.getInt(3))) continue
                val id = cursor.getLong(0)
                if (id <= 0) continue
                if (cursor.getInt(1) == 1) return id
                if (fallback == null) fallback = id
            }
        }
        return fallback
    }

    private fun isWritableCalendar(context: Context, calendarId: Long): Boolean =
        context.contentResolver.query(
            ContentUris.withAppendedId(CalendarContract.Calendars.CONTENT_URI, calendarId),
            arrayOf(CalendarContract.Calendars.VISIBLE, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL),
            null, null, null
        )?.use { it.moveToFirst() && CalendarEventPlan.writableVisible(it.getInt(0), it.getInt(1)) } == true

    private data class ExistingEvent(
        val start: Long,
        val calendarId: Long,
        val zone: TimeZone,
        val description: String?,
        val appPackage: String?
    )

    private fun readOwnedEvent(context: Context, eventId: Long): ExistingEvent? {
        if (eventId <= 0) return null
        return context.contentResolver.query(
            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
            arrayOf(CalendarContract.Events.DTSTART, CalendarContract.Events.CALENDAR_ID,
                CalendarContract.Events.EVENT_TIMEZONE, CalendarContract.Events.DESCRIPTION,
                CalendarContract.Events.CUSTOM_APP_PACKAGE, CalendarContract.Events.DELETED),
            null, null, null
        )?.use { cursor ->
            if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.getInt(5) != 0) return@use null
            val description = cursor.getString(3)
            val appPackage = cursor.getString(4)
            if (!CalendarEventPlan.isOwned(appPackage, description, context.packageName)) return@use null
            ExistingEvent(cursor.getLong(0), cursor.getLong(1),
                cursor.getString(2)?.let(TimeZone::getTimeZone) ?: TimeZone.getDefault(), description, appPackage)
        }
    }

    fun syncTaskToCalendar(context: Context, title: String, description: String, dueDateMs: Long, existingEventId: Long?): Long? {
        if (!hasCalendarPermission(context)) return null
        return try {
            val existing = if (existingEventId != null) readOwnedEvent(context, existingEventId) ?: return null else null
            val calendarId = existing?.calendarId ?: getDefaultCalendarId(context) ?: return null
            if (!isWritableCalendar(context, calendarId)) return null
            val plan = CalendarEventPlan.create(System.currentTimeMillis(), dueDateMs, TimeZone.getDefault(),
                existing?.start, existing?.zone ?: TimeZone.getDefault()) ?: return null
            val values = ContentValues().apply {
                put(CalendarContract.Events.DTSTART, plan.startMillis)
                // Recurring all-day events require DURATION, not DTEND, even across DST changes.
                putNull(CalendarContract.Events.DTEND)
                put(CalendarContract.Events.DURATION, CalendarEventPlan.DURATION)
                put(CalendarContract.Events.ALL_DAY, 1)
                put(CalendarContract.Events.RRULE, plan.recurrenceRule)
                putNull(CalendarContract.Events.RDATE)
                putNull(CalendarContract.Events.EXRULE)
                putNull(CalendarContract.Events.EXDATE)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DESCRIPTION, "$description\n\n${CalendarEventPlan.OWNER_MARKER}")
                put(CalendarContract.Events.EVENT_TIMEZONE, "UTC")
                put(CalendarContract.Events.EVENT_END_TIMEZONE, "UTC")
                put(CalendarContract.Events.CUSTOM_APP_PACKAGE, context.packageName)
                if (existing == null) put(CalendarContract.Events.CALENDAR_ID, calendarId)
            }
            if (existingEventId != null && existing != null) {
                val count = context.contentResolver.update(
                    ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingEventId), values,
                    ownershipSelection(), ownershipArgs(existing)
                )
                existingEventId.takeIf { count == 1 }
            } else {
                context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                    ?.lastPathSegment?.toLongOrNull()?.takeIf { it > 0 }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to sync calendar event", e)
            null
        }
    }

    // Repeat the observed ownership fields in the mutation predicate to fail closed on a race.
    private fun ownershipSelection(): String =
        "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DELETED} = 0 AND " +
            "COALESCE(${CalendarContract.Events.CUSTOM_APP_PACKAGE}, '') = ? AND " +
            "COALESCE(${CalendarContract.Events.DESCRIPTION}, '') = ?"

    private fun ownershipArgs(event: ExistingEvent): Array<String> =
        arrayOf(event.calendarId.toString(), event.appPackage.orEmpty(), event.description.orEmpty())

    fun removeCalendarEvent(context: Context, eventId: Long) {
        if (!hasCalendarPermission(context)) return
        try {
            val existing = readOwnedEvent(context, eventId) ?: return
            if (!isWritableCalendar(context, existing.calendarId)) return
            context.contentResolver.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId),
                ownershipSelection(), ownershipArgs(existing))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete calendar event", e)
        }
    }
}
