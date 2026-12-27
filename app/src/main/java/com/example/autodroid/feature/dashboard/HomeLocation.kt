package com.example.autodroid.feature.dashboard

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

data class SavedPlace(val name: String, val latitude: Double, val longitude: Double)

/** Where "navigate home" goes. `null` means the driver has not set a home yet. */
interface HomeLocationSource {
    suspend fun home(): SavedPlace?
}

/**
 * Fixed demo home (Bellevue, a short drive from the Seattle fallback origin). Replace with a
 * user setting when the app gets one; the dashboard already handles a missing home.
 */
@Singleton
class DemoHomeLocationSource @Inject constructor() : HomeLocationSource {
    override suspend fun home(): SavedPlace = DEMO_HOME

    companion object {
        val DEMO_HOME = SavedPlace(name = "Home", latitude = 47.6101, longitude = -122.2015)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class HomeLocationModule {
    @Binds
    abstract fun bindHomeLocationSource(source: DemoHomeLocationSource): HomeLocationSource
}
