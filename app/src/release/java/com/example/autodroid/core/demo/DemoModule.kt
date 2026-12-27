package com.example.autodroid.core.demo

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Singleton

/** Release build: demo scenarios do not exist, the app always runs [DemoScenario.NORMAL]. */
@Module
@InstallIn(SingletonComponent::class)
object DemoModule {
    @Provides
    @Singleton
    fun provideDemoScenarioSource(): DemoScenarioSource = object : DemoScenarioSource {
        override val isAvailable: Boolean = false
        override val scenario: StateFlow<DemoScenario> = MutableStateFlow(DemoScenario.NORMAL)
        override fun select(scenario: DemoScenario) = Unit
    }
}
