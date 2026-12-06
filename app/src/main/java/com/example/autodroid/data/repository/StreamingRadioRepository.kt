package com.example.autodroid.data.repository

import com.example.autodroid.core.demo.DemoScenario
import com.example.autodroid.core.demo.DemoScenarioSource
import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.repository.RadioRepository
import java.io.IOException
import javax.inject.Inject

/**
 * Station directory backed by [RadioStationCatalog]. Release builds always see
 * [DemoScenario.NORMAL] because [DemoScenarioSource] is a no-op there.
 */
class StreamingRadioRepository @Inject constructor(
    private val demoScenarioSource: DemoScenarioSource
) : RadioRepository {

    override suspend fun getStations(): Result<List<RadioStation>> =
        when (demoScenarioSource.scenario.value) {
            DemoScenario.NORMAL -> Result.success(RadioStationCatalog.STATIONS)
            DemoScenario.EMPTY -> Result.success(emptyList())
            DemoScenario.ERROR -> Result.failure(IOException("Could not reach the station directory"))
        }

    override suspend fun getStation(id: String): Result<RadioStation?> =
        when (demoScenarioSource.scenario.value) {
            DemoScenario.ERROR -> Result.failure(IOException("Could not reach the station directory"))
            else -> Result.success(RadioStationCatalog.STATIONS.firstOrNull { it.id == id })
        }
}
