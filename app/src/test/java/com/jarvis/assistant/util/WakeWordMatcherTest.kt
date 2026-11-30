package com.jarvis.assistant.util

import com.jarvis.assistant.util.WakeWordMatcher.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordMatcherTest {

    private fun w(text: String, conf: Double) = Word(text, conf)

    @Test
    fun acceptsConfiguredNameAndPhrase() {
        assertTrue(WakeWordMatcher.evaluate(listOf(w("rumuk", 0.9)), listOf("rumuk")).accepted)
        assertTrue(WakeWordMatcher.evaluate(listOf(w("hey", 0.8), w("rumuk", 0.8)), listOf("rumuk")).accepted)
    }

    @Test
    fun rejectsOtherNamesAndUnrelatedSpeech() {
        assertFalse(WakeWordMatcher.evaluate(listOf(w("jarvis", 0.95)), listOf("rumuk")).accepted)
        assertFalse(WakeWordMatcher.evaluate(listOf(w("hello", 0.95), w("there", 0.95)), listOf("rumuk")).accepted)
    }

    @Test
    fun keepsOriginalConfidenceThresholds() {
        // name word below 0.70
        assertFalse(WakeWordMatcher.evaluate(listOf(w("jarvis", 0.69)), listOf("jarvis")).accepted)
        // standalone name needs average >= 0.75
        assertFalse(WakeWordMatcher.evaluate(listOf(w("jarvis", 0.72)), listOf("jarvis")).accepted)
        assertTrue(WakeWordMatcher.evaluate(listOf(w("jarvis", 0.75)), listOf("jarvis")).accepted)
        // phrase needs average >= 0.65
        assertFalse(WakeWordMatcher.evaluate(listOf(w("hey", 0.4), w("jarvis", 0.7)), listOf("jarvis")).accepted)
        assertTrue(WakeWordMatcher.evaluate(listOf(w("hey", 0.6), w("jarvis", 0.72)), listOf("jarvis")).accepted)
    }

    @Test
    fun fallbackJarvisAndCustomNameBothWorkWhenBothConfigured() {
        val names = listOf("rumuk", "jarvis")
        assertEquals("rumuk", WakeWordMatcher.evaluate(listOf(w("rumuk", 0.9)), names).matchedName)
        assertEquals("jarvis", WakeWordMatcher.evaluate(listOf(w("jarvis", 0.9)), names).matchedName)
    }

    @Test
    fun multiWordNamesMustMatchInOrder() {
        val names = listOf("blue star")
        assertTrue(WakeWordMatcher.evaluate(listOf(w("hey", 0.9), w("blue", 0.9), w("star", 0.9)), names).accepted)
        assertFalse(WakeWordMatcher.evaluate(listOf(w("star", 0.9), w("blue", 0.9)), names).accepted)
    }

    @Test
    fun emptyInputIsRejected() {
        assertFalse(WakeWordMatcher.evaluate(emptyList(), listOf("jarvis")).accepted)
    }
}
