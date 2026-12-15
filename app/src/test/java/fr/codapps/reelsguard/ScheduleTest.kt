package fr.codapps.reelsguard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleTest {

    @Test fun parsesWindowsAndIgnoresInvalidParts() {
        val w = Schedule.parseWindows("480-960,abc,1140-1260,100-100,2000-10")
        assertEquals(listOf(Schedule.Window(480, 960), Schedule.Window(1140, 1260)), w)
    }

    @Test fun emptyMeansAllDay() {
        assertTrue(Schedule.inWindows(emptyList(), 3 * 60))
    }

    @Test fun windowBounds() {
        val w = listOf(Schedule.Window(8 * 60, 16 * 60))
        assertTrue(Schedule.inWindows(w, 8 * 60))
        assertFalse(Schedule.inWindows(w, 16 * 60))
        assertFalse(Schedule.inWindows(w, 7 * 60 + 59))
    }

    @Test fun overnightWindow() {
        val w = listOf(Schedule.Window(22 * 60, 2 * 60))
        assertTrue(Schedule.inWindows(w, 23 * 60))
        assertTrue(Schedule.inWindows(w, 60))
        assertFalse(Schedule.inWindows(w, 12 * 60))
    }

    @Test fun formatsTime() {
        assertEquals("08:05", Schedule.fmt(8 * 60 + 5))
    }
}
