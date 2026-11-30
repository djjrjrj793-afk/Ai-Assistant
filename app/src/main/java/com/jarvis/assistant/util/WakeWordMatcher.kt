package com.jarvis.assistant.util

/**
 * Decides whether a Vosk standby hypothesis is a wake call. This is the former hard-coded
 * "jarvis" check generalised to any set of wake names, with the SAME confidence thresholds.
 */
object WakeWordMatcher {
    const val NAME_MIN_CONFIDENCE = 0.70
    const val SINGLE_WORD_MIN_AVG_CONFIDENCE = 0.75
    const val PHRASE_MIN_AVG_CONFIDENCE = 0.65

    data class Word(val text: String, val conf: Double)

    data class Decision(val accepted: Boolean, val matchedName: String?, val reason: String)

    /**
     * @param words recognised words (lowercase, "[unk]" already removed) in spoken order
     * @param wakeNames lowercase wake names; a name may have several words
     */
    fun evaluate(words: List<Word>, wakeNames: Collection<String>): Decision {
        if (words.isEmpty()) return Decision(false, null, "no recognised words")
        val phrase = words.joinToString(" ") { it.text }
        val avg = words.sumOf { it.conf } / words.size
        var lastReason = "'$phrase' does not contain a wake name"

        for (name in wakeNames) {
            val tokens = name.split(' ').filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val at = indexOfSequence(words, tokens)
            if (at < 0) continue

            val nameConf = (0 until tokens.size).minOf { words[at + it].conf }
            if (nameConf < NAME_MIN_CONFIDENCE) {
                lastReason = "'$name' word confidence too low ($nameConf < $NAME_MIN_CONFIDENCE)"
                continue
            }
            val required = if (words.size == tokens.size) SINGLE_WORD_MIN_AVG_CONFIDENCE else PHRASE_MIN_AVG_CONFIDENCE
            if (avg < required) {
                lastReason = "wake phrase '$phrase' average confidence too low ($avg < $required)"
                continue
            }
            return Decision(true, name, "matched '$name' in '$phrase'")
        }
        return Decision(false, null, lastReason)
    }

    private fun indexOfSequence(words: List<Word>, tokens: List<String>): Int {
        if (tokens.size > words.size) return -1
        for (start in 0..(words.size - tokens.size)) {
            var ok = true
            for (k in tokens.indices) {
                if (words[start + k].text != tokens[k]) { ok = false; break }
            }
            if (ok) return start
        }
        return -1
    }
}
