package com.jarvis.assistant.util

import com.jarvis.assistant.data.model.GeminiConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptGeneratorPersonaTest {

    private fun prompt(personality: String) =
        PromptGenerator.generateSystemPrompt(personality = personality, userName = "Rahul")

    @Test
    fun girlfriendModeOverridesButlerPersonaAtTheEndOfThePrompt() {
        val p = prompt(GeminiConstants.PERSONALITY_GIRLFRIEND)
        assertTrue(p.startsWith("\nYou are Pari") || p.trimStart().startsWith("You are Pari"))
        val overrideIndex = p.indexOf("[GIRLFRIEND MODE")
        assertTrue(overrideIndex > 0)
        // The override must come after the last JARVIS butler rule so it wins.
        assertTrue(overrideIndex > p.lastIndexOf("You are JARVIS. Always maintain"))
    }

    @Test
    fun jarvisModeHasNoGirlfriendOverride() {
        val p = prompt(GeminiConstants.PERSONALITY_ASSISTANT)
        assertFalse(p.contains("[GIRLFRIEND MODE"))
        assertTrue(p.trimStart().startsWith("You are JARVIS, the legendary"))
    }

    @Test
    fun wakeGreetingMatchesPersona() {
        assertEquals("Hey Pari", PromptGenerator.wakeGreeting(GeminiConstants.PERSONALITY_GIRLFRIEND))
        assertEquals("Hey Jarvis", PromptGenerator.wakeGreeting(GeminiConstants.PERSONALITY_ASSISTANT))
    }
}
