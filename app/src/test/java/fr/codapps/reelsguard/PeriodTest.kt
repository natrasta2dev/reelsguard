package fr.codapps.reelsguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class PeriodTest {

    private val curfew = FamilyConfig.Period(true, 21 * 60, 7 * 60, setOf(1, 2, 3, 4, 5)) // lundi → vendredi soir

    @Test fun overnightBelongsToPreviousDay() {
        // Vendredi 22 h : actif
        assertTrue(curfew.isActive(LocalTime.of(22, 0), 5))
        // Samedi 6 h : la nuit a commencé vendredi → actif
        assertTrue(curfew.isActive(LocalTime.of(6, 0), 6))
        // Lundi 6 h : la nuit a commencé dimanche (non coché) → inactif
        assertFalse(curfew.isActive(LocalTime.of(6, 0), 1))
        // Mardi midi : hors plage
        assertFalse(curfew.isActive(LocalTime.of(12, 0), 2))
    }

    @Test fun disabledOrEmptyNeverActive() {
        assertFalse(curfew.copy(enabled = false).isActive(LocalTime.of(22, 0), 1))
        assertFalse(curfew.copy(start = 600, end = 600).isActive(LocalTime.of(10, 0), 1))
    }

    @Test fun daytimePeriod() {
        val school = FamilyConfig.Period(true, 8 * 60 + 30, 16 * 60 + 30, setOf(1, 2, 3, 4, 5))
        assertTrue(school.isActive(LocalTime.of(9, 0), 3))
        assertFalse(school.isActive(LocalTime.of(9, 0), 6))
        assertFalse(school.isActive(LocalTime.of(17, 0), 3))
    }
}
