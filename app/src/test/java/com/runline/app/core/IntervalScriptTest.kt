package com.runline.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalScriptTest {
    private val plan = IntervalPlan(warmupSeconds = 600, repeats = 6, workSeconds = 150, recoverySeconds = 90, cooldownSeconds = 300)
    private val paced = plan.copy(paceMinSecondsPerKm = 285, paceMaxSecondsPerKm = 300)

    private fun phrases(cue: IntervalCue) = IntervalScript.lines(cue).map { it.phrase }

    @Test fun warmupAnnouncesTheWholeSessionOnce() {
        val line = IntervalScript.lines(IntervalCue.Warmup(0, plan)).single()
        assertEquals(IntervalPhrase.SESSION, line.phrase)
        assertEquals(
            listOf(IntervalWord.Length(600), IntervalWord.Count(6), IntervalWord.Length(150), IntervalWord.Length(90)),
            line.words,
        )
    }

    @Test fun fastRepeatsAreCountedAndTheLastOneIsNamed() {
        val third = IntervalScript.lines(IntervalCue.Work(5, plan, 3)).single()
        assertEquals(IntervalPhrase.FAST, third.phrase)
        assertEquals(listOf(IntervalWord.Count(3), IntervalWord.Count(6), IntervalWord.Length(150)), third.words)
        val last = IntervalScript.lines(IntervalCue.Work(11, plan, 6)).single()
        assertEquals(IntervalPhrase.FAST_LAST, last.phrase)
        assertEquals(listOf(IntervalWord.Length(150)), last.words)
    }

    @Test fun targetPaceIsSpokenOnTheFirstRepeatOnly() {
        assertEquals(listOf(IntervalPhrase.FAST, IntervalPhrase.TARGET_BAND), phrases(IntervalCue.Work(1, paced, 1)))
        val band = IntervalScript.lines(IntervalCue.Work(1, paced, 1)).last()
        assertEquals(listOf(IntervalWord.Clock(285), IntervalWord.Clock(300)), band.words)
        assertEquals(listOf(IntervalPhrase.FAST), phrases(IntervalCue.Work(3, paced, 2)))
        assertEquals(listOf(IntervalPhrase.FAST), phrases(IntervalCue.Work(1, plan, 1)))
        val exact = paced.copy(paceMaxSecondsPerKm = 285)
        val target = IntervalScript.lines(IntervalCue.Work(1, exact, 1)).last()
        assertEquals(IntervalPhrase.TARGET, target.phrase)
        assertEquals(listOf(IntervalWord.Pace(285)), target.words)
    }

    @Test fun recoveryAndCooldownAddTheMeasuredRepeatPaceWhenKnown() {
        assertEquals(listOf(IntervalPhrase.EASY), phrases(IntervalCue.Recovery(2, plan, 1, null)))
        val measured = IntervalScript.lines(IntervalCue.Recovery(2, plan, 1, 287.6))
        assertEquals(listOf(IntervalPhrase.EASY, IntervalPhrase.REPEAT_PACE), measured.map { it.phrase })
        assertEquals(listOf(IntervalWord.Length(90)), measured.first().words)
        assertEquals(listOf(IntervalWord.Pace(288)), measured.last().words)
        val cooldown = IntervalScript.lines(IntervalCue.Cooldown(12, plan, 291.2))
        assertEquals(listOf(IntervalPhrase.COOLDOWN, IntervalPhrase.REPEAT_PACE), cooldown.map { it.phrase })
        assertEquals(listOf(IntervalWord.Length(300)), cooldown.first().words)
        assertEquals(listOf(IntervalPhrase.COOLDOWN), phrases(IntervalCue.Cooldown(12, plan, null)))
    }

    @Test fun completionReportsTheAverageOnlyWhenRepeatsWereMeasured() {
        assertEquals(listOf(IntervalPhrase.DONE), phrases(IntervalCue.Done(13, plan, null)))
        val done = IntervalScript.lines(IntervalCue.Done(13, plan, 289.5))
        assertEquals(listOf(IntervalPhrase.DONE, IntervalPhrase.AVERAGE), done.map { it.phrase })
        assertEquals(listOf(IntervalWord.Pace(290)), done.last().words)
    }

    @Test fun lengthsAreSpokenInSecondsBelowTwoMinutesUnlessTheyAreWholeMinutes() {
        val spoken = listOf(45, 60, 90, 119, 120, 150, 600).map { IntervalWord.Length(it) }.map { it.minutes to it.rest }
        assertEquals(listOf(0 to 45, 1 to 0, 0 to 90, 0 to 119, 2 to 0, 2 to 30, 10 to 0), spoken)
    }

    @Test fun everyCueHasItsOwnVibrationThatStartsImmediately() {
        val cues =
            listOf(
                IntervalCue.Warmup(0, plan),
                IntervalCue.Work(1, plan, 1),
                IntervalCue.Recovery(2, plan, 1, null),
                IntervalCue.Cooldown(12, plan, null),
                IntervalCue.Done(13, plan, null),
            )
        val pulses = cues.map(IntervalScript::pulse)
        assertTrue(pulses.all { it.first() == 0L && it.size % 2 == 0 && it.drop(1).all { part -> part > 0 } })
        assertEquals(pulses[2], pulses[3])
        assertEquals(4, pulses.toSet().size)
        assertTrue(pulses[1].size > pulses[2].size)
    }
}
