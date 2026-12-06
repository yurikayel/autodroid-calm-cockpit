package com.example.autodroid.feature.weather.data.remote

import com.example.autodroid.feature.weather.data.remote.dto.ForecastResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ForecastResponseTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    @Test fun toleratesNullEntries() {
        val r = json.decodeFromString<ForecastResponse>(
            """{"latitude":1.0,"longitude":2.0,"timezone":"UTC","daily":{
            "time":["2026-01-01","2026-01-02"],"weathercode":[3,null],
            "temperature_2m_max":[10.5,null],"temperature_2m_min":[null,1.0],
            "precipitation_sum":[0.0,null],"snowfall_sum":[null,null],"windspeed_10m_max":[5.0,6.0]}}"""
        )
        assertNull(r.daily.temperature2mMax[1])
        assertNull(r.daily.weatherCode[1])
        assertEquals(10.5, r.daily.temperature2mMax[0]!!, 0.0)
    }

    @Test fun toleratesMissingFields() {
        val r = json.decodeFromString<ForecastResponse>(
            """{"latitude":1.0,"longitude":2.0,"timezone":"UTC","daily":{"time":["2026-01-01"]}}"""
        )
        assertEquals(1, r.daily.time.size)
        assertEquals(emptyList<Double?>(), r.daily.snowfallSum)
        val noDaily = json.decodeFromString<ForecastResponse>("""{"latitude":1.0,"longitude":2.0,"timezone":"UTC"}""")
        assertEquals(emptyList<String>(), noDaily.daily.time)
    }
}
