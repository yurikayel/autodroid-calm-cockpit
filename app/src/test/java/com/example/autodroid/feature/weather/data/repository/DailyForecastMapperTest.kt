package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.repository.DailyForecastMapper.MISSING_SECONDARY_VALUE
import com.example.autodroid.feature.weather.domain.model.AppError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DailyForecastMapperTest {

    private val dates = listOf("2026-12-06", "2026-12-07", "2026-12-08")

    @Suppress("LongParameterList")
    private fun map(
        time: List<String?> = dates,
        codes: List<Int?> = listOf(61, 3, 2),
        max: List<Double?> = listOf(18.0, 17.0, 16.0),
        min: List<Double?> = listOf(11.0, 10.0, 9.0),
        precip: List<Double?> = listOf(4.0, 1.0, 0.5),
        snow: List<Double?> = listOf(0.0, 0.0, 0.0),
        wind: List<Double?> = listOf(30.0, 20.0, 10.0),
        waves: Map<String, Double?>? = null
    ) = DailyForecastMapper.map(time, codes, max, min, precip, snow, wind, waves)

    @Test
    fun `secondary null on day 0 keeps the day and the date alignment`() {
        val days = map(precip = listOf(null, 1.0, 0.5), wind = listOf(null, 20.0, 10.0))

        assertEquals(dates, days.map { it.date })
        assertEquals(61, days[0].weatherCode)
        assertEquals(MISSING_SECONDARY_VALUE, days[0].precipitationSum, 0.0)
        assertEquals(MISSING_SECONDARY_VALUE, days[0].maxWindSpeed, 0.0)
        assertEquals(1.0, days[1].precipitationSum, 0.0)
        assertEquals("2026-12-07", days[1].date)
    }

    @Test
    fun `an all-null secondary column keeps every day`() {
        val days = map(snow = listOf(null, null, null), precip = emptyList())

        assertEquals(dates, days.map { it.date })
        assertEquals(listOf(18.0, 17.0, 16.0), days.map { it.maxTemp })
        days.forEach {
            assertEquals(MISSING_SECONDARY_VALUE, it.snowfallSum, 0.0)
            assertEquals(MISSING_SECONDARY_VALUE, it.precipitationSum, 0.0)
        }
    }

    @Test
    fun `wave height stays null when absent`() {
        val days = map(waves = mapOf("2026-12-07" to 1.4))

        assertNull(days[0].waveHeightMax)
        assertEquals(1.4, days[1].waveHeightMax!!, 0.0)
    }

    @Test
    fun `core null on day 0 never shifts tomorrow into today`() {
        val error = assertThrows(IncompleteForecastException::class.java) {
            map(codes = listOf(null, 3, 2))
        }

        assertEquals(AppError.NetworkError.Unknown(error), error.toAppError())
        assertEquals(true, error.toAppError().isTransient())
    }

    @Test
    fun `core gap mid-range keeps only the aligned prefix`() {
        val days = map(max = listOf(18.0, null, 16.0))

        assertEquals(listOf("2026-12-06"), days.map { it.date })
    }

    @Test
    fun `an all-null core column fails transiently instead of permanently`() {
        val error = assertThrows(IncompleteForecastException::class.java) {
            map(min = listOf(null, null, null))
        }

        assertEquals(true, error.toAppError().isTransient())
    }

    @Test
    fun `blank date ends the list`() {
        val days = map(time = listOf("2026-12-06", " ", "2026-12-08"))

        assertEquals(listOf("2026-12-06"), days.map { it.date })
    }
}
