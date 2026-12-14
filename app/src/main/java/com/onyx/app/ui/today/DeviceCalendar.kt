package com.onyx.app.ui.today

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.onyx.app.data.model.UpNext
import java.time.LocalDate
import java.time.ZoneId

/**
 * **The device's calendar, read for Today** (1.3.127, Up Next): today's events
 * from `CalendarContract`, the Android counterpart of the reference's EventKit
 * read — all-day events skipped, as the reference skips them. Two honest
 * differences, both the platform's: Android does not say which calendars the
 * person "chose" in a settings page of this app (every visible calendar is
 * read), and it does not expose a declined state to other apps' readers.
 *
 * Nothing is read without the permission: [granted] says whether it is held,
 * and the screen asks for it where the section would stand.
 */
object DeviceCalendar {

    fun granted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    /** Today's events that have not ended, in the pure shape [UpNext] folds. */
    fun today(context: Context, zone: ZoneId = ZoneId.systemDefault()): List<UpNext.Event> {
        if (!granted(context)) return emptyList()
        val day = LocalDate.now(zone)
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            android.content.ContentUris.appendId(this, from)
            android.content.ContentUris.appendId(this, to)
        }.build()
        val events = mutableListOf<UpNext.Event>()
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.EVENT_ID,
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.END,
                    CalendarContract.Instances.EVENT_LOCATION,
                    CalendarContract.Instances.ALL_DAY,
                    CalendarContract.Instances.DISPLAY_COLOR,
                ),
                CalendarContract.Instances.VISIBLE + " = 1 AND " +
                    CalendarContract.Instances.SELF_ATTENDEE_STATUS + " != " + CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                null,
                CalendarContract.Instances.BEGIN + " ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.getInt(5) != 0) continue // all-day: not an Up Next event
                    val title = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                    events += UpNext.Event(
                        id = cursor.getLong(0).toString(),
                        title = title,
                        start = cursor.getLong(2),
                        end = cursor.getLong(3),
                        location = cursor.getString(4)?.takeIf { it.isNotBlank() },
                        color = if (cursor.isNull(6)) null else cursor.getInt(6),
                    )
                }
            }
        }
        return events
    }
}
