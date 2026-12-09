package com.runline.app.core

import org.json.JSONObject

enum class IntervalPhase { WARMUP, WORK, RECOVERY, COOLDOWN, DONE }

data class IntervalMoment(
    val phase: IntervalPhase,
    val repeat: Int,
    val step: Int,
    val elapsedMs: Long,
    val remainingMs: Long,
)

data class IntervalPlan(
    val warmupSeconds: Int,
    val repeats: Int,
    val workSeconds: Int,
    val recoverySeconds: Int,
    val cooldownSeconds: Int,
    val paceMinSecondsPerKm: Int? = null,
    val paceMaxSecondsPerKm: Int? = null,
) {
    private data class Step(
        val phase: IntervalPhase,
        val repeat: Int,
        val seconds: Int,
    )

    val totalSeconds: Int get() = warmupSeconds + repeats * workSeconds + (repeats - 1) * recoverySeconds + cooldownSeconds

    val totalMinutes: Double get() = totalSeconds / SECONDS_PER_MINUTE

    val paced: Boolean get() = paceMinSecondsPerKm != null && paceMaxSecondsPerKm != null

    fun isValid(): Boolean =
        validPace() && warmupSeconds in EASY_SECONDS_RANGE && cooldownSeconds in EASY_SECONDS_RANGE && repeats in REPEATS_RANGE &&
            workSeconds in WORK_SECONDS_RANGE && recoverySeconds in RECOVERY_SECONDS_RANGE

    fun at(activeMs: Long): IntervalMoment {
        val clock = activeMs.coerceAtLeast(0)
        val steps = steps()
        val ends = steps.runningFold(0L) { end, step -> end + step.seconds * MS_PER_SECOND }.drop(1)
        val index = ends.indexOfFirst { clock < it }
        if (index < 0) return IntervalMoment(IntervalPhase.DONE, repeats, steps.size, clock - ends.last(), 0)
        val start = if (index == 0) 0L else ends[index - 1]
        return IntervalMoment(steps[index].phase, steps[index].repeat, index, clock - start, ends[index] - clock)
    }

    fun json(): JSONObject =
        JSONObject()
            .put("warmup_seconds", warmupSeconds)
            .put("repeats", repeats)
            .put("work_seconds", workSeconds)
            .put("recovery_seconds", recoverySeconds)
            .put("cooldown_seconds", cooldownSeconds)
            .put("pace_min", paceMinSecondsPerKm ?: JSONObject.NULL)
            .put("pace_max", paceMaxSecondsPerKm ?: JSONObject.NULL)

    private fun validPace(): Boolean {
        val low = paceMinSecondsPerKm
        val high = paceMaxSecondsPerKm
        if (low == null || high == null) return low == null && high == null
        return low in CoachConfig.PACE_SECONDS_RANGE && high in low..CoachConfig.PACE_SECONDS_RANGE.last
    }

    private fun steps(): List<Step> =
        buildList {
            add(Step(IntervalPhase.WARMUP, 0, warmupSeconds))
            for (repeat in 1..repeats) {
                add(Step(IntervalPhase.WORK, repeat, workSeconds))
                if (repeat < repeats) add(Step(IntervalPhase.RECOVERY, repeat, recoverySeconds))
            }
            add(Step(IntervalPhase.COOLDOWN, repeats, cooldownSeconds))
        }

    companion object {
        val EASY_SECONDS_RANGE = 0..3600
        val REPEATS_RANGE = 2..40
        val WORK_SECONDS_RANGE = 15..1800
        val RECOVERY_SECONDS_RANGE = 15..900
        private const val MS_PER_SECOND = 1_000L
        private const val SECONDS_PER_MINUTE = 60.0

        fun parse(json: JSONObject): IntervalPlan {
            fun pace(key: String) = if (json.isNull(key)) null else json.getInt(key)
            val plan =
                IntervalPlan(
                    json.getInt("warmup_seconds"),
                    json.getInt("repeats"),
                    json.getInt("work_seconds"),
                    json.getInt("recovery_seconds"),
                    json.getInt("cooldown_seconds"),
                    pace("pace_min"),
                    pace("pace_max"),
                )
            require(plan.isValid())
            return plan
        }
    }
}
