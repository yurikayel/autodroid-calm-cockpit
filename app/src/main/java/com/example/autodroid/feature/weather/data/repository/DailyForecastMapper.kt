package com.example.autodroid.feature.weather.data.repository

import com.example.autodroid.feature.weather.data.remote.dto.DailyForecastDto
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import java.io.IOException

/**
 * Maps the column-oriented Open-Meteo daily arrays to [DailyForecast] rows.
 *
 * Consumers read days **by position** (index 0 = today, `getOrNull(dayIndex)`, `firstOrNull()`),
 * so the result must stay aligned with the response's dates:
 *
 * - **Core fields** — date, weather code, max/min temperature — are required. `weatherCode 0`
 *   means "clear sky" and `0 °C` is a plausible reading, so they are never defaulted. The result
 *   is the contiguous prefix of days whose core is complete: a gap ends the list instead of being
 *   skipped, so a later day can never slide into an earlier day's slot.
 * - **Secondary fields** — precipitation, snowfall, wind — are optional. A missing value (short
 *   or all-null column) does not drop the day. The domain model still declares them non-null, so
 *   they fall back to [MISSING_SECONDARY_VALUE]; wave height is already nullable and stays `null`.
 *
 * If day 0 has no complete core, nothing aligned can be returned and
 * [IncompleteForecastException] is thrown: the caller keeps the previous cache and, because it
 * is an [IOException], the sync treats it as transient and retries.
 */
internal object DailyForecastMapper {

    /**
     * Stand-in for a missing precipitation / snowfall / wind value, because
     * [DailyForecast.precipitationSum], [DailyForecast.snowfallSum] and
     * [DailyForecast.maxWindSpeed] are non-null in the domain and NOT NULL in Room. It reads as
     * "none reported". Follow-up for the domain owner: make these fields nullable so
     * scorers can tell "unknown" from "none".
     */
    const val MISSING_SECONDARY_VALUE = 0.0

    fun map(daily: DailyForecastDto, waveByDate: Map<String, Double?>?): List<DailyForecast> = map(
        time = daily.time,
        weatherCode = daily.weatherCode,
        maxTemp = daily.temperature2mMax,
        minTemp = daily.temperature2mMin,
        precipitationSum = daily.precipitationSum,
        snowfallSum = daily.snowfallSum,
        maxWindSpeed = daily.windSpeed10mMax,
        waveByDate = waveByDate
    )

    /** Nullable-element overload: also accepts the `List<Double?>` DTOs from the remote layer. */
    @Suppress("LongParameterList")
    fun map(
        time: List<String?>,
        weatherCode: List<Int?>,
        maxTemp: List<Double?>,
        minTemp: List<Double?>,
        precipitationSum: List<Double?>,
        snowfallSum: List<Double?>,
        maxWindSpeed: List<Double?>,
        waveByDate: Map<String, Double?>?
    ): List<DailyForecast> {
        val days = ArrayList<DailyForecast>(time.size)
        for (i in time.indices) {
            val date = time[i]?.takeIf { it.isNotBlank() } ?: break
            val code = weatherCode.getOrNull(i) ?: break
            val max = maxTemp.getOrNull(i) ?: break
            val min = minTemp.getOrNull(i) ?: break
            days += DailyForecast(
                date = date,
                weatherCode = code,
                maxTemp = max,
                minTemp = min,
                precipitationSum = precipitationSum.getOrNull(i) ?: MISSING_SECONDARY_VALUE,
                snowfallSum = snowfallSum.getOrNull(i) ?: MISSING_SECONDARY_VALUE,
                maxWindSpeed = maxWindSpeed.getOrNull(i) ?: MISSING_SECONDARY_VALUE,
                waveHeightMax = waveByDate?.get(date)
            )
        }
        if (days.isEmpty()) throw IncompleteForecastException(time.size)
        return days
    }
}

/**
 * Open-Meteo answered, but day 0 lacked a core field. Extends [IOException] so it maps to the
 * transient `AppError.NetworkError.Unknown`: a bad upstream payload is retried on the next run
 * instead of permanently stopping refreshes for the city.
 */
internal class IncompleteForecastException(dayCount: Int) :
    IOException("Forecast response had no aligned complete day out of $dayCount")
