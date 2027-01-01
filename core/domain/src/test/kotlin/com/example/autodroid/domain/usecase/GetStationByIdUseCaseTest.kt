package com.example.autodroid.domain.usecase

import com.example.autodroid.domain.model.RadioStation
import com.example.autodroid.domain.repository.RadioRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GetStationByIdUseCaseTest {

    private class FakeRadioRepository(
        private val stationsResult: Result<List<RadioStation>>
    ) : RadioRepository {
        var lastRequestedId: String? = null

        override suspend fun getStations(): Result<List<RadioStation>> = stationsResult

        override suspend fun getStation(id: String): Result<RadioStation?> {
            lastRequestedId = id
            return stationsResult.map { list -> list.find { it.id == id } }
        }
    }

    private val alpine = RadioStation("alpine", "Alpine Radio", "91.5 MHz", "Indie", "https://example.com/alpine")

    @Test
    fun `returns matching station and forwards requested id`() = runTest {
        val repo = FakeRadioRepository(Result.success(listOf(alpine)))
        val useCase = GetStationByIdUseCase(repo)

        val result = useCase("alpine")

        assertEquals("alpine", repo.lastRequestedId)
        assertEquals(Result.success(alpine), result)
    }

    @Test
    fun `returns success null when station does not exist`() = runTest {
        val repo = FakeRadioRepository(Result.success(listOf(alpine)))
        val useCase = GetStationByIdUseCase(repo)

        val result = useCase("missing")

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `propagates repository failure unchanged`() = runTest {
        val error = RuntimeException("catalog error")
        val useCase = GetStationByIdUseCase(FakeRadioRepository(Result.failure(error)))

        val result = useCase("alpine")

        assertTrue(result.isFailure)
        assertSame(error, result.exceptionOrNull())
    }

    @Test
    fun `forwards blank and whitespace ids and returns success null when absent`() = runTest {
        val repo = FakeRadioRepository(Result.success(listOf(alpine)))
        val useCase = GetStationByIdUseCase(repo)

        for (blankId in listOf("", "   ", "\t")) {
            val result = useCase(blankId)
            assertEquals(blankId, repo.lastRequestedId)
            assertTrue(result.isSuccess)
            assertNull(result.getOrNull())
        }
    }

    @Test
    fun `matches station id strictly without trimming whitespace`() = runTest {
        val repo = FakeRadioRepository(Result.success(listOf(alpine)))
        val useCase = GetStationByIdUseCase(repo)

        val result = useCase(" alpine ")

        assertEquals(" alpine ", repo.lastRequestedId)
        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `returns success null for unknown id when repository is empty`() = runTest {
        val repo = FakeRadioRepository(Result.success(emptyList()))
        val useCase = GetStationByIdUseCase(repo)

        val result = useCase("alpine")

        assertTrue(result.isSuccess)
        assertNull(result.getOrNull())
    }

    @Test
    fun `recovers cleanly on retry after repository failure`() = runTest {
        val failure = RuntimeException("transient failure")
        val responses = ArrayDeque<Result<RadioStation?>>(
            listOf(Result.failure(failure), Result.success(alpine))
        )
        val repo = object : RadioRepository {
            override suspend fun getStations(): Result<List<RadioStation>> = Result.success(listOf(alpine))
            override suspend fun getStation(id: String): Result<RadioStation?> = responses.removeFirst()
        }
        val useCase = GetStationByIdUseCase(repo)

        assertSame(failure, useCase("alpine").exceptionOrNull())
        assertEquals(Result.success(alpine), useCase("alpine"))
    }
}
