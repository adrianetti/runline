package com.runline.app.ui

import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.runline.app.R
import com.runline.app.ai.AiConfig
import com.runline.app.ai.AiFailure
import com.runline.app.ai.AiProviderCatalog
import com.runline.app.ai.AiProviderOption
import com.runline.app.ai.AiSettings
import com.runline.app.ai.OwnServerAddress
import com.runline.app.ai.OwnServerCheck
import com.runline.app.ai.OwnServerOffer
import com.runline.app.ai.OwnServerSetup
import com.runline.app.ai.RunnerGoal
import com.runline.app.ai.RunnerGoalStore
import com.runline.app.coaching.VoiceCoachSettings
import com.runline.app.tracking.TrackingService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class AiGoalDraft : ViewModel() {
    var text: String? = null
    var key: String? = null
}

class AiSettingsSheet(
    private val activity: AppCompatActivity,
    state: Bundle? = null,
    private val onChanged: () -> Unit = {},
    private val onConnected: () -> Unit = {},
) {
    private val sheet = AiSheet(activity, R.string.ai_v8_title)
    private val config = AiSettings.load(activity)
    private var provider =
        AiProviderCatalog.find(state?.getString("provider") ?: config.provider)
            ?: AiProviderCatalog.providers.first()
    private val enabled = toggle(R.string.ai_v8_enabled, state?.getBoolean("enabled") ?: config.enabled)
    private val live = toggle(R.string.ai_v8_live, state?.getBoolean("live") ?: config.liveEnabled)
    private val reviews = toggle(R.string.ai_v8_auto_review, state?.getBoolean("reviews") ?: config.automaticReviews)
    private val daily = toggle(R.string.v16_daily, state?.getBoolean("daily") ?: config.dailySuggestion)
    private val notes = toggle(R.string.ai_include_notes, state?.getBoolean("notes") ?: config.includeNotes)
    private val goalStore = RunnerGoalStore(activity)
    private val goalDraft = ViewModelProvider(activity)[AiGoalDraft::class.java]
    private val overallGoal: Pair<TextInputLayout, TextInputEditText>
    private val server: Pair<TextInputLayout, TextInputEditText>
    private val key: Pair<TextInputLayout, TextInputEditText>
    private val removeKey: MaterialButton
    private val connection: MaterialAutoCompleteTextView
    private val liveModel: AiModelPicker
    private val reviewModel: AiModelPicker
    private var offeredHost = state?.getString("offeredHost")
    private var choosing = state?.getBoolean("choosing") ?: false
    private var intervalMinutes = state?.getString("interval")?.toIntOrNull()?.takeIf { it in AiConfig.INTERVAL_MINUTES } ?: config.intervalMinutes
    private var privacyExpanded = state?.getBoolean("privacyExpanded") ?: false
    private val status =
        sheet.text("").apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    private val saveStatus =
        sheet.text("").apply {
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
    private val testButton: MaterialButton
    private var usage: DiagnosticsSheet? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val checkGeneration = AtomicInteger()
    val isShowing get() = sheet.isShowing

    init {
        sheet.column.addView(enabled, sheet.row(0, 4))
        sheet.column.addView(sheet.text(activity.getString(R.string.ai_v8_summary)), sheet.row(0, 4))
        val disclosure =
            sheet.text(activity.getString(R.string.smart_ai_disclosure)).apply {
                visibility = if (privacyExpanded) View.VISIBLE else View.GONE
            }
        val privacyButton =
            sheet.button(activity.getString(R.string.ai_v8_data_costs), R.drawable.ic_shield_check).apply {
                setOnClickListener {
                    privacyExpanded = !privacyExpanded
                    disclosure.visibility = if (privacyExpanded) View.VISIBLE else View.GONE
                    setText(if (privacyExpanded) R.string.ai_v8_hide_details else R.string.ai_v8_data_costs)
                }
                if (privacyExpanded) setText(R.string.ai_v8_hide_details)
            }
        sheet.column.addView(privacyButton, sheet.row(0, 8))
        sheet.column.addView(disclosure, sheet.row(0, 12))

        overallGoal = sheet.field(R.string.smart_overall_goal, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        overallGoal.first.isSaveEnabled = false
        overallGoal.first.helperText = activity.getString(R.string.smart_overall_goal_hint)
        overallGoal.second.apply {
            isSaveEnabled = false
            setSaveFromParentEnabled(false)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            filters = arrayOf(InputFilter.LengthFilter(RunnerGoal.TEXT_LIMIT))
            minLines = 2
            maxLines = 3
            setText(goalDraft.text ?: goalStore.load().text)
            doAfterTextChanged { goalDraft.text = text.toString() }
        }

        connection =
            sheet.dropdown(
                R.string.ai_v8_connection,
                AiProviderCatalog.providers.map(::connectionName),
                AiProviderCatalog.providers.indexOf(provider),
            ) { useProvider(AiProviderCatalog.providers[it]) }
        server = sheet.field(R.string.own_server_address, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        server.first.helperText = activity.getString(R.string.own_server_address_hint)
        server.second.setText(state?.getString("server") ?: config.serverUrl)
        key = sheet.field(R.string.ai_v8_key, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        key.first.isSaveEnabled = false
        key.first.setTextInputAccessibilityDelegate(MaskedFieldDelegate(key.first))
        key.second.apply {
            isSaveEnabled = false
            setSaveFromParentEnabled(false)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(InputFilter.LengthFilter(512))
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setText(goalDraft.key)
        }
        removeKey =
            sheet.button(activity.getString(R.string.ai_remove_key), R.drawable.ic_trash).apply {
                setOnClickListener {
                    runCatching { AiSettings.clearKey(activity, provider.id) }
                        .onSuccess {
                            invalidateCheck()
                            key.second.text?.clear()
                            enabled.isChecked = false
                            live.isChecked = false
                            reviews.isChecked = false
                            daily.isChecked = false
                            showConnection()
                            showStatus(R.string.ai_key_removed)
                            TrackingService.refreshCoaching()
                            onChanged()
                        }.onFailure { showStatus(R.string.ai_error_storage) }
                }
            }
        sheet.column.addView(removeKey, sheet.row(0, 8))
        showConnection()

        section(R.string.ai_v8_models)
        liveModel =
            AiModelPicker(
                sheet,
                R.string.ai_v8_live_model,
                AiProviderCatalog.DEFAULT_LIVE_MODEL,
                AiModelPicker.Saved(
                    state?.getString("liveModel") ?: config.liveModel,
                    state?.getString("liveCustom"),
                    state?.getBoolean("liveCustomSelected"),
                ),
                { provider },
                ::invalidateCheck,
            )
        reviewModel =
            AiModelPicker(
                sheet,
                R.string.smart_ai_review_model,
                AiProviderCatalog.DEFAULT_REVIEW_MODEL,
                AiModelPicker.Saved(
                    state?.getString("reviewModel") ?: config.reviewModel,
                    state?.getString("reviewCustom"),
                    state?.getBoolean("reviewCustomSelected"),
                ),
                { provider },
                ::invalidateCheck,
            )
        testButton =
            sheet.button(activity.getString(R.string.ai_test), R.drawable.ic_check).apply {
                setOnClickListener { testConnection(status) }
            }
        sheet.column.addView(testButton, sheet.row(0, 4))
        sheet.column.addView(status, sheet.row(4, 12))

        sheet.column.addView(
            sheet.button(activity.getString(R.string.diag_v12_usage), R.drawable.ic_history).apply {
                setOnClickListener {
                    usage?.close()
                    usage = DiagnosticsSheet(activity, usageOnly = true).also { it.show() }
                }
            },
            sheet.row(0, 12),
        )
        if (state?.getBoolean("usage") == true) sheet.column.post { usage = DiagnosticsSheet(activity, usageOnly = true).also { it.show() } }
        section(R.string.ai_v8_features)
        val allFeatures = toggle(R.string.ai_v9_all_features, live.isChecked && reviews.isChecked && daily.isChecked)
        var synchronizingFeatures = false
        allFeatures.setOnCheckedChangeListener { _, checked ->
            if (!synchronizingFeatures) {
                synchronizingFeatures = true
                live.isChecked = checked
                reviews.isChecked = checked
                daily.isChecked = checked
                if (checked) enabled.isChecked = true
                synchronizingFeatures = false
            }
        }
        listOf(live, reviews, daily).forEach { feature ->
            feature.setOnCheckedChangeListener { _, _ ->
                if (!synchronizingFeatures) {
                    synchronizingFeatures = true
                    allFeatures.isChecked = live.isChecked && reviews.isChecked && daily.isChecked
                    synchronizingFeatures = false
                }
            }
        }
        sheet.column.addView(allFeatures, sheet.row(0, 12))
        sheet.column.addView(live, sheet.row(0, 4))
        sheet.column.addView(sheet.text(activity.getString(R.string.ai_v8_live_hint), 14), sheet.row(0, 12))
        val intervals = AiConfig.INTERVAL_MINUTES.toList()
        val intervalNames = intervals.map { activity.getString(R.string.ai_v8_minutes, it) }
        sheet.dropdown(R.string.ai_v8_interval, intervalNames, intervals.indexOf(intervalMinutes)) { intervalMinutes = intervals[it] }
        listOf(daily, reviews, notes).forEach { sheet.column.addView(it, sheet.row(0, 8)) }
        sheet.primaryAction(
            sheet.button(activity.getString(R.string.coach_ui_save), filled = true).apply {
                setOnClickListener { save() }
            },
            saveStatus,
        )
        key.second.doAfterTextChanged {
            goalDraft.key = it.toString()
            key.first.error = null
            invalidateCheck()
        }
        server.second.doAfterTextChanged {
            val typed = it.toString()
            server.first.error = null
            invalidateCheck()
            if (OwnServerSetup.isCode(typed)) paste(typed) else showConnection()
        }
        offeredHost?.takeIf { isOffered() }?.let(::showOffer)
        sheet.dialog.setOnDismissListener {
            dispose()
            sheet.closed = true
        }
    }

    fun show() = sheet.show()

    fun close() {
        dispose()
        sheet.close()
    }

    fun saveState() =
        Bundle().apply {
            putBoolean("usage", usage?.isShowing == true)
            putBoolean("enabled", enabled.isChecked)
            putBoolean("live", live.isChecked)
            putBoolean("daily", daily.isChecked)
            putBoolean("reviews", reviews.isChecked)
            putBoolean("notes", notes.isChecked)
            putString("provider", provider.id)
            putString("server", server.second.text.toString())
            putString("offeredHost", offeredHost)
            putBoolean("choosing", choosing)
            putString("liveModel", liveModel.value())
            putString("reviewModel", reviewModel.value())
            putString("liveCustom", liveModel.customValue())
            putString("reviewCustom", reviewModel.customValue())
            putBoolean("liveCustomSelected", liveModel.isCustom())
            putBoolean("reviewCustomSelected", reviewModel.isCustom())
            putString("interval", intervalMinutes.toString())
            putBoolean("privacyExpanded", privacyExpanded)
        }

    private fun connectionName(option: AiProviderOption): String {
        val own = option == AiProviderCatalog.ownServer
        return if (own) activity.getString(R.string.own_server_name) else option.name
    }

    private fun useProvider(selected: AiProviderOption) {
        if (selected == provider) return
        provider = selected
        key.second.text?.clear()
        server.first.error = null
        liveModel.providerChanged()
        reviewModel.providerChanged()
        showConnection()
        invalidateCheck()
    }

    private fun showConnection() {
        val saved = storedKeyFits()
        val hint = if (provider.keyRequired) R.string.ai_key_hint else R.string.own_server_key_hint
        key.first.helperText = activity.getString(if (saved) R.string.ai_key_saved else hint)
        removeKey.visibility = if (saved) View.VISIBLE else View.GONE
        server.first.visibility = if (provider == AiProviderCatalog.ownServer) View.VISIBLE else View.GONE
    }

    private fun serverUrl(): String {
        val typed = server.second.text.toString()
        return OwnServerAddress.normalize(typed) ?: if (provider == AiProviderCatalog.ownServer) typed.trim() else ""
    }

    private fun draft() =
        AiConfig(
            enabled.isChecked,
            live.isChecked,
            reviews.isChecked,
            false,
            liveModel.value(),
            reviewModel.value(),
            intervalMinutes,
            notes.isChecked,
            provider.id,
            daily.isChecked,
            serverUrl(),
        )

    fun offer(setup: OwnServerSetup) {
        connection.setText(connectionName(AiProviderCatalog.ownServer), false)
        useProvider(AiProviderCatalog.ownServer)
        server.second.setText(setup.address)
        key.second.setText(setup.key)
        liveModel.use(emptyList())
        reviewModel.use(emptyList())
        enabled.isChecked = true
        live.isChecked = true
        showOffer(setup.host)
    }

    private fun paste(code: String) {
        val setup = OwnServerSetup.read(code)
        server.second.text?.clear()
        if (setup == null) show(saveStatus, activity.getString(R.string.own_server_code_invalid)) else offer(setup)
    }

    private fun isOffered() = provider == AiProviderCatalog.ownServer && serverUrl() == "https://$offeredHost"

    private fun showOffer(host: String) {
        offeredHost = host
        show(saveStatus, activity.getString(R.string.own_server_offer, host))
    }

    private fun storedKeyFits(): Boolean {
        val sameServer = provider != AiProviderCatalog.ownServer || serverUrl() == config.serverUrl
        return sameServer && AiSettings.isKeyStored(activity, provider.id)
    }

    private fun save() {
        val unknownModel = choosing || (liveModel.value().isBlank() && reviewModel.value().isBlank())
        val checkFirst = enabled.isChecked && provider == AiProviderCatalog.ownServer && unknownModel
        if (checkFirst) testConnection(saveStatus, ::store) else store()
    }

    private fun store() {
        var desired = draft()
        if (!desired.valid() && !enabled.isChecked) desired = config.copy(enabled = false, automaticPlanUpdates = false)
        if (!desired.valid()) {
            validateServer()
            validateModels()
        } else if (!desired.enabled || validateKey()) {
            runCatching { persist(desired) }
                .onSuccess {
                    goalDraft.text = null
                    TrackingService.refreshCoaching()
                    onChanged()
                    if (desired.enabled && isOffered()) onConnected()
                    close()
                }.onFailure { show(saveStatus, activity.getString(R.string.ai_error_storage)) }
        }
    }

    private fun persist(desired: AiConfig) {
        val own = AiProviderCatalog.OWN_SERVER
        if (desired.serverUrl != config.serverUrl && AiSettings.isKeyStored(activity, own)) AiSettings.clearKey(activity, own)
        val entered = enteredKey()
        if (entered.isNotEmpty() && provider.acceptsKey(entered)) AiSettings.saveKey(activity, provider.id, entered)
        goalStore.save(RunnerGoal(overallGoal.second.text.toString()))
        AiSettings.save(activity, desired)
        if (desired.enabled && desired.liveEnabled && isOffered()) turnOnVoiceCoach()
    }

    private fun enteredKey() =
        key.second.text
            .toString()
            .trim()

    private fun validateKey(): Boolean {
        val entered = enteredKey()
        val problem =
            when {
                entered.isNotEmpty() && !provider.acceptsKey(entered) -> R.string.ai_error_key
                entered.isEmpty() && provider.keyRequired && !storedKeyFits() -> R.string.ai_v8_key_required
                else -> null
            }
        key.first.error = problem?.let(activity::getString)
        if (problem != null) key.second.requestFocus()
        return problem == null
    }

    private fun turnOnVoiceCoach() {
        val coach = VoiceCoachSettings.load(activity)
        if (!coach.enabled) VoiceCoachSettings.save(activity, coach.copy(enabled = true))
    }

    private fun canAsk(askForModel: Boolean): Boolean {
        val modelsChosen = askForModel || validateModels()
        return validateServer() && modelsChosen && validateKey()
    }

    private fun testConnection(
        report: TextView,
        whenSettled: (() -> Unit)? = null,
    ) {
        val own = provider == AiProviderCatalog.ownServer
        val askForModel = own && liveModel.value().isBlank() && reviewModel.value().isBlank()
        if (!canAsk(askForModel)) return
        val stored = if (storedKeyFits()) AiSettings.readKey(activity, provider.id).orEmpty() else ""
        val candidate = enteredKey().ifEmpty { stored }
        val connection =
            com.runline.app.diagnostics.Diagnostics
                .provider(activity, "connection", draft())
        val chosen = if (askForModel) emptyList() else listOf(liveModel.value(), reviewModel.value()).distinct()
        val generation = checkGeneration.incrementAndGet()
        val wanted = { checkGeneration.get() == generation && !Thread.currentThread().isInterrupted }
        testButton.isEnabled = false
        show(report, activity.getString(if (own) R.string.own_server_checking else R.string.ai_testing))
        worker.execute {
            val result = runCatching { OwnServerCheck.run(connection, candidate, chosen, wanted) }
            main.post { finishCheck(generation) { showChecked(result, report, chosen.isEmpty(), whenSettled) } }
        }
    }

    private fun finishCheck(
        generation: Int,
        show: () -> Unit,
    ) {
        if (sheet.closed) return
        testButton.isEnabled = true
        if (checkGeneration.get() == generation) show()
    }

    private fun showChecked(
        result: Result<OwnServerOffer>,
        report: TextView,
        fillIn: Boolean,
        whenSettled: (() -> Unit)?,
    ) {
        val offer = result.getOrNull()
        if (fillIn && offer != null) listOf(liveModel, reviewModel).forEach { it.use(offer.models) }
        choosing = offer?.settled == false && offer.models.isNotEmpty()
        if (choosing) liveModel.focus()
        val message = offer?.let(::checkedMessage) ?: failedMessage(result.exceptionOrNull())
        if (offer?.settled == true && whenSettled != null) whenSettled() else show(report, activity.getString(message))
    }

    private fun checkedMessage(offer: OwnServerOffer) =
        when {
            offer.models.isEmpty() -> R.string.own_server_no_model
            !offer.settled -> R.string.own_server_choose
            provider == AiProviderCatalog.ownServer -> R.string.own_server_test_ok
            else -> R.string.ai_v8_test_ok
        }

    private fun failedMessage(error: Throwable?): Int {
        val reason = (error as? AiFailure)?.reason
        return if (provider == AiProviderCatalog.ownServer) OwnServerText.of(reason) else AiSheet.errorText(reason)
    }

    private fun validateServer(): Boolean {
        val valid = provider != AiProviderCatalog.ownServer || OwnServerAddress.normalize(serverUrl()) != null
        server.first.error = if (valid) null else activity.getString(R.string.own_server_address_required)
        if (!valid) server.second.requestFocus()
        return valid
    }

    private fun validateModels(): Boolean {
        val validLive = liveModel.validate()
        val validReview = reviewModel.validate()
        return validLive && validReview
    }

    private fun invalidateCheck() {
        checkGeneration.incrementAndGet()
        status.visibility = View.GONE
        saveStatus.visibility = View.GONE
    }

    private fun dispose() {
        usage?.close()
        usage = null
        checkGeneration.incrementAndGet()
        val typedKey = goalDraft.key.takeIf { activity.isChangingConfigurations }
        key.second.text?.clear()
        goalDraft.key = typedKey
        worker.shutdownNow()
        if (!activity.isChangingConfigurations) goalDraft.text = null
    }

    private fun showStatus(message: Int) = show(status, activity.getString(message))

    private fun show(
        place: TextView,
        message: String,
    ) {
        place.text = message
        place.visibility = View.VISIBLE
    }

    private fun section(label: Int) {
        sheet.column.addView(sheet.text(activity.getString(label), 18, true), sheet.row(20, 12))
    }

    private fun toggle(
        label: Int,
        checked: Boolean,
    ) = MaterialSwitch(activity).apply {
        setText(label)
        isChecked = checked
        minHeight = sheet.dp(56)
        setPadding(0, sheet.dp(8), 0, sheet.dp(8))
    }
}
