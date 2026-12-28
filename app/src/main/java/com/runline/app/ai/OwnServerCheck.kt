package com.runline.app.ai

data class OwnServerOffer(
    val models: List<String>,
    val settled: Boolean,
)

object OwnServerCheck {
    private val notForChat =
        setOf("embed", "embedding", "embeddings", "rerank", "reranker", "bge", "e5", "gte", "minilm", "colbert") +
            setOf("clip", "siglip", "whisper", "tts")
    private val separators = Regex("[^a-z0-9]+")

    fun canChat(model: String): Boolean = model.lowercase(java.util.Locale.ROOT).split(separators).none { it in notForChat }

    fun run(
        connection: CoachAiProvider,
        key: String,
        chosen: List<String>,
        wanted: () -> Boolean,
    ): OwnServerOffer {
        val offered = chosen.ifEmpty { (connection as OwnServerProvider).models(key).filter(::canChat) }
        val settled = chosen.isNotEmpty() || offered.size == 1
        if (settled) {
            for (model in offered) {
                if (!wanted()) throw AiFailure(AiFailure.Reason.DISABLED)
                connection.checkModel(key, model)
            }
        }
        return OwnServerOffer(offered, settled)
    }
}
