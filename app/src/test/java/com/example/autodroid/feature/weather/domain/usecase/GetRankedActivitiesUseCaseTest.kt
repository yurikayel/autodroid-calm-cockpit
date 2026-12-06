package com.example.autodroid.feature.weather.domain.usecase

import com.example.autodroid.feature.weather.domain.model.ActivityContext
import com.example.autodroid.feature.weather.domain.model.DailyForecast
import com.example.autodroid.feature.weather.domain.model.Location
import com.example.autodroid.feature.weather.domain.model.RankedActivity
import com.example.autodroid.feature.weather.domain.model.ReasonKey
import com.example.autodroid.feature.weather.domain.model.RecommendedActivity
import com.example.autodroid.feature.weather.domain.model.WeatherForecast
import com.example.autodroid.feature.weather.domain.usecase.scorer.ActivityScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GetRankedActivitiesUseCaseTest {

    private class Fake(
        override val activityType: RecommendedActivity,
        private val value: Int,
        private val applicable: Boolean = true
    ) : ActivityScorer {
        override fun isApplicable(context: ActivityContext) = applicable
        override fun score(context: ActivityContext) =
            RankedActivity(activityType, value, ReasonKey.OUTDOOR_MILD)
    }

    private val loc = Location(1, "X", 0.0, 0.0, "C", null)
    private val day = DailyForecast("2026-01-01", 0, 20.0, 10.0, 0.0, 0.0, 5.0)
    private val forecast = WeatherForecast(loc, listOf(day))

    @Test
    fun `sorts descending and drops inapplicable scorers`() {
        val uc = GetRankedActivitiesUseCase(
            setOf(
                Fake(RecommendedActivity.INDOOR_SIGHTSEEING, 30),
                Fake(RecommendedActivity.SURFING, 99, applicable = false),
                Fake(RecommendedActivity.OUTDOOR_SIGHTSEEING, 80)
            )
        )
        assertEquals(
            listOf(RecommendedActivity.OUTDOOR_SIGHTSEEING, RecommendedActivity.INDOOR_SIGHTSEEING),
            uc(forecast).map { it.activity }
        )
    }

    @Test
    fun `ties break deterministically regardless of set order`() {
        val a = Fake(RecommendedActivity.OUTDOOR_SIGHTSEEING, 50)
        val b = Fake(RecommendedActivity.SKIING, 50)
        val c = Fake(RecommendedActivity.INDOOR_SIGHTSEEING, 50)
        val one = GetRankedActivitiesUseCase(linkedSetOf(a, b, c))(forecast).map { it.activity }
        val two = GetRankedActivitiesUseCase(linkedSetOf(c, b, a))(forecast).map { it.activity }
        assertEquals(one, two)
        assertEquals(RecommendedActivity.SKIING, one.first())
    }

    @Test
    fun `missing day yields empty list`() {
        val uc = GetRankedActivitiesUseCase(setOf(Fake(RecommendedActivity.SKIING, 1)))
        assertTrue(uc(forecast, dayIndex = 3).isEmpty())
    }
}
