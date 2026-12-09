package com.runline.app.ui

import android.graphics.Rect
import android.text.format.DateFormat
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModel
import com.google.android.material.button.MaterialButton
import com.runline.app.R
import com.runline.app.ai.AiSettings
import com.runline.app.ai.SmartRunAi
import com.runline.app.ai.SmartRunAiState
import com.runline.app.core.CoachConfig
import com.runline.app.core.SessionIntent
import com.runline.app.core.SmartRunChoices
import com.runline.app.core.SmartRunGoal
import com.runline.app.core.SmartRunGoalType
import com.runline.app.core.SmartRunKind
import com.runline.app.core.SmartRunSuggestion
import java.util.Date

class RunPreparation : ViewModel() {
    var intent: SessionIntent? = null
    var expandedSuggestionId: String? = null
    var scrollY: Int? = null
}

internal class DailySuggestionView(
    private val activity: AppCompatActivity,
    private val preparation: RunPreparation,
    private val onSelectionChanged: () -> Unit,
) : LinearLayout(activity) {
    private val changed: () -> Unit = { render() }
    private val status = UiText.body(activity, "")
    private val spinner = ProgressBar(activity)
    private val retry =
        MaterialButton(activity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setIconResource(R.drawable.ic_refresh)
            iconPadding = 0
            iconSize = dp(Measure.ICON)
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(Space.M), 0, dp(Space.M), 0)
            contentDescription = activity.getString(R.string.v16_retry_suggestion)
            tooltipText = contentDescription
            setOnClickListener { SmartRunAi.prepare(activity) }
        }
    private val header =
        LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(Measure.TOUCH)
        }
    private val options = LinearLayout(activity).apply { orientation = VERTICAL }
    private val reason = UiText.label(activity, "")
    private val preparedAt = UiText.caption(activity, "")
    private val scroller get() = generateSequence(parent) { it.parent }.filterIsInstance<ScrollView>().firstOrNull()

    init {
        orientation = VERTICAL
        setPadding(0, dp(Space.S), 0, dp(Space.L))
        header.addView(status, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(spinner, LayoutParams(dp(Measure.ICON), dp(Measure.ICON)).apply { marginStart = dp(Space.M) })
        header.addView(retry, LayoutParams(dp(Measure.TOUCH), dp(Measure.TOUCH)))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(options, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(reason, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(Space.S) })
        addView(preparedAt, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(Space.S) })
        SmartRunAi.listen(changed)
        render()
    }

    fun dispose() = SmartRunAi.unlisten(changed)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val restored = preparation.scrollY ?: return
        preparation.scrollY = null
        doOnPreDraw {
            scroller?.scrollTo(0, restored)
            reveal()
        }
    }

    private fun reveal() {
        val last = listOf(preparedAt, reason).firstOrNull { it.isVisible } ?: return
        last.requestRectangleOnScreen(Rect(0, 0, last.width, last.height + dp(Space.M)), true)
    }

    fun render() {
        visibility = if (AiSettings.load(activity).dailySuggestion && AiSettings.isReady(activity)) VISIBLE else GONE
        if (visibility == GONE) return
        val state = SmartRunAi.snapshot(activity)
        val choices = state?.choices
        val running = state?.running == true
        header.visibility = if (choices == null || running) VISIBLE else GONE
        spinner.visibility = if (running) VISIBLE else GONE
        retry.visibility = if (!running && choices == null) VISIBLE else GONE
        status.setText(statusText(state))
        options.removeAllViews()
        val focus = if (state != null && choices != null) focus(state, choices) else null
        if (state != null && choices != null) choices.ordered.forEach { options.addView(row(state, choices, it)) }
        reason.visibility = if (focus != null) VISIBLE else GONE
        reason.text = focus?.rationale.orEmpty()
        val prepared = state?.preparedAtMs?.takeIf { focus != null }
        preparedAt.visibility = if (prepared != null) VISIBLE else GONE
        prepared?.let {
            preparedAt.text = activity.getString(R.string.v161_prepared_at, DateFormat.getTimeFormat(activity).format(Date(it)))
        }
    }

    private fun statusText(state: SmartRunAiState?) =
        when {
            state?.running == true -> R.string.smart_goal_thinking
            state?.changed == true -> R.string.v16_suggestion_changed
            state?.failure != null -> R.string.v16_suggestion_failed
            else -> R.string.v16_daily
        }

    private fun selectedKind(state: SmartRunAiState): SmartRunKind? {
        val id = state.id ?: return null
        return preparation.intent?.takeIf { it.source == SMART && it.suggestionId == id }?.kind
    }

    private fun focus(
        state: SmartRunAiState,
        choices: SmartRunChoices,
    ): SmartRunSuggestion? =
        choices.option(choices.topPick)?.takeIf { state.id != null && preparation.expandedSuggestionId == state.id }
            ?: selectedKind(state)?.let(choices::option)

    private fun row(
        state: SmartRunAiState,
        choices: SmartRunChoices,
        option: SmartRunSuggestion,
    ): LinearLayout {
        val rest = option.goalType == SmartRunGoalType.REST
        val choice =
            ChoiceRow.Choice(
                title = SuggestionOptionText.title(activity, option.kind),
                detail = if (rest) "" else SuggestionOptionText.detail(activity, option),
                tag = if (option.kind == choices.topPick) activity.getString(R.string.v161_recommended) else "",
                selected = !rest && option.kind == selectedKind(state),
            )
        return ChoiceRow.view(activity, choice) { choose(state, option) }
    }

    private fun choose(
        state: SmartRunAiState,
        option: SmartRunSuggestion,
    ) {
        val id = state.id ?: return
        if (option.goalType == SmartRunGoalType.REST) {
            preparation.expandedSuggestionId = id.takeIf { preparation.expandedSuggestionId != id }
            render()
            doOnPreDraw { reveal() }
            return
        }
        preparation.intent =
            if (selectedKind(state) == option.kind) {
                null
            } else {
                SessionIntent(SmartRunGoal.toCoachConfig(option, CoachConfig()), SMART, id, kind = option.kind)
            }
        preparation.expandedSuggestionId = null
        preparation.scrollY = scroller?.scrollY
        onSelectionChanged()
    }

    private fun dp(value: Int) = UiText.dp(activity, value)

    private companion object {
        const val SMART = "smart"
    }
}
