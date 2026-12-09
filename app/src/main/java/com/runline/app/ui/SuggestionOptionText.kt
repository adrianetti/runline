package com.runline.app.ui

import android.content.Context
import com.runline.app.R
import com.runline.app.core.ClockFormat
import com.runline.app.core.IntervalPhase
import com.runline.app.core.IntervalPlan
import com.runline.app.core.SmartRunKind
import com.runline.app.core.SmartRunSuggestion
import java.text.NumberFormat
import java.util.Locale

internal object SuggestionOptionText {
    private const val SEPARATOR = " · "
    private const val MS_PER_SECOND = 1_000L
    private const val ROUND_UP_MS = 999L

    fun title(
        context: Context,
        kind: SmartRunKind?,
    ): String =
        context.getString(
            when (kind) {
                SmartRunKind.EASY -> R.string.v16_easy
                SmartRunKind.LONG -> R.string.details_routine_long
                SmartRunKind.TEMPO -> R.string.details_routine_tempo
                SmartRunKind.INTERVALS -> R.string.v27_kind_intervals
                SmartRunKind.REST -> R.string.v16_rest
                null -> R.string.v16_daily
            },
        )

    fun detail(
        context: Context,
        option: SmartRunSuggestion,
    ): String {
        val locale = context.resources.configuration.locales[0]
        val plan = option.intervals
        val size =
            if (plan != null) {
                val easy = clock(plan.recoverySeconds, locale)
                context.getString(R.string.v27_structure, plan.repeats, clock(plan.workSeconds, locale), easy)
            } else {
                option.targetDistanceKm?.let { context.getString(R.string.v16_distance, number(it, locale)) }
            }
        val time = option.durationMinutes?.let { context.getString(R.string.v16_minutes, number(it, locale)) }
        return listOfNotNull(size, time, pace(context, option, locale)).joinToString(SEPARATOR)
    }

    fun phase(
        context: Context,
        plan: IntervalPlan,
        activeMs: Long,
    ): String? {
        val moment = plan.at(activeMs)
        val name =
            when (moment.phase) {
                IntervalPhase.WARMUP -> context.getString(R.string.v27_phase_warmup)
                IntervalPhase.WORK -> repeat(context, R.string.v27_phase_fast, moment.repeat, plan)
                IntervalPhase.RECOVERY -> repeat(context, R.string.v16_easy, moment.repeat, plan)
                IntervalPhase.COOLDOWN -> context.getString(R.string.v27_phase_cooldown)
                IntervalPhase.DONE -> return null
            }
        val left = ClockFormat.pair((moment.remainingMs + ROUND_UP_MS) / MS_PER_SECOND, context.resources.configuration.locales[0])
        return context.getString(R.string.smart_goal_pair, name, left)
    }

    private fun repeat(
        context: Context,
        name: Int,
        repeat: Int,
        plan: IntervalPlan,
    ) = context.getString(R.string.v27_phase_repeat, context.getString(name), repeat, plan.repeats)

    private fun pace(
        context: Context,
        option: SmartRunSuggestion,
        locale: Locale,
    ): String? {
        val low = option.paceMinSecondsPerKm
        val high = option.paceMaxSecondsPerKm
        return when {
            low == null || high == null -> null
            low == high -> context.getString(R.string.smart_pace_value, clock(low, locale))
            else -> context.getString(R.string.smart_pace_range_value, clock(low, locale), clock(high, locale))
        }
    }

    private fun clock(
        seconds: Int,
        locale: Locale,
    ) = ClockFormat.pair(seconds.toLong(), locale)

    private fun number(
        value: Double,
        locale: Locale,
    ) = NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }.format(value)
}
