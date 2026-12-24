package com.nuvio.app.features.schedule

import com.nuvio.app.features.search.CalendarRelease
import com.nuvio.app.features.search.CalendarRow
import com.nuvio.app.features.search.calendarArtwork
import com.nuvio.app.features.search.calendarRows
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class TimelineTest {
    @Test
    fun nowStandsBetweenAiredAndComing() {
        val zone = TimeZone.UTC
        val day = 86_400_000L
        val thursday = 20_811L * day // 2026-12-24
        fun release(route: String, atMs: Long?) = CalendarRelease(route = route, title = route, airType = "sub", airAtMs = atMs)
        val now = thursday + day * 19 / 24
        val rows = calendarRows(
            listOf(release("a", thursday + day / 2), release("b", thursday + day * 20 / 24), release("c", thursday + day), release("d", null)),
            now, zone,
        )
        assertEquals(
            listOf("2026-12-24", "a", "now", "b", "2026-12-25", "c", "null", "d"),
            rows.map { row ->
                when (row) {
                    is CalendarRow.Heading -> row.date.toString()
                    is CalendarRow.Release -> row.release.route
                    is CalendarRow.Now -> "now"
                }
            },
        )
    }

    @Test
    fun calendarArtworkFollowsTheOpenedDay() {
        val zone = TimeZone.UTC
        val day = 86_400_000L
        val thursday = 20_811L * day // 2026-12-24
        fun release(poster: String?, atMs: Long?) =
            CalendarRelease(route = "$atMs", title = "", airType = "sub", airAtMs = atMs, poster = poster)
        val releases = listOf(release("mon", thursday - 3 * day), release(null, thursday), release("fri", thursday + day), release("tba", null))
        assertEquals("fri", calendarArtwork(releases, LocalDate(2026, 12, 24), zone))
        assertEquals("mon", calendarArtwork(releases, null, zone))
        assertEquals("mon", calendarArtwork(releases, LocalDate(2026, 12, 27), zone))
        assertEquals(null, calendarArtwork(emptyList(), null, zone))
    }
}
