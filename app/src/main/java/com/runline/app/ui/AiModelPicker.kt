package com.runline.app.ui

import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import androidx.core.widget.doAfterTextChanged
import com.runline.app.R
import com.runline.app.ai.AiModelPreset
import com.runline.app.ai.AiProviderOption

internal class AiModelPicker(
    private val sheet: AiSheet,
    label: Int,
    private val defaultId: String,
    saved: Saved,
    private val provider: () -> AiProviderOption,
    private val onChange: () -> Unit,
) {
    data class Saved(
        val id: String,
        val customText: String?,
        val custom: Boolean?,
    )

    private var models = provider().models
    private var index = models.indexOfFirst { it.id == saved.id }.let { if (it < 0 || saved.custom == true) models.size else it }
    private val choice = sheet.dropdown(label, names(), index, ::select)
    private val custom = sheet.field(R.string.ai_v8_custom_id, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)

    init {
        custom.second.filters = arrayOf(InputFilter.LengthFilter(LONGEST_ID))
        custom.second.setText(saved.customText.orEmpty().ifEmpty { if (isCustom()) saved.id else "" })
        custom.first.helperText = sheet.activity.getString(R.string.ai_v8_custom_hint)
        custom.first.visibility = if (isCustom()) View.VISIBLE else View.GONE
        custom.second.doAfterTextChanged {
            custom.first.error = null
            onChange()
        }
    }

    private fun names() = models.map { it.name } + sheet.activity.getString(R.string.ai_v8_custom_model)

    private fun select(selected: Int) {
        index = selected
        custom.first.visibility = if (isCustom()) View.VISIBLE else View.GONE
        custom.first.error = null
        onChange()
    }

    private fun offer(
        offered: List<AiModelPreset>,
        selected: Int,
    ) {
        models = offered
        custom.second.text?.clear()
        choice.setAdapter(ArrayAdapter(sheet.activity, android.R.layout.simple_list_item_1, names()))
        select(selected)
        choice.setText(names()[index], false)
    }

    fun providerChanged() = provider().let { offer(it.models, it.presetIndex(defaultId).coerceAtLeast(0)) }

    fun use(offered: List<String>) = offer(offered.map { AiModelPreset(it, it) }, 0)

    fun focus() = choice.requestFocus()

    fun isCustom(): Boolean = index == models.size

    fun value(): String = models.getOrNull(index)?.id ?: customValue()

    fun customValue(): String =
        custom.second.text
            .toString()
            .trim()

    fun validate(): Boolean =
        provider().accepts(value()).also { valid ->
            custom.first.error = if (valid) null else sheet.activity.getString(R.string.ai_v8_model_required)
            if (!valid) custom.second.requestFocus()
        }

    private companion object {
        const val LONGEST_ID = 107
    }
}
