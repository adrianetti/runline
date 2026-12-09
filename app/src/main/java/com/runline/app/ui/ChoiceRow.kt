package com.runline.app.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.runline.app.R

internal object ChoiceRow {
    data class Choice(
        val title: String,
        val detail: String,
        val tag: String,
        val selected: Boolean,
    )

    fun view(
        context: Context,
        choice: Choice,
        action: () -> Unit,
    ) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = UiText.dp(context, Measure.ACTION)
        isClickable = true
        isFocusable = true
        isSelected = choice.selected
        background = UiRows.ripple(context)
        contentDescription = listOf(choice.title, choice.tag, choice.detail).filter { it.isNotBlank() }.joinToString(". ")
        setOnClickListener { action() }
        addView(mark(context, R.drawable.ic_ai, choice.tag.isNotBlank()), UiRows.square(context))
        addView(words(context, choice), UiRows.weighted().apply { marginStart = UiText.dp(context, Space.L) })
        val check = mark(context, R.drawable.ic_check, choice.selected)
        addView(check, UiRows.square(context).apply { marginStart = UiText.dp(context, Space.M) })
    }

    private fun words(
        context: Context,
        choice: Choice,
    ) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val heading = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(UiText.body(context, choice.title).apply { if (choice.selected) typeface = Type.emphasis() })
        if (choice.tag.isNotBlank()) {
            heading.addView(UiText.caption(context, choice.tag), wrapped().apply { marginStart = UiText.dp(context, Space.S) })
        }
        addView(heading)
        if (choice.detail.isNotBlank()) {
            val detail = UiText.label(context, choice.detail).apply { fontFeatureSettings = Type.TABULAR }
            addView(detail, wrapped().apply { topMargin = UiText.dp(context, Space.XS) })
        }
    }

    private fun mark(
        context: Context,
        icon: Int,
        shown: Boolean,
    ) = UiRows.glyph(context, icon, R.color.on_surface).apply { visibility = if (shown) View.VISIBLE else View.INVISIBLE }

    private fun wrapped() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
}
