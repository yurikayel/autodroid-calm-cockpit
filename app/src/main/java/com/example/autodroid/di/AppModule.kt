package com.example.autodroid.di

import com.example.autodroid.data.repository.StreamingRadioRepository
import com.example.autodroid.domain.repository.RadioRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AppModule {

    @Binds
    @Singleton
    abstract fun bindRadioRepository(
        streamingRadioRepository: StreamingRadioRepository
    ): RadioRepository
}
