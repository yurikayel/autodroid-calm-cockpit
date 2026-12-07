package com.example.autodroid.data.telemetry

import app.cash.turbine.test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarPermissionGateTest {

    @Test
    fun `reads nothing without permission and subscribes once it is granted later`() = runTest {
        val granted = MutableStateFlow(false)
        var subscriptions = 0
        val gated = gatedByPermission(granted) {
            flow {
                subscriptions++
                emit(12f)
            }
        }

        gated.test {
            assertNull("no permission is no data", awaitItem())
            assertEquals(0, subscriptions)

            granted.value = true // driver granted it in Settings, Activity resumed
            assertEquals(12f, awaitItem())
            assertEquals(1, subscriptions)

            granted.value = false
            assertNull(awaitItem())
        }
    }
}
