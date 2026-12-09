package com.runline.app.core

sealed interface IntervalCue {
    val step: Int
    val plan: IntervalPlan

    data class Warmup(
        override val step: Int,
        override val plan: IntervalPlan,
    ) : IntervalCue

    data class Work(
        override val step: Int,
        override val plan: IntervalPlan,
        val repeat: Int,
    ) : IntervalCue

    data class Recovery(
        override val step: Int,
        override val plan: IntervalPlan,
        val repeat: Int,
        val repeatPaceSeconds: Double?,
    ) : IntervalCue

    data class Cooldown(
        override val step: Int,
        override val plan: IntervalPlan,
        val repeatPaceSeconds: Double?,
    ) : IntervalCue

    data class Done(
        override val step: Int,
        override val plan: IntervalPlan,
        val averagePaceSeconds: Double?,
    ) : IntervalCue
}

class IntervalCoach(
    val plan: IntervalPlan,
) {
    private data class Mark(
        val activeMs: Long,
        val meters: Double,
        val segment: Int,
    )

    @Volatile
    var moment: IntervalMoment? = null
        private set
    private var workStart: Mark? = null
    private val paces = mutableListOf<Double>()

    val structured: Boolean get() = moment?.let { it.phase != IntervalPhase.DONE } == true

    fun silences(cue: CoachCue): Boolean = structured && cue is CoachCue.Encouragement

    fun update(
        activeMs: Long,
        distanceMeters: Double,
        segment: Int? = CONTINUOUS,
    ): IntervalCue? {
        val previous = moment
        val now = plan.at(activeMs)
        moment = now
        if (workStart?.segment != segment) workStart = null
        val entered = if (previous == null) activeMs <= OPENING_WINDOW_MS else now.step != previous.step
        if (!entered) return null
        val pace = if (previous?.phase == IntervalPhase.WORK) repeatPace(activeMs, distanceMeters) else null
        pace?.let(paces::add)
        val onTime = now.phase == IntervalPhase.WORK && now.elapsedMs <= ON_TIME_MS
        workStart = segment?.takeIf { onTime }?.let { Mark(activeMs, distanceMeters, it) }
        return cue(now, pace)
    }

    private fun cue(
        now: IntervalMoment,
        pace: Double?,
    ): IntervalCue =
        when (now.phase) {
            IntervalPhase.WARMUP -> IntervalCue.Warmup(now.step, plan)
            IntervalPhase.WORK -> IntervalCue.Work(now.step, plan, now.repeat)
            IntervalPhase.RECOVERY -> IntervalCue.Recovery(now.step, plan, now.repeat, pace)
            IntervalPhase.COOLDOWN -> IntervalCue.Cooldown(now.step, plan, pace)
            IntervalPhase.DONE -> IntervalCue.Done(now.step, plan, paces.takeIf { it.isNotEmpty() }?.average())
        }

    private fun repeatPace(
        activeMs: Long,
        distanceMeters: Double,
    ): Double? {
        val start = workStart ?: return null
        val elapsedMs = activeMs - start.activeMs
        val covered = distanceMeters - start.meters
        val measurable = elapsedMs <= plan.workSeconds * MS_PER_SECOND + ON_TIME_MS && covered >= MIN_REPEAT_METERS
        return (elapsedMs / covered).takeIf { measurable && it in PLAUSIBLE_PACE_SECONDS }
    }

    companion object {
        const val OPENING_WINDOW_MS = 20_000L
        const val ON_TIME_MS = 5_000L
        const val CONTINUOUS = 0
        private const val MS_PER_SECOND = 1_000L
        private const val MIN_REPEAT_METERS = 20.0
        private val PLAUSIBLE_PACE_SECONDS = 120.0..900.0
    }
}
