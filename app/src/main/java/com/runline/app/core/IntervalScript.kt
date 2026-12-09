package com.runline.app.core

import kotlin.math.roundToInt

enum class IntervalPhrase { SESSION, FAST, FAST_LAST, TARGET, TARGET_BAND, EASY, REPEAT_PACE, COOLDOWN, DONE, AVERAGE }

sealed interface IntervalWord {
    data class Count(
        val value: Int,
    ) : IntervalWord

    data class Length(
        val seconds: Int,
    ) : IntervalWord {
        private val secondsOnly: Boolean get() = seconds < SECONDS_ONLY_BELOW && seconds % SECONDS_PER_MINUTE != 0

        val minutes: Int get() = if (secondsOnly) 0 else seconds / SECONDS_PER_MINUTE

        val rest: Int get() = if (secondsOnly) seconds else seconds % SECONDS_PER_MINUTE
    }

    data class Pace(
        val secondsPerKm: Int,
    ) : IntervalWord

    data class Clock(
        val secondsPerKm: Int,
    ) : IntervalWord

    companion object {
        const val SECONDS_PER_MINUTE = 60
        private const val SECONDS_ONLY_BELOW = 120
    }
}

data class IntervalLine(
    val phrase: IntervalPhrase,
    val words: List<IntervalWord> = emptyList(),
)

object IntervalScript {
    private val SHORT_PULSE = listOf(0L, 150L)
    private val FAST_PULSE = listOf(0L, 300L, 150L, 300L)
    private val EASY_PULSE = listOf(0L, 600L)
    private val DONE_PULSE = listOf(0L, 200L, 150L, 200L, 150L, 200L)

    fun lines(cue: IntervalCue): List<IntervalLine> =
        when (cue) {
            is IntervalCue.Warmup -> listOf(session(cue.plan))
            is IntervalCue.Work -> listOfNotNull(fast(cue), target(cue))
            is IntervalCue.Recovery -> eased(IntervalPhrase.EASY, cue.plan.recoverySeconds, cue.repeatPaceSeconds)
            is IntervalCue.Cooldown -> eased(IntervalPhrase.COOLDOWN, cue.plan.cooldownSeconds, cue.repeatPaceSeconds)
            is IntervalCue.Done -> listOfNotNull(line(IntervalPhrase.DONE), measured(IntervalPhrase.AVERAGE, cue.averagePaceSeconds))
        }

    fun pulse(cue: IntervalCue): List<Long> =
        when (cue) {
            is IntervalCue.Warmup -> SHORT_PULSE
            is IntervalCue.Work -> FAST_PULSE
            is IntervalCue.Recovery, is IntervalCue.Cooldown -> EASY_PULSE
            is IntervalCue.Done -> DONE_PULSE
        }

    private fun session(plan: IntervalPlan) =
        line(
            IntervalPhrase.SESSION,
            length(plan.warmupSeconds),
            IntervalWord.Count(plan.repeats),
            length(plan.workSeconds),
            length(plan.recoverySeconds),
        )

    private fun fast(cue: IntervalCue.Work) =
        if (cue.repeat == cue.plan.repeats) {
            line(IntervalPhrase.FAST_LAST, length(cue.plan.workSeconds))
        } else {
            line(IntervalPhrase.FAST, IntervalWord.Count(cue.repeat), IntervalWord.Count(cue.plan.repeats), length(cue.plan.workSeconds))
        }

    private fun target(cue: IntervalCue.Work): IntervalLine? {
        val low = cue.plan.paceMinSecondsPerKm
        val high = cue.plan.paceMaxSecondsPerKm
        if (cue.repeat != 1 || low == null || high == null) return null
        return if (low == high) {
            line(IntervalPhrase.TARGET, IntervalWord.Pace(low))
        } else {
            line(IntervalPhrase.TARGET_BAND, IntervalWord.Clock(low), IntervalWord.Clock(high))
        }
    }

    private fun eased(
        phrase: IntervalPhrase,
        seconds: Int,
        repeatPaceSeconds: Double?,
    ) = listOfNotNull(line(phrase, length(seconds)), measured(IntervalPhrase.REPEAT_PACE, repeatPaceSeconds))

    private fun measured(
        phrase: IntervalPhrase,
        seconds: Double?,
    ) = seconds?.let { line(phrase, IntervalWord.Pace(it.roundToInt())) }

    private fun length(seconds: Int) = IntervalWord.Length(seconds)

    private fun line(
        phrase: IntervalPhrase,
        vararg words: IntervalWord,
    ) = IntervalLine(phrase, words.toList())
}
