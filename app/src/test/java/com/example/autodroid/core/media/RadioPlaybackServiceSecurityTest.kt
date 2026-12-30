package com.example.autodroid.core.media

import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class RadioPlaybackServiceSecurityTest {

    @Test
    fun `untrusted controller is rejected with zero commands`() {
        val untrusted = mockk<MediaSession.ControllerInfo> {
            every { isTrusted } returns false
        }

        val result = RadioPlaybackService.resolveConnection(untrusted)

        assertFalse(result.isAccepted)
        assertTrue(result.availableSessionCommands.commands.isEmpty())
        assertEquals(0, result.availablePlayerCommands.size())
    }

    @Test
    fun `trusted controller receives only default session library and player commands`() {
        val trusted = mockk<MediaSession.ControllerInfo> {
            every { isTrusted } returns true
        }

        val result = RadioPlaybackService.resolveConnection(trusted)

        assertTrue(result.isAccepted)
        assertEquals(
            MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS,
            result.availableSessionCommands
        )
        assertEquals(
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS,
            result.availablePlayerCommands
        )
        assertTrue(
            "must not expose custom session commands",
            result.availableSessionCommands.commands.none {
                it.commandCode == SessionCommand.COMMAND_CODE_CUSTOM
            }
        )
        assertNull(result.customLayout)
        assertNull(result.mediaButtonPreferences)
        assertNull(result.sessionExtras)
    }
}
