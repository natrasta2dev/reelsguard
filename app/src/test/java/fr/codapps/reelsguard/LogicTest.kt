package fr.codapps.reelsguard

import org.junit.Assert.assertEquals
import org.junit.Test

class LogicTest {

    @Test fun versionComparison() {
        assertEquals(UpdateChecker.Kind.MINOR, UpdateChecker.compareVersions("1.1.1", "1.2.0"))
        assertEquals(UpdateChecker.Kind.MINOR, UpdateChecker.compareVersions("1.2.0", "v1.2.1"))
        assertEquals(UpdateChecker.Kind.MAJOR, UpdateChecker.compareVersions("1.9.9", "2.0.0"))
        assertEquals(UpdateChecker.Kind.NONE, UpdateChecker.compareVersions("1.2.0", "1.2.0"))
        assertEquals(UpdateChecker.Kind.NONE, UpdateChecker.compareVersions("1.2.0", "1.1.9"))
        assertEquals(UpdateChecker.Kind.NONE, UpdateChecker.compareVersions("1.2.0-debug", "garbage"))
    }

    @Test fun timeBank() {
        // 5 jours avec 30 min non utilisées chacun, 50 % → 75 min
        assertEquals(75, UsageStore.bankBonus(List(5) { 30 * 60_000L }, 50))
        // Les dépassements ne retirent rien
        assertEquals(15, UsageStore.bankBonus(listOf(30 * 60_000L, -60 * 60_000L), 50))
        // Plafond de 2 h
        assertEquals(120, UsageStore.bankBonus(List(5) { 300 * 60_000L }, 100))
        assertEquals(0, UsageStore.bankBonus(emptyList(), 50))
    }

    @Test fun savedMinutes() {
        assertEquals(90L, UsageStore.savedMinutes(120, 30))
        assertEquals(0L, UsageStore.savedMinutes(60, 200))
    }

    @Test fun pinLockout() {
        assertEquals(0, ParentLock.lockoutMinutes(4))
        assertEquals(1, ParentLock.lockoutMinutes(5))
        assertEquals(2, ParentLock.lockoutMinutes(6))
        assertEquals(16, ParentLock.lockoutMinutes(9))
        assertEquals(30, ParentLock.lockoutMinutes(10))
        assertEquals(30, ParentLock.lockoutMinutes(50))
    }

    @Test fun levels() {
        assertEquals(0L, Achievements.threshold(1))
        assertEquals(100L, Achievements.threshold(2))
        assertEquals(300L, Achievements.threshold(3))
        assertEquals(1, Achievements.levelFor(0))
        assertEquals(1, Achievements.levelFor(99))
        assertEquals(2, Achievements.levelFor(100))
        assertEquals(3, Achievements.levelFor(450))
        assertEquals(20 * 3 + 50 + 10 + 4L, Achievements.xp(daysUnder = 3, savedMin = 50, focusCount = 1, moods = 2))
    }
}
