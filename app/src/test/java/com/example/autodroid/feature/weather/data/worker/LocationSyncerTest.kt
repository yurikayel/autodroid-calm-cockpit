package com.example.autodroid.feature.weather.data.worker

import androidx.work.ListenableWorker
import com.example.autodroid.feature.weather.data.fake.FakeWeatherDao
import com.example.autodroid.feature.weather.data.fake.locationEntity
import com.example.autodroid.feature.weather.domain.model.AppError
import com.example.autodroid.feature.weather.domain.model.Result
import com.example.autodroid.feature.weather.domain.repository.WeatherRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LocationSyncerTest {

    private lateinit var dao: FakeWeatherDao
    private lateinit var repository: WeatherRepository
    private lateinit var syncer: LocationSyncer

    @Before
    fun setup() {
        dao = FakeWeatherDao()
        repository = mockk()
        coEvery { repository.refreshForecast(any(), any()) } returns Result.Success(Unit)
        syncer = LocationSyncer(repository, dao)
    }

    @Test
    fun `empty cache is a success`() = runTest {
        assertEquals(LocationSyncer.Outcome.SUCCESS, syncer.syncAllLocations())
    }

    @Test
    fun `all refreshed is a success`() = runTest {
        repeat(4) { dao.insertLocation(locationEntity(id = it + 1L, lastViewedAt = 1L)) }

        assertEquals(LocationSyncer.Outcome.SUCCESS, syncer.syncAllLocations())
        coVerify(exactly = 4) { repository.refreshForecast(any(), any()) }
    }

    @Test
    fun `one failing city does not stop the others`() = runTest {
        repeat(5) { dao.insertLocation(locationEntity(id = it + 1L, lastViewedAt = 1L)) }
        coEvery { repository.refreshForecast(match { it.id == 2L }, any()) } returns
            Result.Error(AppError.ApiError.NotFound)

        syncer.syncAllLocations()

        coVerify(exactly = 5) { repository.refreshForecast(any(), any()) }
    }

    @Test
    fun `only permanent errors do not ask for a retry`() = runTest {
        dao.insertLocation(locationEntity(id = 1L, lastViewedAt = 1L))
        dao.insertLocation(locationEntity(id = 2L, lastViewedAt = 1L))
        coEvery { repository.refreshForecast(match { it.id == 1L }, any()) } returns
            Result.Error(AppError.ApiError.NotFound)
        coEvery { repository.refreshForecast(match { it.id == 2L }, any()) } returns
            Result.Error(AppError.NetworkError.ServerError(403))

        assertEquals(LocationSyncer.Outcome.PERMANENT_FAILURE, syncer.syncAllLocations())
    }

    @Test
    fun `any transient error asks for a retry`() = runTest {
        dao.insertLocation(locationEntity(id = 1L, lastViewedAt = 1L))
        dao.insertLocation(locationEntity(id = 2L, lastViewedAt = 1L))
        coEvery { repository.refreshForecast(match { it.id == 1L }, any()) } returns
            Result.Error(AppError.ApiError.NotFound)
        coEvery { repository.refreshForecast(match { it.id == 2L }, any()) } returns
            Result.Error(AppError.NetworkError.Timeout)

        assertEquals(LocationSyncer.Outcome.RETRY, syncer.syncAllLocations())
    }

    @Test
    fun `unviewed prefetch rows are capped per run`() = runTest {
        dao.insertLocation(locationEntity(id = 1L, lastViewedAt = 1L))
        repeat(30) { dao.insertLocation(locationEntity(id = 100L + it, lastUpdated = it.toLong())) }

        syncer.syncAllLocations()

        // 1 viewed + MAX_UNVIEWED_SYNC (16) oldest unviewed.
        coVerify(exactly = 17) { repository.refreshForecast(any(), any()) }
    }

    @Test
    fun `worker result caps retries and never retries permanent failures`() {
        assertTrue(SyncWorker.resultFor(LocationSyncer.Outcome.SUCCESS, 0) is ListenableWorker.Result.Success)
        assertTrue(SyncWorker.resultFor(LocationSyncer.Outcome.PERMANENT_FAILURE, 0) is ListenableWorker.Result.Failure)
        assertTrue(SyncWorker.resultFor(LocationSyncer.Outcome.RETRY, 0) is ListenableWorker.Result.Retry)
        assertTrue(
            SyncWorker.resultFor(LocationSyncer.Outcome.RETRY, SyncWorker.MAX_RUN_ATTEMPTS - 2) is ListenableWorker.Result.Retry
        )
        assertTrue(
            SyncWorker.resultFor(LocationSyncer.Outcome.RETRY, SyncWorker.MAX_RUN_ATTEMPTS - 1) is ListenableWorker.Result.Failure
        )
    }
}
