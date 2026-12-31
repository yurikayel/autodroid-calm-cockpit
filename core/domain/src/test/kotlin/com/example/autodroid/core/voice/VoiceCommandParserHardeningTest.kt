package com.example.autodroid.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class VoiceCommandParserHardeningTest {

    private val controlOrFormat = Regex("""[\p{Cc}\p{Cf}]""")

    @Test
    fun `handles mixed casing and decomposed PT-BR accents as NFC`() {
        val decomposed = "PREVISA\u0303O DO TEMPO EM SA\u0303O PAULO"
        assertEquals(VoiceAction.WEATHER("SÃO PAULO"), VoiceCommandParser.parse(decomposed))
        assertEquals(VoiceAction.NAVIGATE("cAmPiNaS"), VoiceCommandParser.parse("nAvEgAr AtÉ cAmPiNaS"))
        assertEquals(VoiceAction.WEATHER("sÃo JoSé"), VoiceCommandParser.parse("wEaThEr In sÃo JoSé"))
        assertEquals(VoiceAction.FUEL, VoiceCommandParser.parse("HoW iS tHe FuEl?"))
        assertEquals(VoiceAction.WEATHER(""), VoiceCommandParser.parse("CoMo EsTá O tEmPo"))
    }

    @Test
    fun `normalizes unicode whitespace, tabs, and surrounding punctuation`() {
        assertEquals(
            VoiceAction.NAVIGATE("São Paulo"),
            VoiceCommandParser.parse("  navigate\t\u00a0to\u2028«São Paulo»?!\u2029 ")
        )
        assertEquals(
            VoiceAction.NAVIGATE_HOME,
            VoiceCommandParser.parse("  navegar\u00a0até\tcasa ,  por favor! ")
        )
        assertEquals(
            VoiceAction.WEATHER("Campinas"),
            VoiceCommandParser.parse("weather   in   Campinas, please!")
        )
    }

    @Test
    fun `rejects empty, blank, punctuation, emoji, and non-matching scripts`() {
        val inputs = listOf("", "   ", "\t\r\n", "\u00a0\u2028", "?!...", "🚀🔥", "---", "こんにちは")
        inputs.forEach { input ->
            assertEquals("Expected UNKNOWN for \"$input\"", VoiceAction.UNKNOWN, VoiceCommandParser.parse(input))
        }
    }

    @Test
    fun `enforces max command length boundary safely`() {
        val prefix = "navigate to "
        val exactMaxDest = "a".repeat(VoiceCommandParser.MAX_COMMAND_LENGTH - prefix.length)
        assertEquals(
            VoiceAction.NAVIGATE(exactMaxDest),
            VoiceCommandParser.parse(prefix + exactMaxDest)
        )
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse(prefix + exactMaxDest + "a"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("a".repeat(10_000)))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navigate to " + "Campinas ".repeat(1_000)))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse(" !".repeat(5_000)))
    }

    @Test
    fun `strips bidi overrides and replaces control chars without truncation`() {
        assertEquals(
            VoiceAction.NAVIGATE("Campinas"),
            VoiceCommandParser.parse("navigate to \u202eCampinas\u202c\u0000\u0007")
        )
        assertEquals(
            VoiceAction.NAVIGATE("São Paulo"),
            VoiceCommandParser.parse("navigate to São\r\nPaulo\u200b")
        )
        assertEquals(
            VoiceAction.WEATHER("São José"),
            VoiceCommandParser.parse("weather in São\nJosé\u200f")
        )
        assertEquals(
            VoiceAction.NAVIGATE_HOME,
            VoiceCommandParser.parse("navegar para casa\r\n\u202e\u0000")
        )
    }

    @Test
    fun `control and invisible-only arguments fail safely`() {
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navigate to \u0000\u202e\u200b\ufeff"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navigate to \r\n\t\u0007"))
        assertEquals(VoiceAction.WEATHER(""), VoiceCommandParser.parse("weather in \u0000\u0007\u202e"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("fu\u0000el"))
    }

    @Test
    fun `filler-only and combining-mark-only captures do not become arguments`() {
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navigate to please"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navegar para por favor"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navegar para pfv"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navigate to , , please!"))
        assertEquals(VoiceAction.WEATHER(""), VoiceCommandParser.parse("weather in please"))
        assertEquals(VoiceAction.WEATHER(""), VoiceCommandParser.parse("previsão em por favor"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("navigate to \u0301"))
        assertEquals(VoiceAction.WEATHER(""), VoiceCommandParser.parse("weather in \u0301"))
    }

    @Test
    fun `collapses whitespace before quanto tempo lookbehind`() {
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("quanto  tempo em viagem"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("quanto\r\ntempo em viagem"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("QUANTO\tTEMPO EM VIAGEM"))
        assertEquals(VoiceAction.UNKNOWN, VoiceCommandParser.parse("quanto tempo para chegar em Campinas"))
    }

    @Test
    fun `preserves numeric destinations and emits no control or format chars`() {
        assertEquals(VoiceAction.NAVIGATE("123 Main St"), VoiceCommandParser.parse("navigate to 123 Main St"))
        assertEquals(VoiceAction.NAVIGATE("casa branca"), VoiceCommandParser.parse("ir para casa branca"))

        val adversarial = listOf(
            "navigate to \u202eEvil\u0000\n\r\tName\u2066",
            "weather in \u200b\u0000Rio\u0007\r\nJaneiro\u202e",
            "previsão em \ufeff\u202dCuritiba\u202c\u0000",
            "navigate to \u0000\u0001\u0002",
        )
        adversarial.forEach { input ->
            val action = VoiceCommandParser.parse(input)
            val arg = when (action) {
                is VoiceAction.NAVIGATE -> action.destination
                is VoiceAction.WEATHER -> action.city
                else -> ""
            }
            assertFalse("Control or format char leaked in $action", controlOrFormat.containsMatchIn(arg))
        }
    }
}
