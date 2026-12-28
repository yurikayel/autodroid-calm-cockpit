package com.example.autodroid.di

import android.content.Context
import android.content.pm.PackageManager
import com.example.autodroid.BuildConfig
import com.example.autodroid.core.automotive.UnknownSpeedPolicy
import com.example.autodroid.core.automotive.UxRestrictionsSource
import dagger.hilt.android.qualifiers.ApplicationContext
import com.example.autodroid.data.repository.CarTelemetryRepository
import com.example.autodroid.data.repository.FakeTelemetryRepository
import com.example.autodroid.data.telemetry.CarPropertyManagerSource
import com.example.autodroid.data.telemetry.CarUxRestrictionsSource
import com.example.autodroid.data.telemetry.VehiclePropertySource
import com.example.autodroid.domain.repository.TelemetryRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Provider
import javax.inject.Singleton

/** Where vehicle telemetry comes from. */
enum class TelemetrySource { FAKE, CAR }

/**
 * Chooses [TelemetrySource] from `BuildConfig.USE_CAR_TELEMETRY`, which comes from the Gradle property
 * `autodroid.carTelemetry` (default: false in debug, true in release). Only the chosen repository is
 * created, so the fake never starts on a car and the car service is never touched on the emulator.
 */
@Module
@InstallIn(SingletonComponent::class)
object TelemetryModule {

    fun selectSource(useCarTelemetry: Boolean): TelemetrySource =
        if (useCarTelemetry) TelemetrySource.CAR else TelemetrySource.FAKE

    @Provides
    @Singleton
    fun provideTelemetryRepository(
        fake: Provider<FakeTelemetryRepository>,
        car: Provider<CarTelemetryRepository>
    ): TelemetryRepository = when (selectSource(BuildConfig.USE_CAR_TELEMETRY)) {
        TelemetrySource.FAKE -> fake.get()
        TelemetrySource.CAR -> car.get()
    }

    /** Fail closed on a head unit or with real telemetry; only the phone demo treats unknown speed as parked. */
    @Provides
    @Singleton
    fun provideUnknownSpeedPolicy(@ApplicationContext context: Context): UnknownSpeedPolicy =
        UnknownSpeedPolicy.select(
            isAutomotiveDevice = context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE),
            usesCarTelemetry = selectSource(BuildConfig.USE_CAR_TELEMETRY) == TelemetrySource.CAR
        )
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VehiclePropertySourceModule {
    @Binds
    abstract fun bindVehiclePropertySource(source: CarPropertyManagerSource): VehiclePropertySource

    @Binds
    abstract fun bindUxRestrictionsSource(source: CarUxRestrictionsSource): UxRestrictionsSource
}
