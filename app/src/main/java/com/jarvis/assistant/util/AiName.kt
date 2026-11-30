package com.jarvis.assistant.util

import java.text.Normalizer
import java.util.Locale

/**
 * The user-chosen name of the ASSISTANT ("AI Name"). It is completely separate from the user's own
 * Profile Name (AppPreferences.userName) and from the Developer name (DeveloperInfo).
 *
 * The stored value is one string, e.g. "Rumuk" or "রুমুক, Rumuk". The FIRST comma-separated part is
 * the name the assistant uses for itself; every part (transliterated to Latin letters where
 * possible) is used as a wake name for the offline English wake-word engine.
 *
 * Pure Kotlin/JVM on purpose, so it can be unit-tested without Android.
 */
object AiName {
    const val DEFAULT_NAME = "Jarvis"
    const val MAX_LENGTH = 40
    private const val MAX_SEGMENTS = 4
    private const val MAX_WORDS_PER_NAME = 3

    private val WAKE_PREFIXES = listOf("", "hey ", "hi ", "hello ", "ok ", "okay ", "wake up ", "sun ", "suno ")

    data class Parsed(
        /** Name the assistant uses for itself and shows in the UI. */
        val displayName: String,
        /** Latin, lowercase names the offline wake-word engine can be asked to listen for. May be empty. */
        val spokenNames: List<String>,
        /** Original spellings plus Latin forms, for stripping the name from a transcript. */
        val matchNames: List<String>,
        /** False when blank or equal to the built-in default name. */
        val isCustom: Boolean
    )

    /** Keeps letters (any script), combining marks, digits, spaces, apostrophe, hyphen and comma. */
    fun sanitize(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val kept = raw.replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s'\\-,]"), " ")
        return kept.replace(Regex("\\s+"), " ").trim().take(MAX_LENGTH).trim().trim(',').trim()
    }

    fun parse(raw: String?): Parsed {
        val clean = sanitize(raw)
        val segments = clean.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_SEGMENTS)
        if (segments.isEmpty()) {
            val d = DEFAULT_NAME.lowercase(Locale.ROOT)
            return Parsed(DEFAULT_NAME, listOf(d), listOf(d), false)
        }
        val display = segments.first()
        val spoken = segments.map { toLatin(it) }.filter { isUsableWakeName(it) }.distinct()
        val match = (segments + spoken).distinct()
        return Parsed(display, spoken, match, !display.equals(DEFAULT_NAME, ignoreCase = true))
    }

    private fun isUsableWakeName(latin: String): Boolean {
        if (latin.length < 2) return false
        return latin.split(' ').size <= MAX_WORDS_PER_NAME
    }

    fun wakePhrases(spokenName: String): List<String> =
        WAKE_PREFIXES.map { it + spokenName } + "$spokenName $spokenName"

    /** Vosk grammar: JSON array of phrases ending with "[unk]". Names are a-z/space/apostrophe only. */
    fun grammarJson(spokenNames: Collection<String>): String {
        val phrases = spokenNames.flatMap { wakePhrases(it) }.distinct() + "[unk]"
        return phrases.joinToString(prefix = "[", postfix = "]", separator = ", ") { "\"$it\"" }
    }

    /** Removes a leading "[hey|hi|ok...] <name>[,]" so command parsers see only the command. */
    fun stripLeadingWakeName(text: String, matchNames: List<String>): String {
        if (text.isBlank() || matchNames.isEmpty()) return text
        val alternatives = matchNames
            .filter { it.isNotBlank() }
            .sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it) }
        if (alternatives.isEmpty()) return text
        val rx = Regex("(?i)^\\s*((hey|hi|hello|ok|okay|wake up|sun|suno)\\s+)?($alternatives)(?=[\\s,.!?]|$)[,\\s]*")
        return rx.replaceFirst(text, "")
    }

    // ------------------------------------------------------------------
    // Latin conversion (best effort)
    // ------------------------------------------------------------------

    /** Lowercase a-z / space / apostrophe approximation of [text]; Bengali script is transliterated. */
    fun toLatin(text: String): String {
        val stage = Normalizer.normalize(transliterateBengali(text), Normalizer.Form.NFD)
        val sb = StringBuilder()
        for (ch in stage) {
            when {
                ch in 'a'..'z' -> sb.append(ch)
                ch in 'A'..'Z' -> sb.append(Character.toLowerCase(ch))
                ch == '\'' -> sb.append(ch)
                ch == ' ' || ch == '-' -> sb.append(' ')
                else -> Unit // digits, combining marks and unsupported scripts are dropped
            }
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private val BN_INDEPENDENT_VOWELS = mapOf(
        '\u0985' to "o", '\u0986' to "a", '\u0987' to "i", '\u0988' to "i", '\u0989' to "u",
        '\u098A' to "u", '\u098B' to "ri", '\u098F' to "e", '\u0990' to "oi", '\u0993' to "o", '\u0994' to "ou"
    )

    private val BN_CONSONANTS = mapOf(
        '\u0995' to "k", '\u0996' to "kh", '\u0997' to "g", '\u0998' to "gh", '\u0999' to "ng",
        '\u099A' to "ch", '\u099B' to "ch", '\u099C' to "j", '\u099D' to "jh", '\u099E' to "n",
        '\u099F' to "t", '\u09A0' to "th", '\u09A1' to "d", '\u09A2' to "dh", '\u09A3' to "n",
        '\u09A4' to "t", '\u09A5' to "th", '\u09A6' to "d", '\u09A7' to "dh", '\u09A8' to "n",
        '\u09AA' to "p", '\u09AB' to "f", '\u09AC' to "b", '\u09AD' to "bh", '\u09AE' to "m",
        '\u09AF' to "j", '\u09B0' to "r", '\u09B2' to "l", '\u09B6' to "sh", '\u09B7' to "sh",
        '\u09B8' to "s", '\u09B9' to "h", '\u09CE' to "t"
    )

    private val BN_VOWEL_SIGNS = mapOf(
        '\u09BE' to "a", '\u09BF' to "i", '\u09C0' to "i", '\u09C1' to "u", '\u09C2' to "u",
        '\u09C3' to "ri", '\u09C7' to "e", '\u09C8' to "oi"
    )

    private const val NUKTA = '\u09BC'
    private const val VIRAMA = '\u09CD'
    private const val ANUSVARA = '\u0982'
    private const val VISARGA = '\u0983'
    private const val CHANDRABINDU = '\u0981'
    private const val SIGN_E = '\u09C7'
    private const val SIGN_AA = '\u09BE'
    private const val AU_LENGTH_MARK = '\u09D7'

    /**
     * Rule-based Bengali to Latin. The inherent vowel ("o") is added between consonants and dropped
     * at the end of a word, so "কমল" gives "komol" and "রুমুক" gives "rumuk". Non-Bengali characters
     * pass through unchanged. This is an approximation of how a name is usually written in English.
     */
    internal fun transliterateBengali(input: String): String {
        val s = Normalizer.normalize(input, Normalizer.Form.NFD)
        val out = StringBuilder()
        var pendingInherent = false // last emitted a consonant that has no vowel sign yet
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val next = if (i + 1 < s.length) s[i + 1] else '\u0000'
            val consonant = BN_CONSONANTS[c]
            when {
                consonant != null -> {
                    if (pendingInherent) out.append('o')
                    if (next == NUKTA) {
                        when (c) {
                            '\u09A1' -> out.append("r")
                            '\u09A2' -> out.append("rh")
                            '\u09AF' -> out.append("y")
                            else -> out.append(consonant)
                        }
                        i++
                    } else {
                        out.append(consonant)
                    }
                    pendingInherent = true
                }
                BN_INDEPENDENT_VOWELS.containsKey(c) -> {
                    if (pendingInherent) out.append('o')
                    out.append(BN_INDEPENDENT_VOWELS.getValue(c))
                    pendingInherent = false
                }
                c == SIGN_E && next == SIGN_AA -> { out.append("o"); i++; pendingInherent = false }
                c == SIGN_E && next == AU_LENGTH_MARK -> { out.append("ou"); i++; pendingInherent = false }
                BN_VOWEL_SIGNS.containsKey(c) -> {
                    out.append(BN_VOWEL_SIGNS.getValue(c))
                    pendingInherent = false
                }
                c == VIRAMA -> pendingInherent = false
                c == ANUSVARA -> {
                    if (pendingInherent) out.append('o')
                    out.append("ng")
                    pendingInherent = false
                }
                c == VISARGA -> {
                    if (pendingInherent) out.append('o')
                    out.append('h')
                    pendingInherent = false
                }
                c == CHANDRABINDU || c == NUKTA -> Unit
                else -> {
                    // word boundary or non-Bengali character: a trailing inherent vowel is dropped
                    pendingInherent = false
                    out.append(c)
                }
            }
            i++
        }
        return out.toString()
    }
}
