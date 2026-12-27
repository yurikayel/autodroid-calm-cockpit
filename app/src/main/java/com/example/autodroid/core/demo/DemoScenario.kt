package com.example.autodroid.core.demo

import kotlinx.coroutines.flow.StateFlow

enum class DemoScenario { NORMAL, EMPTY, ERROR }

/**
 * Source of the forced demo scenario. The only real implementation (`DemoScenarioStore`) lives in
 * the debug source set; release builds bind a no-op that is permanently [DemoScenario.NORMAL].
 */
interface DemoScenarioSource {
    /** True only when demo controls should be offered in the UI. */
    val isAvailable: Boolean
    val scenario: StateFlow<DemoScenario>
    fun select(scenario: DemoScenario)
}
