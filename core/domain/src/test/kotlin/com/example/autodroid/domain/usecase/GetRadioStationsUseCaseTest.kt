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

    @Test
    fun `preserves relative order for duplicate names and handles single station`() = runTest {
        val first = station("b", "Metro")
        val second = station("a", "Metro")
        val dupUseCase = GetRadioStationsUseCase(FakeRadioRepository(Result.success(listOf(first, second))))

        val dupResult = dupUseCase().getOrThrow()
        assertEquals(listOf("b", "a"), dupResult.map { it.id })

        val single = station("solo", "Solo FM")
        val singleUseCase = GetRadioStationsUseCase(FakeRadioRepository(Result.success(listOf(single))))
        assertEquals(listOf(single), singleUseCase().getOrThrow())
    }

    @Test
    fun `does not mutate station list returned by repository`() = runTest {
        val original = listOf(station("2", "Zulu"), station("1", "Alpha"))
        val useCase = GetRadioStationsUseCase(FakeRadioRepository(Result.success(original)))

        val sorted = useCase().getOrThrow()

        assertEquals(listOf("Zulu", "Alpha"), original.map { it.name })
        assertEquals(listOf("Alpha", "Zulu"), sorted.map { it.name })
    }

    @Test
    fun `recovers cleanly after repository failure on subsequent call`() = runTest {
        val failure = IllegalStateException("temporary outage")
        val responses = ArrayDeque<Result<List<RadioStation>>>(
            listOf(
                Result.failure(failure),
                Result.success(emptyList()),
                Result.success(listOf(station("2", "Beta"), station("1", "Alpha")))
            )
        )
        val repo = object : RadioRepository {
            override suspend fun getStations(): Result<List<RadioStation>> = responses.removeFirst()
            override suspend fun getStation(id: String): Result<RadioStation?> = Result.success(null)
        }
        val useCase = GetRadioStationsUseCase(repo)

        assertSame(failure, useCase().exceptionOrNull())
        assertEquals(emptyList<RadioStation>(), useCase().getOrThrow())
        assertEquals(listOf("Alpha", "Beta"), useCase().getOrThrow().map { it.name })
    }
}
