package com.example.autodroid.core.voice

import java.text.Normalizer

sealed class VoiceAction {
    data object FUEL : VoiceAction()
    data object NAVIGATE_HOME : VoiceAction()

    /** "navigate to X" / "navegar para X". [destination] keeps the user's casing and accents. */
    data class NAVIGATE(val destination: String) : VoiceAction()
    data class WEATHER(val city: String) : VoiceAction()
    data object WEATHER_ALONG_ROUTE : VoiceAction()
    data object UNKNOWN : VoiceAction()
}

/**
 * Parses raw voice transcript text (PT/EN) into a typed [VoiceAction].
 *
 * Keyword matching runs on a normalised copy (lowercase, accents removed, punctuation → spaces) using
 * `\b` word boundaries, so "refuel" does not match "fuel" and "navigated" does not match "navigate".
 * Captured names (city, destination) are taken from the original text so accents/casing survive, with
 * surrounding punctuation and politeness fillers trimmed.
 */
object VoiceCommandParser {

    private val OPTS = setOf(RegexOption.IGNORE_CASE) // Kotlin/JVM adds UNICODE_CASE, so "ATÉ" matches "até"

    private val ALONG_ROUTE = Regex(
        """\b(?:weather\s+(?:on\s+the\s+way|on\s+(?:the|my)\s+route|along\s+(?:the|my)\s+(?:route|way))|""" +
            """(?:clima|previsao(?:\s+do\s+tempo)?|tempo)\s+(?:no|pelo|na|ao\s+longo\s+d[ao])\s+(?:caminho|rota|trajeto))\b""",
        OPTS
    )

    private val NAVIGATE_HOME = Regex(
        """\b(?:navigate|navigation|go|drive|take\s+me|navegar|navegue|ir|vamos|me\s+leve|me\s+leva|levar\s+me)""" +
            """\s+(?:(?:to|para|pra|a|ate)\s+)?(?:(?:my|minha)\s+)?(?:home|casa)""" +
            """(?:\s+(?:please|por\s+favor|pfv))?$""",
        OPTS
    )

    // Applied to the accent-preserving text; "ate" also accepts "até".
    private val NAVIGATE_TO = Regex(
        """\b(?:navigate|navigation|go|drive|take\s+me|navegar|navegue|ir|vamos|me\s+leve|me\s+leva|levar\s+me)""" +
            """\s+(?:to|para|pra|at[eé])\s+(.+)""",
        OPTS
    )

    private val WEATHER_IN_EN = Regex("""\bweather\s+(?:in|for|at)\s+(.+)""", OPTS)
    private val WEATHER_EM_PT = Regex(
        // "tempo" only takes "em": "quanto tempo para chegar" / "tempo de viagem" are not weather.
        """\b(?:previs[ãa]o(?:\s+do\s+tempo)?\s+(?:em|de|para)|(?<!quanto\s)tempo\s+em|clima\s+(?:em|de|para))\s+(.+)""",
        OPTS
    )

    private val FUEL = Regex("""\b(?:fuel|combustivel|gasolina)\b""")
    private val WEATHER_GENERIC = Regex("""\b(?:weather|forecast|previsao|clima|como\s+esta\s+o\s+tempo)\b""")

    private val TRAILING_FILLER = Regex("""(?:^|\s+)(?:please|por\s+favor|pfv)$""", OPTS)
    private val EDGE_PUNCT = Regex("""^[\p{P}\p{S}\s]+|[\p{P}\p{S}\s]+$""")
    private val FORMAT_CHARS = Regex("""\p{Cf}+""")
    private val CONTROL_AND_SPACE = Regex("""[\p{Cc}\p{Z}]+""")

    internal const val MAX_COMMAND_LENGTH = 512

    fun parse(command: String): VoiceAction {
        if (command.isEmpty() || command.length > MAX_COMMAND_LENGTH) return VoiceAction.UNKNOWN
        val raw = sanitize(command)
        val norm = normalize(raw)
        if (norm.isEmpty()) return VoiceAction.UNKNOWN

        if (ALONG_ROUTE.containsMatchIn(norm)) return VoiceAction.WEATHER_ALONG_ROUTE
        if (NAVIGATE_HOME.containsMatchIn(norm)) return VoiceAction.NAVIGATE_HOME
        capture(NAVIGATE_TO, raw)?.let { return VoiceAction.NAVIGATE(it) }
        capture(WEATHER_IN_EN, raw)?.let { return VoiceAction.WEATHER(it) }
        capture(WEATHER_EM_PT, raw)?.let { return VoiceAction.WEATHER(it) }
        if (FUEL.containsMatchIn(norm)) return VoiceAction.FUEL
        if (WEATHER_GENERIC.containsMatchIn(norm)) return VoiceAction.WEATHER("")
        return VoiceAction.UNKNOWN
    }

    /** NFC-normalize, strip invisible/bidi format chars, and collapse control/whitespace to single spaces. */
    private fun sanitize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFC)
            .replace(FORMAT_CHARS, "")
            .replace(CONTROL_AND_SPACE, " ")
            .trim()

    /** Lowercase, strip accents, replace punctuation with single spaces. */
    internal fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")
            .lowercase()
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun capture(regex: Regex, raw: String): String? {
        val value = regex.find(raw)?.groupValues?.get(1) ?: return null
        val cleaned = value
            .replace(EDGE_PUNCT, "")
            .replace(TRAILING_FILLER, "")
            .replace(EDGE_PUNCT, "")
            .trim()
        return cleaned.takeIf { it.any(Char::isLetterOrDigit) }
    }
}
