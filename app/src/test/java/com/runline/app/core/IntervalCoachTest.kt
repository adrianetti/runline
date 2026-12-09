package com.runline.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalCoachTest {
    private val plan = IntervalPlan(warmupSeconds = 300, repeats = 2, workSeconds = 120, recoverySeconds = 60, cooldownSeconds = 300)

    private fun cues(
        coach: IntervalCoach,
        untilSeconds: Int,
        metersPerSecond: (Int) -> Double,
    ): List<IntervalCue> {
        var meters = 0.0
        return (0..untilSeconds).mapNotNull { second ->
            if (second > 0) meters += metersPerSecond(second)
            coach.update(second * 1_000L, meters)
        }
    }

    private fun fastWhenWorking(second: Int) = if (plan.at(second * 1_000L - 1).phase == IntervalPhase.WORK) 4.0 else 2.0

    @Test fun everyChangeIsCuedOnceInOrder() {
        val coach = IntervalCoach(plan)
        val heard = cues(coach, 900, ::fastWhenWorking)
        assertEquals(
            listOf(
                IntervalCue.Warmup::class,
                IntervalCue.Work::class,
                IntervalCue.Recovery::class,
                IntervalCue.Work::class,
                IntervalCue.Cooldown::class,
                IntervalCue.Done::class,
            ),
            heard.map { it::class },
        )
        assertEquals(listOf(0, 1, 2, 3, 4, 5), heard.map { it.step })
        assertEquals(listOf(1, 2), heard.filterIsInstance<IntervalCue.Work>().map { it.repeat })
        assertTrue(heard.all { it.plan == plan })
    }

    @Test fun eachFastRepeatReportsItsMeasuredPaceAndTheEndReportsTheAverage() {
        val coach = IntervalCoach(plan)
        val heard =
            cues(coach, 900) { second ->
                if (second in 301..420) {
                    4.0
                } else if (second in 481..600) {
                    5.0
                } else {
                    2.0
                }
            }
        val first = heard.filterIsInstance<IntervalCue.Recovery>().single()
        val second = heard.filterIsInstance<IntervalCue.Cooldown>().single()
        assertEquals(1, first.repeat)
        assertEquals(250.0, first.repeatPaceSeconds!!, 0.001)
        assertEquals(200.0, second.repeatPaceSeconds!!, 0.001)
        assertEquals(225.0, heard.filterIsInstance<IntervalCue.Done>().single().averagePaceSeconds!!, 0.001)
    }

    @Test fun structuredOnlyUntilTheCooldownEnds() {
        val coach = IntervalCoach(plan)
        assertFalse(coach.structured)
        assertNull(coach.moment)
        coach.update(0, 0.0)
        assertTrue(coach.structured)
        coach.update(899_000, 2_000.0)
        assertTrue(coach.structured)
        assertEquals(IntervalPhase.COOLDOWN, coach.moment!!.phase)
        coach.update(900_000, 2_000.0)
        assertFalse(coach.structured)
        assertEquals(IntervalPhase.DONE, coach.moment!!.phase)
    }

    @Test fun encouragementIsSilencedOnlyDuringTheStructuredPart() {
        val coach = IntervalCoach(plan)
        val morale = CoachCue.Encouragement(EncouragementKind.STEADY)
        val kilometre = CoachCue.Kilometre(1, 300.0)
        assertFalse(coach.silences(morale))
        coach.update(0, 0.0)
        assertTrue(coach.silences(morale))
        assertFalse(coach.silences(kilometre))
        assertFalse(coach.silences(CoachCue.Terrain(CoachTerrain.UPHILL)))
        coach.update(900_000, 2_500.0)
        assertFalse(coach.silences(morale))
    }

    @Test fun joiningAnOngoingSessionAfterRecoveryStaysSilentUntilTheNextChange() {
        val coach = IntervalCoach(plan)
        assertNull(coach.update(330_000, 900.0))
        assertTrue(coach.structured)
        assertNull(coach.update(400_000, 1_100.0))
        val next = coach.update(420_000, 1_200.0) as IntervalCue.Recovery
        assertNull(next.repeatPaceSeconds)
        assertTrue(coach.update(480_000, 1_300.0) is IntervalCue.Work)
        val measured = coach.update(600_000, 1_780.0) as IntervalCue.Cooldown
        assertEquals(250.0, measured.repeatPaceSeconds!!, 0.001)
        assertEquals(250.0, (coach.update(900_000, 2_300.0) as IntervalCue.Done).averagePaceSeconds!!, 0.001)
    }

    @Test fun startingWithinTheOpeningWindowStillAnnouncesTheSession() {
        assertTrue(IntervalCoach(plan).update(IntervalCoach.OPENING_WINDOW_MS, 30.0) is IntervalCue.Warmup)
        assertNull(IntervalCoach(plan).update(IntervalCoach.OPENING_WINDOW_MS + 1, 30.0))
    }

    @Test fun standingStillOrImplausibleDistanceGivesNoRepeatPace() {
        val still = cues(IntervalCoach(plan), 900) { 0.0 }
        assertNull(still.filterIsInstance<IntervalCue.Recovery>().single().repeatPaceSeconds)
        assertNull(still.filterIsInstance<IntervalCue.Done>().single().averagePaceSeconds)
        val teleport = cues(IntervalCoach(plan), 900) { 30.0 }
        assertNull(teleport.filterIsInstance<IntervalCue.Recovery>().single().repeatPaceSeconds)
        val crawl = cues(IntervalCoach(plan), 900) { 0.5 }
        assertNull(crawl.filterIsInstance<IntervalCue.Cooldown>().single().repeatPaceSeconds)
    }

    @Test fun aRepeatWhoseStartWasMissedIsNotMeasured() {
        val coach = IntervalCoach(plan)
        coach.update(0, 0.0)
        assertTrue(coach.update(310_000, 700.0) is IntervalCue.Work)
        assertNull((coach.update(420_000, 1_200.0) as IntervalCue.Recovery).repeatPaceSeconds)
    }

    @Test fun withoutCooldownTheLastRepeatStillCountsTowardTheAverage() {
        val bare = plan.copy(warmupSeconds = 0, cooldownSeconds = 0)
        val coach = IntervalCoach(bare)
        val heard = cues(coach, 320) { second -> if (second in 1..120 || second in 181..300) 4.0 else 1.0 }
        val expected = listOf(IntervalCue.Work::class, IntervalCue.Recovery::class, IntervalCue.Work::class, IntervalCue.Done::class)
        assertEquals(expected, heard.map { it::class })
        assertEquals(250.0, (heard.last() as IntervalCue.Done).averagePaceSeconds!!, 0.001)
        assertFalse(coach.structured)
    }

    @Test fun aGpsGapOrPauseInsideARepeatLeavesItUnmeasured() {
        val coach = IntervalCoach(plan)
        var meters = 0.0
        val heard =
            (0..900).mapNotNull { second ->
                if (second > 0) meters += fastWhenWorking(second)
                coach.update(second * 1_000L, meters, if (second >= 360) 1 else IntervalCoach.CONTINUOUS)
            }
        assertNull((heard[2] as IntervalCue.Recovery).repeatPaceSeconds)
        assertEquals(250.0, (heard[4] as IntervalCue.Cooldown).repeatPaceSeconds!!, 0.001)
        assertEquals(250.0, (heard[5] as IntervalCue.Done).averagePaceSeconds!!, 0.001)
    }

    @Test fun aRepeatThatStartsOrEndsWithoutAFreshFixIsNotMeasured() {
        val unlocated = IntervalCoach(plan)
        var meters = 0.0
        val started =
            (0..900).mapNotNull { second ->
                if (second > 0) meters += fastWhenWorking(second)
                unlocated.update(second * 1_000L, meters, IntervalCoach.CONTINUOUS.takeIf { second !in 295..305 })
            }
        assertNull((started[2] as IntervalCue.Recovery).repeatPaceSeconds)
        val lost = IntervalCoach(plan)
        meters = 0.0
        val ended =
            (0..900).mapNotNull { second ->
                if (second > 0) meters += fastWhenWorking(second)
                lost.update(second * 1_000L, meters, IntervalCoach.CONTINUOUS.takeIf { second !in 415..425 })
            }
        assertNull((ended[2] as IntervalCue.Recovery).repeatPaceSeconds)
        assertEquals(250.0, (ended[4] as IntervalCue.Cooldown).repeatPaceSeconds!!, 0.001)
    }

    @Test fun aClockJumpOverSeveralStepsCuesOnlyTheCurrentOne() {
        val coach = IntervalCoach(plan)
        coach.update(0, 0.0)
        val jumped = coach.update(500_000, 1_500.0)
        assertTrue(jumped is IntervalCue.Work)
        assertEquals(2, (jumped as IntervalCue.Work).repeat)
    }
}
