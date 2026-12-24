package com.nuvio.app.features.schedule

import com.nuvio.app.features.search.CalendarRelease
import com.nuvio.app.features.search.CalendarRow
import com.nuvio.app.features.search.calendarRowHours
import com.nuvio.app.features.search.calendarRows
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkyTimelineTest {
    private val anchors = listOf(SkyAnchor(100f, 13f), SkyAnchor(200f, 19f), SkyAnchor(300f, 33f))

    @Test
    fun hourFollowsTheRows() {
        assertEquals(16f, skyHourAt(150f, anchors, 0.01f))
        assertEquals(26f, skyHourAt(250f, anchors, 0.01f))
        assertTrue(skyHourAt(0f, anchors, 0.01f) < 13f)
        assertTrue(skyHourAt(400f, anchors, 0.01f) > 33f)
    }

    @Test
    fun headerKeepsItsColorsWhateverIsHiddenUnderIt() {
        val top = skyHourAt(250f, anchors, 0.01f, listTop = 250f)
        assertEquals(top - 1f, skyHourAt(150f, anchors, 0.01f, listTop = 250f), 0.001f)
    }

    @Test
    fun skyIsTheSameOnEveryDayAndHasNoSeamAtMidnight() {
        assertEquals(skyColorAt(9.5f), skyColorAt(33.5f))
        assertEquals(skyColorAt(0f), skyColorAt(24f))
        assertEquals(1f, nightAt(0f))
        assertEquals(0f, nightAt(12f))
    }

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
        assertEquals(
            listOf(null, 84f, 91f, 92f, null, 96f, null, null),
            calendarRowHours(rows, LocalDate(2026, 12, 21), now, zone),
        )
    }
}
