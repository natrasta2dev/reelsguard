package fr.codapps.reelsguard

import org.junit.Assert.assertEquals
import org.junit.Test

class TrustedClockTest {

    private val hour = 3_600_000L

    @Test fun autoTimeMeansNoOffset() {
        assertEquals(0L, TrustedClock.computeOffset(5 * hour, 1_000, 100, 1, 1_000 + 24 * hour, 200, 1, autoTime = true))
    }

    @Test fun normalProgressKeepsOffset() {
        // 10 s réellement écoulées, l'horloge a avancé de 10 s : pas de changement
        assertEquals(0L, TrustedClock.computeOffset(0, 1_000_000, 50_000, 3, 1_010_000, 60_000, 3, autoTime = false))
    }

    @Test fun manualJumpForwardIsDetected() {
        // L'heure a sauté d'un jour alors que 10 s se sont écoulées
        val off = TrustedClock.computeOffset(0, 1_000_000, 50_000, 3, 1_010_000 + 24 * hour, 60_000, 3, autoTime = false)
        assertEquals(24 * hour, off)
    }

    @Test fun manualJumpBackwardIsDetected() {
        val off = TrustedClock.computeOffset(0, 10 * hour, 50_000, 3, 10 * hour + 10_000 - 2 * hour, 60_000, 3, autoTime = false)
        assertEquals(-2 * hour, off)
    }

    @Test fun smallDriftIsIgnored() {
        assertEquals(0L, TrustedClock.computeOffset(0, 1_000_000, 50_000, 3, 1_013_000, 60_000, 3, autoTime = false))
    }

    @Test fun rebootKeepsPreviousOffset() {
        assertEquals(hour, TrustedClock.computeOffset(hour, 1_000_000, 50_000, 3, 99 * hour, 1_000, 4, autoTime = false))
    }

    @Test fun jumpsAccumulate() {
        val off = TrustedClock.computeOffset(hour, 1_000_000, 50_000, 3, 1_010_000 + hour, 60_000, 3, autoTime = false)
        assertEquals(2 * hour, off)
    }
}
