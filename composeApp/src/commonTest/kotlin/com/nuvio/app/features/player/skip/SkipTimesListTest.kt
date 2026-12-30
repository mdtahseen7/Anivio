package com.nuvio.app.features.player.skip

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SkipTimesListTest {

    private val header = "{\"format\":\"anivio-skip-times\",\"version\":1,\"license\":\"ODbL-1.0\"}\n"
    private val list = header +
        "{\"mal\":5,\"anilist\":52991,\"kitsu\":2,\"episodes\":{\"1\":[[\"op\",1,91,1400]]}}\n" +
        "{\"mal\":52991,\"anilist\":154587,\"kitsu\":46474,\"episodes\":{\"1\":[[\"op\",60,150.5,1420]," +
        "[\"ed\",1300,1390,1420]],\"2\":[[\"op\",0,0,0,1]]}}\n" +
        "{\"anilist\":777,\"episodes\":{\"3\":[[\"op\",0,90,0,1]]}}\n"

    private fun saved(type: String, start: Double, end: Double, length: Double, fix: Boolean = false) =
        SavedSkipTime(type, start, end, length, fix)

    private fun starts(intervals: List<SkipInterval>) = intervals.associate { it.type to it.startTime }

    @Test
    fun `an episode is found by any of its ids`() {
        val expected = listOf(saved("op", 60.0, 150.5, 1420.0), saved("ed", 1300.0, 1390.0, 1420.0))
        // Saved on the device with the download time as an extra first line.
        val onDevice = "1766470000000\n$list"
        for (id in listOf("mal:52991:1:1", "anilist:154587:1:1", "kitsu:46474:1")) {
            assertEquals(expected, findSavedSkipTimes(onDevice, id, 1), id)
        }
        assertEquals(listOf(saved("op", 1.0, 91.0, 1400.0)), findSavedSkipTimes(list, "anilist:52991:1:1", 1))
    }

    @Test
    fun `fixes are recognised and unknown episodes give nothing`() {
        assertEquals(listOf(saved("op", 0.0, 90.0, 0.0, fix = true)), findSavedSkipTimes(list, "anilist:777:1:3", 3))
        assertTrue(findSavedSkipTimes(list, "mal:52991:1:9", 9).isEmpty())
        assertTrue(findSavedSkipTimes(list, "mal:5299:1:1", 1).isEmpty())
        assertTrue(findSavedSkipTimes(list, "tt0286390:1:1", 1).isEmpty())
    }

    @Test
    fun `an error page or a cut-off download is not taken for the list`() {
        assertTrue(isSkipTimesList(list, minChars = 10))
        assertFalse(isSkipTimesList(list.dropLast(5), minChars = 10))
        assertFalse(isSkipTimesList("<html></html>\n", minChars = 10))
        assertFalse(isSkipTimesList(list.replace("\"version\":1,", "\"version\":2,"), minChars = 10))
        assertFalse(isSkipTimesList(list))
    }

    @Test
    fun `saved times are used when nothing answers online`() {
        val times = listOf(saved("op", 60.0, 150.0, 1420.0), saved("ed", 1300.0, 1390.0, 1420.0))
        assertEquals(
            listOf(SkipInterval(60.0, 150.0, "op", "anivio"), SkipInterval(1300.0, 1390.0, "ed", "anivio")),
            mergeSkipTimes(emptyList(), times, 1421.0),
        )
    }

    @Test
    fun `online times win and saved ones fill what is missing`() {
        val online = listOf(SkipInterval(70.0, 160.0, "intro", "introdb"))
        val times = listOf(saved("op", 60.0, 150.0, 1420.0), saved("ed", 1300.0, 1390.0, 1420.0))
        assertEquals(mapOf("intro" to 70.0, "ed" to 1300.0), starts(mergeSkipTimes(online, times, 1420.0)))
    }

    @Test
    fun `a fix beats online times and can say there is no segment`() {
        val online = listOf(SkipInterval(70.0, 160.0, "intro", "introdb"), SkipInterval(1300.0, 1390.0, "ed", "aniskip"))
        val times = listOf(saved("op", 10.0, 100.0, 0.0, fix = true), saved("ed", 0.0, 0.0, 0.0, fix = true))
        assertEquals(mapOf("op" to 10.0), starts(mergeSkipTimes(online, times, 1500.0)))
    }

    @Test
    fun `the submission closest in length is used`() {
        val times = listOf(saved("op", 60.0, 150.0, 1420.0), saved("op", 80.0, 170.0, 1440.0))
        assertEquals(80.0, mergeSkipTimes(emptyList(), times, 1439.0).single().startTime)
        // Another app plays it, so the length is unknown: the best supported one comes first.
        assertEquals(60.0, mergeSkipTimes(emptyList(), times, null).single().startTime)
    }

    @Test
    fun `times move with a small difference in length and are dropped for another cut`() {
        val opening = saved("op", 60.0, 150.0, 1420.0)
        val ending = saved("ed", 1300.0, 1390.0, 1420.0)
        assertEquals(70.0, opening.fittedTo(1430.0)?.start)
        assertEquals(1310.0, ending.fittedTo(1430.0)?.start)
        assertEquals(60.0, opening.fittedTo(1436.0)?.start)
        assertEquals(1316.0, ending.fittedTo(1436.0)?.start)
        assertNull(opening.fittedTo(1450.0))
        assertNull(ending.fittedTo(1390.0))
    }
}
