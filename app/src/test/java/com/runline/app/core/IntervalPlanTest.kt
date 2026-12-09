package com.runline.app.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class IntervalPlanTest {
    private val plan = IntervalPlan(warmupSeconds = 600, repeats = 3, workSeconds = 120, recoverySeconds = 90, cooldownSeconds = 300)

    @Test fun totalCountsOneRecoveryFewerThanRepeats() {
        assertEquals(600 + 3 * 120 + 2 * 90 + 300, plan.totalSeconds)
        assertEquals(24.0, plan.totalMinutes, 0.0)
        assertFalse(plan.paced)
    }

    @Test fun timelineWalksWarmupRepeatsRecoveriesCooldownAndDone() {
        val expected =
            listOf(
                0L to (IntervalPhase.WARMUP to 0),
                599_999L to (IntervalPhase.WARMUP to 0),
                600_000L to (IntervalPhase.WORK to 1),
                720_000L to (IntervalPhase.RECOVERY to 1),
                810_000L to (IntervalPhase.WORK to 2),
                930_000L to (IntervalPhase.RECOVERY to 2),
                1_020_000L to (IntervalPhase.WORK to 3),
                1_140_000L to (IntervalPhase.COOLDOWN to 3),
                1_439_999L to (IntervalPhase.COOLDOWN to 3),
                1_440_000L to (IntervalPhase.DONE to 3),
                9_000_000L to (IntervalPhase.DONE to 3),
            )
        for ((clock, state) in expected) {
            val moment = plan.at(clock)
            assertEquals("phase at $clock", state.first, moment.phase)
            assertEquals("repeat at $clock", state.second, moment.repeat)
        }
        val starts = listOf(0L, 600_000L, 720_000L, 810_000L, 930_000L, 1_020_000L, 1_140_000L, 1_440_000L)
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6, 7), starts.map { plan.at(it).step })
    }

    @Test fun momentReportsElapsedAndRemainingTimeInsideItsStep() {
        val moment = plan.at(645_000)
        assertEquals(IntervalPhase.WORK, moment.phase)
        assertEquals(45_000, moment.elapsedMs)
        assertEquals(75_000, moment.remainingMs)
        val done = plan.at(1_500_000)
        assertEquals(60_000, done.elapsedMs)
        assertEquals(0, done.remainingMs)
        assertEquals(IntervalPhase.WARMUP, plan.at(-5).phase)
        assertEquals(0, plan.at(-5).elapsedMs)
    }

    @Test fun zeroLengthWarmupAndCooldownAreSkipped() {
        val bare = plan.copy(warmupSeconds = 0, cooldownSeconds = 0)
        assertEquals(IntervalPhase.WORK, bare.at(0).phase)
        assertEquals(1, bare.at(0).step)
        assertEquals(IntervalPhase.WORK, bare.at(539_999).phase)
        assertEquals(IntervalPhase.DONE, bare.at(540_000).phase)
        assertEquals(7, bare.at(540_000).step)
    }

    @Test fun onlyRepresentableSessionsAreValid() {
        assertTrue(plan.isValid())
        assertTrue(plan.copy(warmupSeconds = 0, cooldownSeconds = 0).isValid())
        assertTrue(plan.copy(repeats = 2, workSeconds = 15, recoverySeconds = 15).isValid())
        assertTrue(IntervalPlan(3600, repeats = 40, workSeconds = 1800, recoverySeconds = 900, cooldownSeconds = 3600).isValid())
        for (invalid in listOf(
            plan.copy(repeats = 1),
            plan.copy(repeats = 41),
            plan.copy(workSeconds = 14),
            plan.copy(workSeconds = 1801),
            plan.copy(recoverySeconds = 14),
            plan.copy(recoverySeconds = 901),
            plan.copy(warmupSeconds = -1),
            plan.copy(cooldownSeconds = 3601),
        )) {
            assertFalse(invalid.toString(), invalid.isValid())
        }
    }

    @Test fun fastPaceBandIsOptionalPairedOrderedAndRepresentable() {
        val paced = plan.copy(paceMinSecondsPerKm = 285, paceMaxSecondsPerKm = 300)
        assertTrue(paced.isValid())
        assertTrue(paced.paced)
        assertTrue(plan.copy(paceMinSecondsPerKm = 290, paceMaxSecondsPerKm = 290).isValid())
        for (invalid in listOf(
            plan.copy(paceMinSecondsPerKm = 285),
            plan.copy(paceMaxSecondsPerKm = 300),
            plan.copy(paceMinSecondsPerKm = 300, paceMaxSecondsPerKm = 285),
            plan.copy(paceMinSecondsPerKm = CoachConfig.PACE_SECONDS_RANGE.first - 1, paceMaxSecondsPerKm = 300),
            plan.copy(paceMinSecondsPerKm = 300, paceMaxSecondsPerKm = CoachConfig.PACE_SECONDS_RANGE.last + 1),
        )) {
            assertFalse(invalid.toString(), invalid.isValid())
        }
    }

    @Test fun storedSessionRoundTripsWithAndWithoutPace() {
        val paced = plan.copy(paceMinSecondsPerKm = 285, paceMaxSecondsPerKm = 300)
        assertEquals(plan, IntervalPlan.parse(JSONObject(plan.json().toString())))
        assertEquals(paced, IntervalPlan.parse(JSONObject(paced.json().toString())))
        assertNull(IntervalPlan.parse(plan.json()).paceMinSecondsPerKm)
    }

    @Test fun storedSessionOutsideTheRangesIsRejected() {
        val incomplete = plan.json()
        incomplete.remove("recovery_seconds")
        for (broken in listOf(plan.json().put("repeats", 1), plan.json().put("work_seconds", 5), incomplete)) {
            try {
                IntervalPlan.parse(broken)
                fail(broken.toString())
            } catch (_: IllegalArgumentException) {
            } catch (_: org.json.JSONException) {
            }
        }
    }
}
