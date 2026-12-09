package com.runline.app.core

import java.time.LocalDate

enum class SmartRunGoalType { REST, DISTANCE, TIME, DISTANCE_TIME }

enum class SmartRunEffort { EASY, RECOVERY, STEADY }

enum class SmartRunKind { EASY, LONG, TEMPO, INTERVALS, REST }

data class SmartRunHistoryRun(
    val date: LocalDate,
    val distanceKm: Double,
    val id: String = "",
    val effort: Int? = null,
    val activeDurationMs: Long = 0,
    val elevationGainMeters: Double? = null,
    val startedAtMs: Long = 0,
)

data class SmartRunSuggestion(
    val goalType: SmartRunGoalType,
    val effort: SmartRunEffort = SmartRunEffort.EASY,
    val targetDistanceKm: Double? = null,
    val minDistanceKm: Double? = null,
    val maxDistanceKm: Double? = null,
    val paceMinSecondsPerKm: Int? = null,
    val paceMaxSecondsPerKm: Int? = null,
    val durationMinutes: Double? = null,
    val rationale: String = "",
    val kind: SmartRunKind? = null,
    val intervals: IntervalPlan? = null,
)

data class SmartRunChoices(
    val options: List<SmartRunSuggestion>,
    val topPick: SmartRunKind,
) {
    val ordered: List<SmartRunSuggestion> get() = options.sortedBy { if (it.kind == topPick) -1 else it.kind?.ordinal ?: 0 }

    fun option(kind: SmartRunKind?): SmartRunSuggestion? = options.firstOrNull { it.kind == kind }
}

object SmartRunGoal {
    val RUNNABLE_KINDS = listOf(SmartRunKind.EASY, SmartRunKind.LONG, SmartRunKind.TEMPO, SmartRunKind.INTERVALS)

    fun validate(choices: SmartRunChoices): Boolean {
        val expected = RUNNABLE_KINDS + listOfNotNull(SmartRunKind.REST.takeIf { choices.topPick == it })
        val kinds = choices.options.map { it.kind }
        return kinds.size == expected.size && kinds.toSet() == expected.toSet() && choices.options.all(::validate)
    }

    private fun validKind(suggestion: SmartRunSuggestion): Boolean {
        val kind = suggestion.kind
        val plan = suggestion.intervals
        val rest = kind == SmartRunKind.REST
        val series = kind == SmartRunKind.INTERVALS
        return when {
            kind != null && rest != (suggestion.goalType == SmartRunGoalType.REST) -> false
            plan == null -> !series
            else -> series && suggestion.goalType == SmartRunGoalType.TIME && validPlan(plan, suggestion.durationMinutes)
        }
    }

    private fun validPlan(
        plan: IntervalPlan,
        minutes: Double?,
    ) = plan.isValid() && !plan.paced && minutes == plan.totalMinutes

    fun validate(suggestion: SmartRunSuggestion): Boolean {
        if (suggestion.rationale.trim().length !in 1..240 || !validKind(suggestion)) return false
        val distances = listOf(suggestion.minDistanceKm, suggestion.targetDistanceKm, suggestion.maxDistanceKm)
        val hasDistance = suggestion.goalType in setOf(SmartRunGoalType.DISTANCE, SmartRunGoalType.DISTANCE_TIME)
        val hasTime = suggestion.goalType in setOf(SmartRunGoalType.TIME, SmartRunGoalType.DISTANCE_TIME)
        if (suggestion.goalType == SmartRunGoalType.REST) {
            return distances.all { it == null } && suggestion.durationMinutes == null &&
                suggestion.paceMinSecondsPerKm == null && suggestion.paceMaxSecondsPerKm == null && suggestion.effort != SmartRunEffort.STEADY
        }
        if (hasDistance) {
            if (distances.any { it == null || !it.isFinite() || it !in CoachConfig.DISTANCE_KM_RANGE }) return false
            if (suggestion.targetDistanceKm!! !in suggestion.minDistanceKm!!..suggestion.maxDistanceKm!!) return false
        } else if (distances.any { it != null }) {
            return false
        }
        if (hasTime) {
            val minutes = suggestion.durationMinutes ?: return false
            if (!minutes.isFinite() || minutes !in CoachConfig.DURATION_MINUTES_RANGE) return false
        } else if (suggestion.durationMinutes != null) {
            return false
        }
        val low = suggestion.paceMinSecondsPerKm
        val high = suggestion.paceMaxSecondsPerKm
        if ((low == null) != (high == null)) return false
        if (low != null && high != null && (
                suggestion.goalType == SmartRunGoalType.DISTANCE_TIME ||
                    low !in CoachConfig.PACE_SECONDS_RANGE || high !in low..CoachConfig.PACE_SECONDS_RANGE.last
            )
        ) {
            return false
        }
        if (suggestion.goalType == SmartRunGoalType.DISTANCE_TIME) {
            val pace = suggestion.durationMinutes!! * 60.0 / suggestion.targetDistanceKm!!
            if (!pace.isFinite() || pace < CoachConfig.PACE_SECONDS_RANGE.first || pace > CoachConfig.PACE_SECONDS_RANGE.last) return false
        }
        return true
    }

    fun toCoachConfig(
        suggestion: SmartRunSuggestion,
        base: CoachConfig,
    ): CoachConfig {
        val plan = suggestion.intervals
        if (plan != null) {
            val low = suggestion.paceMinSecondsPerKm
            val paced = plan.copy(paceMinSecondsPerKm = low, paceMaxSecondsPerKm = suggestion.paceMaxSecondsPerKm)
            val unpaced = base.copy(goal = CoachGoal.NONE, paceMinSecondsPerKm = null, paceMaxSecondsPerKm = null, effortIntent = null)
            val session = unpaced.copy(intervals = paced)
            require(session.isValid())
            return session
        }
        val type =
            when (suggestion.goalType) {
                SmartRunGoalType.REST -> CoachGoal.NONE
                SmartRunGoalType.DISTANCE -> CoachGoal.DISTANCE
                SmartRunGoalType.TIME -> CoachGoal.TIME
                SmartRunGoalType.DISTANCE_TIME -> CoachGoal.DISTANCE_TIME
            }
        val result =
            base.copy(
                goal = type,
                distanceKm = suggestion.targetDistanceKm ?: base.distanceKm,
                targetMinutes = suggestion.durationMinutes ?: base.targetMinutes,
                paceMinSecondsPerKm = suggestion.paceMinSecondsPerKm,
                paceMaxSecondsPerKm = suggestion.paceMaxSecondsPerKm,
                effortIntent = suggestion.effort.takeUnless { type == CoachGoal.NONE },
                intervals = null,
            )
        require(result.isValid())
        return result
    }
}
