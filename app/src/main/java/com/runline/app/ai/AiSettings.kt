package com.runline.app.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AiConfig(
    val enabled: Boolean = false,
    val liveEnabled: Boolean = false,
    val automaticReviews: Boolean = false,
    val automaticPlanUpdates: Boolean = false,
    val liveModel: String = AiProviderCatalog.DEFAULT_LIVE_MODEL,
    val reviewModel: String = AiProviderCatalog.DEFAULT_REVIEW_MODEL,
    val intervalMinutes: Int = DEFAULT_INTERVAL_MINUTES,
    val includeNotes: Boolean = false,
    val provider: String = AiProviderCatalog.ANTHROPIC,
    val dailySuggestion: Boolean = false,
    val serverUrl: String = "",
) {
    fun valid(): Boolean {
        val option = AiProviderCatalog.find(provider) ?: return false
        val reachable = option.id != AiProviderCatalog.OWN_SERVER || OwnServerAddress.normalize(serverUrl) == serverUrl
        return reachable && intervalMinutes in INTERVAL_MINUTES && option.accepts(liveModel) && option.accepts(reviewModel)
    }

    fun coachProvider(onMetric: (AiRequestMetric) -> Unit = {}): CoachAiProvider =
        if (provider == AiProviderCatalog.OWN_SERVER) {
            OwnServerProvider(HttpAiTransport(serverUrl), onMetric)
        } else {
            AnthropicProvider(onMetric = onMetric)
        }

    fun isReady(hasKey: Boolean) = enabled && hasKey && valid()

    companion object {
        val INTERVAL_MINUTES = 1..10
        const val DEFAULT_INTERVAL_MINUTES = 2

        fun validModel(value: String) = AiProviderCatalog.anthropic.accepts(value)
    }
}

object AiSettings {
    private val changes =
        java.util.concurrent.atomic
            .AtomicLong()

    fun revision(): Long = changes.get()

    private fun changed(context: Context) {
        changes.incrementAndGet()
        check(prefs(context).edit().putLong("epoch", cacheEpoch(context) + 1).commit())
        AiSpokenHistory.clearAll()
        SmartRunAi.clear()
    }

    fun cacheEpoch(context: Context) = prefs(context).getLong("epoch", 0)

    private fun prefs(context: Context) = context.getSharedPreferences("ai_settings", Context.MODE_PRIVATE)

    fun load(context: Context): AiConfig =
        prefs(context).let { p ->
            AiConfig(
                p.getBoolean("enabled", false),
                p.getBoolean("live", false),
                p.getBoolean("reviews", false),
                p.getBoolean("adapt", false),
                p.getString("liveModel", null) ?: AiProviderCatalog.DEFAULT_LIVE_MODEL,
                p.getString("reviewModel", null) ?: AiProviderCatalog.DEFAULT_REVIEW_MODEL,
                p.getInt("livePace", AiConfig.DEFAULT_INTERVAL_MINUTES),
                p.getBoolean("includeNotes", false),
                p.getString("provider", null) ?: AiProviderCatalog.ANTHROPIC,
                p.getBoolean("dailySuggestion", false),
                p.getString("serverUrl", null).orEmpty(),
            ).takeIf { it.valid() } ?: AiConfig()
        }

    fun isReady(context: Context): Boolean = load(context).let { it.isReady(hasKey(context, it.provider)) }

    fun save(
        context: Context,
        config: AiConfig,
    ) {
        require(config.valid())
        changed(context)
        check(
            prefs(context)
                .edit()
                .putBoolean("enabled", config.enabled)
                .putBoolean("live", config.liveEnabled)
                .putBoolean("reviews", config.automaticReviews)
                .putBoolean("adapt", config.automaticPlanUpdates)
                .putString("liveModel", config.liveModel)
                .putString("reviewModel", config.reviewModel)
                .putInt("livePace", config.intervalMinutes)
                .putBoolean("includeNotes", config.includeNotes)
                .putString("provider", config.provider)
                .putBoolean("dailySuggestion", config.dailySuggestion)
                .putString("serverUrl", config.serverUrl)
                .commit(),
        )
    }

    fun hasKey(
        context: Context,
        provider: String = load(context).provider,
    ): Boolean = !option(provider).keyRequired || isKeyStored(context, provider)

    fun isKeyStored(
        context: Context,
        provider: String,
    ): Boolean = keyFile(context, option(provider)).exists()

    fun saveKey(
        context: Context,
        provider: String,
        value: String,
    ) {
        val option = option(provider)
        require(value.isNotEmpty() && option.acceptsKey(value))
        changed(context)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(option.keyAlias)) }
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val atomic = android.util.AtomicFile(keyFile(context, option))
        val stream = atomic.startWrite()
        try {
            stream.write((Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)).toByteArray())
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    internal fun readKey(
        context: Context,
        provider: String,
    ): String? = if (hasKey(context, provider) && !isKeyStored(context, provider)) "" else storedKey(context, provider)

    private fun storedKey(
        context: Context,
        provider: String,
    ): String? =
        runCatching {
            val option = option(provider)
            val parts =
                android.util
                    .AtomicFile(keyFile(context, option))
                    .readFully()
                    .toString(Charsets.UTF_8)
                    .split(':')
            require(parts.size == 2)
            Cipher
                .getInstance("AES/GCM/NoPadding")
                .apply {
                    init(Cipher.DECRYPT_MODE, key(option.keyAlias), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
                }.doFinal(Base64.decode(parts[1], Base64.NO_WRAP))
                .toString(Charsets.UTF_8)
        }.getOrNull()

    fun clearKey(
        context: Context,
        provider: String,
    ) {
        val option = option(provider)
        changed(context)
        android.util.AtomicFile(keyFile(context, option)).delete()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(option.keyAlias) }
        val config = load(context)
        if (config.provider != provider) return
        save(
            context,
            config.copy(
                enabled = false,
                liveEnabled = false,
                automaticReviews = false,
                automaticPlanUpdates = false,
                dailySuggestion = false,
            ),
        )
    }

    private fun option(provider: String) = requireNotNull(AiProviderCatalog.find(provider))

    private fun keyFile(
        context: Context,
        option: AiProviderOption,
    ) = java.io.File(context.noBackupFilesDir, option.keyFile)

    @Synchronized private fun key(alias: String): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec
                        .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }.generateKey()
    }
}
