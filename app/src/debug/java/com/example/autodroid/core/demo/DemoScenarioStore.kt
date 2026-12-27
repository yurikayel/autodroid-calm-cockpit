package com.example.autodroid.core.demo

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Debug-only switch that lets a demo force the empty and error states on purpose. */
@Singleton
class DemoScenarioStore @Inject constructor() : DemoScenarioSource {
    private val _scenario = MutableStateFlow(DemoScenario.NORMAL)
    override val isAvailable: Boolean = true
    override val scenario: StateFlow<DemoScenario> = _scenario.asStateFlow()

    override fun select(scenario: DemoScenario) {
        _scenario.value = scenario
    }
}
