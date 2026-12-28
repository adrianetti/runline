package com.runline.app.ai

data class AiModelPreset(
    val id: String,
    val name: String,
)

data class AiProviderOption(
    val id: String,
    val name: String,
    val models: List<AiModelPreset>,
    val keyFile: String,
    val keyAlias: String,
    private val modelId: Regex,
    val keyRequired: Boolean = true,
    private val keyLengths: IntRange = FULL_KEY,
) {
    fun accepts(model: String): Boolean = model.matches(modelId)

    fun acceptsKey(key: String): Boolean = if (key.isEmpty()) !keyRequired else key.length in keyLengths && key.all { it in VISIBLE }

    fun presetIndex(modelId: String): Int = models.indexOfFirst { it.id == modelId }

    private companion object {
        val FULL_KEY = 20..512
        val VISIBLE = '!'..'~'
    }
}

object AiProviderCatalog {
    const val ANTHROPIC = "anthropic"
    const val OWN_SERVER = "own_server"
    const val DEFAULT_LIVE_MODEL = "claude-haiku-5-5"
    const val DEFAULT_REVIEW_MODEL = "claude-sonnet-5-5"
    val anthropic =
        AiProviderOption(
            ANTHROPIC,
            "Anthropic",
            listOf(
                AiModelPreset(DEFAULT_LIVE_MODEL, "Haiku 5.5"),
                AiModelPreset("claude-haiku-4-5", "Haiku 4.5"),
                AiModelPreset(DEFAULT_REVIEW_MODEL, "Sonnet 5.5"),
                AiModelPreset("claude-sonnet-5", "Sonnet 5"),
                AiModelPreset("claude-sonnet-4-6", "Sonnet 4.6"),
                AiModelPreset("claude-opus-5-5", "Opus 5.5"),
                AiModelPreset("claude-opus-5", "Opus 5"),
                AiModelPreset("claude-opus-4-8", "Opus 4.8"),
                AiModelPreset("claude-opus-4-7", "Opus 4.7"),
                AiModelPreset("claude-opus-4-6", "Opus 4.6"),
                AiModelPreset("claude-fable-5-2", "Fable 5.2"),
                AiModelPreset("claude-fable-5-1", "Fable 5.1"),
                AiModelPreset("claude-fable-5", "Fable 5"),
            ),
            keyFile = "anthropic-key.enc",
            keyAlias = "runline-anthropic-v1",
            modelId = Regex("claude-[a-zA-Z0-9._-]{3,100}"),
        )
    val ownServer =
        AiProviderOption(
            OWN_SERVER,
            "Own server",
            emptyList(),
            keyFile = "own-server-key.enc",
            keyAlias = "runline-own-server-v1",
            modelId = Regex("[a-zA-Z0-9][a-zA-Z0-9._:/@-]{0,106}"),
            keyRequired = false,
            keyLengths = 1..512,
        )
    val providers = listOf(anthropic, ownServer)

    fun find(id: String): AiProviderOption? = providers.firstOrNull { it.id == id }
}
