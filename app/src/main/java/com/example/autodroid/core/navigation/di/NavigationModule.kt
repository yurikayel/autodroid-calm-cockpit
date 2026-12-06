package com.example.autodroid.core.navigation.di

import com.example.autodroid.core.navigation.data.remote.OsrmApi
import com.example.autodroid.core.navigation.data.repository.NavigationRepositoryImpl
import com.example.autodroid.core.navigation.domain.repository.NavigationRepository
import com.example.autodroid.core.network.RetrofitFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NavigationModule {

    @Provides
    @Singleton
    fun provideOsrmApi(okHttpClient: OkHttpClient): OsrmApi {
        val json = Json { ignoreUnknownKeys = true }
        return RetrofitFactory(okHttpClient, json)
            .create(OSRM_BASE_URL)
            .create(OsrmApi::class.java)
    }

    private const val OSRM_BASE_URL = "https://router.project-osrm.org/"

    @Provides
    @Singleton
    fun provideNavigationRepository(
        api: OsrmApi
    ): NavigationRepository {
        return NavigationRepositoryImpl(api)
    }
}
