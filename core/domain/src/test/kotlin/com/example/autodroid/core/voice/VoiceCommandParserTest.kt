package com.example.autodroid.core.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandParserTest {

    private val cases: List<Pair<String, VoiceAction>> = listOf(
        // fuel
        "how is the fuel level" to VoiceAction.FUEL,
        "Fuel?" to VoiceAction.FUEL,
        "How is the fuel?" to VoiceAction.FUEL,
        "qual o nível de combustível?" to VoiceAction.FUEL,
        "nivel de combustivel" to VoiceAction.FUEL,
        // navigate home
        "navigate home please" to VoiceAction.NAVIGATE_HOME,
        "Navigate home." to VoiceAction.NAVIGATE_HOME,
        "take me home" to VoiceAction.NAVIGATE_HOME,
        "navigate to my home" to VoiceAction.NAVIGATE_HOME,
        "navegar para casa" to VoiceAction.NAVIGATE_HOME,
        "Me leve para casa!" to VoiceAction.NAVIGATE_HOME,
        "ir pra casa" to VoiceAction.NAVIGATE_HOME,
        // navigate to destination
        "navigate to Campinas" to VoiceAction.NAVIGATE("Campinas"),
        "Navigate to Campinas?" to VoiceAction.NAVIGATE("Campinas"),
        "take me to the airport, please" to VoiceAction.NAVIGATE("the airport"),
        "navegar para São Paulo." to VoiceAction.NAVIGATE("São Paulo"),
        "navegar para Ribeirão Preto por favor" to VoiceAction.NAVIGATE("Ribeirão Preto"),
        "ir para Belo Horizonte" to VoiceAction.NAVIGATE("Belo Horizonte"),
        // weather with city
        "weather in Campinas" to VoiceAction.WEATHER("Campinas"),
        "What's the weather in Campinas?" to VoiceAction.WEATHER("Campinas"),
        "weather in São Paulo!" to VoiceAction.WEATHER("São Paulo"),
        "previsão em Campinas" to VoiceAction.WEATHER("Campinas"),
        "previsao em Campinas" to VoiceAction.WEATHER("Campinas"),
        "previsão do tempo em Curitiba." to VoiceAction.WEATHER("Curitiba"),
        "tempo em Santos?" to VoiceAction.WEATHER("Santos"),
        "clima em Recife" to VoiceAction.WEATHER("Recife"),
        // generic weather
        "what is the weather" to VoiceAction.WEATHER(""),
        "weather?" to VoiceAction.WEATHER(""),
        "previsão" to VoiceAction.WEATHER(""),
        "previsao" to VoiceAction.WEATHER(""),
        "como está o tempo" to VoiceAction.WEATHER(""),
        "weather in?" to VoiceAction.WEATHER(""),
        // weather along route
        "show me weather on the way" to VoiceAction.WEATHER_ALONG_ROUTE,
        "Weather on the way!" to VoiceAction.WEATHER_ALONG_ROUTE,
        "clima no caminho" to VoiceAction.WEATHER_ALONG_ROUTE,
        "Clima no caminho?" to VoiceAction.WEATHER_ALONG_ROUTE,
        "previsão do tempo na rota" to VoiceAction.WEATHER_ALONG_ROUTE,
        // unknown / false positives
        "sing a song" to VoiceAction.UNKNOWN,
        "" to VoiceAction.UNKNOWN,
        "   ?!  " to VoiceAction.UNKNOWN,
        "I want to refuel" to VoiceAction.UNKNOWN,
        "the car was navigated well" to VoiceAction.UNKNOWN,
        "what time is it in Campinas" to VoiceAction.UNKNOWN,
        "weatherproof jacket" to VoiceAction.UNKNOWN,
        "navigate" to VoiceAction.UNKNOWN,
        "homework help" to VoiceAction.UNKNOWN,
        "casamento" to VoiceAction.UNKNOWN,
        "navigate to Home Depot" to VoiceAction.NAVIGATE("Home Depot"),
        "ir para Casa Branca" to VoiceAction.NAVIGATE("Casa Branca"),
        "navigate home, please!" to VoiceAction.NAVIGATE_HOME,
        "quanto tempo para chegar" to VoiceAction.UNKNOWN,
        "quanto tempo de viagem" to VoiceAction.UNKNOWN,
        "quanto tempo em viagem" to VoiceAction.UNKNOWN,
        "go to Santos" to VoiceAction.NAVIGATE("Santos"),
        "vamos para Santos" to VoiceAction.NAVIGATE("Santos"),
        "NAVEGAR ATÉ CAMPINAS" to VoiceAction.NAVIGATE("CAMPINAS"),
    )

    @Test
    fun `table of phrases maps to expected actions`() {
        val failures = cases.mapNotNull { (phrase, expected) ->
            val actual = VoiceCommandParser.parse(phrase)
            if (actual == expected) null else "\"$phrase\": expected $expected but was $actual"
        }
        assertEquals("Mismatches:\n" + failures.joinToString("\n"), emptyList<String>(), failures)
    }

    @Test
    fun `table has at least 25 phrases`() {
        assert(cases.size >= 25)
    }

    @Test
    fun `city keeps casing and accents without trailing punctuation`() {
        assertEquals(VoiceAction.WEATHER("São José"), VoiceCommandParser.parse("weather in São José?!"))
    }

    @Test
    fun `decomposed accents are handled`() {
        val decomposed = "previsa\u0303o em Campinas" // a + combining tilde
        assertEquals(VoiceAction.WEATHER("Campinas"), VoiceCommandParser.parse(decomposed))
    }
}
