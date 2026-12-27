package com.example.autodroid.di

import com.example.autodroid.BuildConfig
import com.example.autodroid.data.repository.CarTelemetryRepository
import com.example.autodroid.data.repository.FakeTelemetryRepository
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import javax.inject.Provider

class TelemetryModuleTest {

    @Test
    fun `flag selects the telemetry source`() {
        assertEquals(TelemetrySource.CAR, TelemetryModule.selectSource(useCarTelemetry = true))
        assertEquals(TelemetrySource.FAKE, TelemetryModule.selectSource(useCarTelemetry = false))
    }

    @Test
    fun `debug build defaults to the fake and never creates the car repository`() {
        assertFalse("debug default must be the fake", BuildConfig.USE_CAR_TELEMETRY)
        val fake: FakeTelemetryRepository = mockk()
        val car = Provider<CarTelemetryRepository> { error("car repository must not be created") }

        assertSame(fake, TelemetryModule.provideTelemetryRepository(Provider { fake }, car))
    }
}
