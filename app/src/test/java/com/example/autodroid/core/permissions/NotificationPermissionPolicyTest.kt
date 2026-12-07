package com.example.autodroid.core.permissions

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPermissionPolicyTest {

    @Test
    fun `asks only on API 33+ when not granted and not asked yet`() {
        assertTrue(NotificationPermissionPolicy.shouldRequest(sdkInt = 33, granted = false, alreadyAsked = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(sdkInt = 32, granted = false, alreadyAsked = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(sdkInt = 34, granted = true, alreadyAsked = false))
        assertFalse(NotificationPermissionPolicy.shouldRequest(sdkInt = 34, granted = false, alreadyAsked = true))
    }
}
