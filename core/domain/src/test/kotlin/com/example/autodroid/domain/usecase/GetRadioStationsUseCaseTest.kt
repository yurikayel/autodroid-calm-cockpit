package com.example.autodroid.domain.usecase

import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.repository.RadioRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GetRadioStationsUseCaseTest {

    private class FakeRadioRepository(
        private val stationsResult: Result<List<RadioStation>>
    ) : RadioRepository {
        override suspend fun getStations(): Result<List<RadioStation>> = stationsResult
        override suspend fun getStation(id: String): Result<RadioStation?> =
            stationsResult.map { list -> list.find { it.id == id } }
    }

    private fun station(id: String, name: String) =
        RadioStation(id, name, "99.0 MHz", "News", "https://example.com/$id")

    @Test
    fun `returns stations sorted alphabetically by name`() = runTest {
        val unsorted = listOf(
            station("3", "Zenith FM"),
            station("1", "Alpine Radio"),
            station("2", "Metro Jazz")
        )
        val useCase = GetRadioStationsUseCase(FakeRadioRepository(Result.success(unsorted)))

        val result = useCase()

        assertTrue(result.isSuccess)
        assertEquals(
            listOf("Alpine Radio", "Metro Jazz", "Zenith FM"),
            result.getOrThrow().map { it.name }
        )
    }

    @Test
    fun `returns empty list when repository returns no stations`() = runTest {
        val useCase = GetRadioStationsUseCase(FakeRadioRepository(Result.success(emptyList())))

        val result = useCase()

        assertEquals(Result.success(emptyList<RadioStation>()), result)
    }

    @Test
    fun `propagates repository failure unchanged`() = runTest {
        val error = IllegalStateException("network unavailable")
        val useCase = GetRadioStationsUseCase(FakeRadioRepository(Result.failure(error)))

        val result = useCase()

        assertTrue(result.isFailure)
        assertSame(error, result.exceptionOrNull())
    }
}
