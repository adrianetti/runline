package com.runline.app.ai

import org.junit.Assert.*
import org.junit.Test

class AiProviderCatalogTest {
    @Test fun freshConfigurationIsOfflineUntilExplicitlyEnabled() {
        val config = AiConfig()
        assertFalse(config.enabled)
        assertFalse(config.liveEnabled)
        assertFalse(config.automaticReviews)
        assertFalse(config.automaticPlanUpdates)
        assertFalse(config.includeNotes)
        assertFalse(config.isReady(hasKey = true))
    }

    @Test fun readinessRequiresBothEnablementAndStoredKey() {
        val config = AiConfig(enabled = true)
        assertFalse(config.isReady(hasKey = false))
        assertTrue(config.isReady(hasKey = true))
        assertFalse(config.copy(provider = "unsupported").isReady(hasKey = true))
    }

    @Test fun currentPresetsAndLegacyCustomModelsRemainDistinct() {
        val provider = AiProviderCatalog.find(AiProviderCatalog.ANTHROPIC)!!
        assertTrue(provider.presetIndex(AiConfig().liveModel) >= 0)
        assertTrue(provider.presetIndex(AiConfig().reviewModel) >= 0)
        val legacy = "claude-haiku-4-5-20251001"
        assertEquals(-1, provider.presetIndex(legacy))
        assertTrue(AiConfig(liveModel = legacy).valid())
        assertEquals(legacy, AiConfig(liveModel = legacy).liveModel)
        assertNull(AiProviderCatalog.find("openai"))
    }

    @Test fun everyCurrentAnthropicFamilyIsAPresetWithAValidUniqueId() {
        val models = AiProviderCatalog.find(AiProviderCatalog.ANTHROPIC)!!.models
        val ids = models.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals(models.size, models.map { it.name }.toSet().size)
        assertTrue(ids.all { AiConfig.validModel(it) })
        for (family in listOf("haiku", "sonnet", "opus", "fable")) {
            assertTrue(family, ids.any { it.startsWith("claude-$family-") })
        }
        assertTrue(ids.containsAll(listOf("claude-fable-5-2", "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5")))
    }

    @Test fun aModelSavedAsCustomBeforeItBecameAPresetNowSelectsThePreset() {
        val provider = AiProviderCatalog.find(AiProviderCatalog.ANTHROPIC)!!
        val index = provider.presetIndex("claude-opus-5-5")
        assertTrue(index >= 0)
        assertEquals("Opus 5.5", provider.models[index].name)
        assertEquals("Fable 5.2", provider.models[provider.presetIndex("claude-fable-5-2")].name)
    }

    @Test fun invalidCustomIdsAndIntervalsCannotBecomeReady() {
        for (model in listOf("", "claude-model?key=bad", "https://example.com", "claude-" + "a".repeat(101))) {
            assertFalse(AiConfig(enabled = true, liveModel = model).isReady(hasKey = true))
        }
        assertFalse(AiConfig(enabled = true, intervalMinutes = 0).isReady(hasKey = true))
        assertFalse(AiConfig(enabled = true, intervalMinutes = 11).isReady(hasKey = true))
    }

    @Test fun anthropicNeedsAFullKeyAndAnOwnServerMayHaveAShortOneOrNone() {
        val refused = listOf("", "short", "k".repeat(19), "k".repeat(513), "k".repeat(30) + " ")
        for (key in refused) assertFalse(key, AiProviderCatalog.anthropic.acceptsKey(key))
        assertTrue(AiProviderCatalog.anthropic.acceptsKey("k".repeat(20)))
        for (key in listOf("", "lm", "k".repeat(512))) assertTrue(key, AiProviderCatalog.ownServer.acceptsKey(key))
        for (key in listOf("two words", "k".repeat(513), "ñ")) assertFalse(key, AiProviderCatalog.ownServer.acceptsKey(key))
    }
}
