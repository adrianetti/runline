package com.runline.app.ai

data class AiModelPreset(
    val id: String,
    val name: String,
)

data class AiProviderOption(
    val id: String,
    val name: String,
    val models: List<AiModelPreset>,
) {
    fun presetIndex(modelId: String): Int = models.indexOfFirst { it.id == modelId }
}

object AiProviderCatalog {
    const val ANTHROPIC = "anthropic"
    const val DEFAULT_LIVE_MODEL = "claude-haiku-5-5"
    const val DEFAULT_REVIEW_MODEL = "claude-sonnet-5-5"
    val providers =
        listOf(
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
            ),
        )

    fun find(id: String): AiProviderOption? = providers.firstOrNull { it.id == id }
}
