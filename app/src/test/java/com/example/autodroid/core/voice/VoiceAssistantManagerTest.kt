package com.example.autodroid.core.voice

import android.speech.SpeechRecognizer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

private class FakeRecognizer : RecognizerEngine {
    override var isAvailable = true
    override var hasPermission = true
    var callback: RecognizerCallback? = null
    val calls = mutableListOf<String>()
    override fun start(callback: RecognizerCallback) {
        calls += "start"
        this.callback = callback
    }
    override fun cancel() { calls += "cancel" }
    override fun destroy() { calls += "destroy" }
}

private class FakeTts : TextToSpeechEngine {
    var initCallback: ((Boolean) -> Unit)? = null
    var initCount = 0
    var languageOk: (Locale) -> Boolean = { true }
    val spoken = mutableListOf<Pair<String, String>>()
    var onDone: ((String) -> Unit)? = null
    var shutdowns = 0
    var stops = 0
    override fun initialize(onReady: (Boolean) -> Unit) {
        initCount++
        initCallback = onReady
    }
    override fun setLanguage(locale: Locale) = languageOk(locale)
    override fun speak(text: String, utteranceId: String, onDone: (String) -> Unit) {
        spoken += text to utteranceId
        this.onDone = onDone
    }
    override fun stop() { stops++ }
    override fun shutdown() { shutdowns++ }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceAssistantManagerTest {

    private val recognizer = FakeRecognizer()
    private val tts = FakeTts()

    private fun kotlinx.coroutines.test.TestScope.manager() = VoiceAssistantManager(
        recognizer = recognizer,
        tts = tts,
        scope = backgroundScope,
        locale = { Locale.US },
    )

    @Test
    fun `missing permission exposes needsPermission and never simulates`() = runTest {
        recognizer.hasPermission = false
        val m = manager()
        var recognized: String? = null

        m.startListening { recognized = it }
        advanceTimeBy(10_000)

        assertTrue(m.needsPermission.value)
        assertEquals(VoiceError.PERMISSION_REQUIRED, m.error.value)
        assertEquals(VoiceState.IDLE, m.voiceState.value)
        assertNull(recognized)
        assertFalse("recognizer must not start", recognizer.calls.contains("start"))
    }

    @Test
    fun `permission granted clears needsPermission`() = runTest {
        recognizer.hasPermission = false
        val m = manager()
        m.startListening {}
        recognizer.hasPermission = true

        m.onPermissionResult(true)

        assertFalse(m.needsPermission.value)
        assertNull(m.error.value)
    }

    @Test
    fun `unavailable recognizer reports RECOGNIZER_UNAVAILABLE`() = runTest {
        recognizer.isAvailable = false
        val m = manager()
        m.startListening {}
        assertEquals(VoiceError.RECOGNIZER_UNAVAILABLE, m.error.value)
        assertFalse(m.needsPermission.value)
    }

    @Test
    fun `recognizer error codes map to typed errors`() {
        val expected = mapOf(
            SpeechRecognizer.ERROR_NO_MATCH to VoiceError.NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT to VoiceError.SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY to VoiceError.BUSY,
            SpeechRecognizer.ERROR_NETWORK to VoiceError.NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT to VoiceError.NETWORK,
            SpeechRecognizer.ERROR_AUDIO to VoiceError.AUDIO,
            SpeechRecognizer.ERROR_SERVER to VoiceError.SERVER,
            SpeechRecognizer.ERROR_CLIENT to VoiceError.CLIENT,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS to VoiceError.PERMISSION_REQUIRED,
            999 to VoiceError.UNKNOWN,
        )
        expected.forEach { (code, error) -> assertEquals("code $code", error, VoiceError.fromRecognizerCode(code)) }
    }

    @Test
    fun `recognizer onError updates state and message`() = runTest {
        val m = manager()
        m.startListening {}
        recognizer.callback!!.onReady()
        assertEquals(VoiceState.LISTENING, m.voiceState.value)

        recognizer.callback!!.onError(SpeechRecognizer.ERROR_NO_MATCH)

        assertEquals(VoiceState.IDLE, m.voiceState.value)
        assertEquals(VoiceError.NO_MATCH, m.error.value)
        assertEquals(VoiceError.NO_MATCH.message, m.transcript.value)
    }

    @Test
    fun `insufficient permissions error flags needsPermission`() = runTest {
        val m = manager()
        m.startListening {}
        recognizer.callback!!.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertTrue(m.needsPermission.value)
    }

    @Test
    fun `results deliver the first match and return to idle`() = runTest {
        val m = manager()
        var recognized: String? = null
        m.startListening { recognized = it }
        recognizer.callback!!.onResults(listOf("", "navigate home", "other"))

        assertEquals("navigate home", recognized)
        assertEquals(VoiceState.IDLE, m.voiceState.value)
    }

    @Test
    fun `empty results are NO_MATCH`() = runTest {
        val m = manager()
        var recognized: String? = null
        m.startListening { recognized = it }
        recognizer.callback!!.onResults(emptyList())
        assertNull(recognized)
        assertEquals(VoiceError.NO_MATCH, m.error.value)
    }

    @Test
    fun `startListening cancels the recognizer before starting`() = runTest {
        val m = manager()
        m.startListening {}
        assertEquals(listOf("cancel", "start"), recognizer.calls)
    }

    @Test
    fun `stale callbacks from a previous session are ignored`() = runTest {
        val m = manager()
        m.startListening {}
        val stale = recognizer.callback!!
        m.startListening {}
        stale.onError(SpeechRecognizer.ERROR_NETWORK)
        assertNull(m.error.value)
    }

    @Test
    fun `speak reset timer does not clobber a later LISTENING state`() = runTest {
        val m = manager()
        tts.languageOk = { true }
        m.speak("hello")
        tts.initCallback!!(true)
        advanceTimeBy(1_000)

        m.startListening {}
        recognizer.callback!!.onReady()
        assertEquals(VoiceState.LISTENING, m.voiceState.value)

        advanceTimeBy(5_000) // the original 3 s reset would have fired by now
        assertEquals(VoiceState.LISTENING, m.voiceState.value)
    }

    @Test
    fun `second speak restarts the reset window`() = runTest {
        val m = manager()
        m.speak("one")
        tts.initCallback!!(true)
        advanceTimeBy(2_000)
        m.speak("two")
        advanceTimeBy(2_000) // 4 s after first speak, 2 s after second
        assertEquals(VoiceState.SPEAKING, m.voiceState.value)
        advanceTimeBy(1_500)
        assertEquals(VoiceState.IDLE, m.voiceState.value)
    }

    @Test
    fun `tts done callback resets to idle and stale ids are ignored`() = runTest {
        val m = manager()
        m.speak("one")
        tts.initCallback!!(true)
        val firstId = tts.spoken.single().second
        m.speak("two")
        val secondId = tts.spoken.last().second

        tts.onDone!!(firstId)
        assertEquals(VoiceState.SPEAKING, m.voiceState.value)
        tts.onDone!!(secondId)
        assertEquals(VoiceState.IDLE, m.voiceState.value)
    }

    @Test
    fun `speak before tts init is queued and only the latest is spoken once ready`() = runTest {
        val m = manager()
        m.speak("first")
        m.speak("second")
        assertEquals(1, tts.initCount)
        assertTrue(tts.spoken.isEmpty())

        tts.initCallback!!(true)

        assertEquals(listOf("second"), tts.spoken.map { it.first })
    }

    @Test
    fun `unsupported language falls back to US then gives up`() = runTest {
        val m = VoiceAssistantManager(recognizer, tts, backgroundScope, locale = { Locale("xx") })
        tts.languageOk = { it == Locale.US }
        m.speak("hi")
        tts.initCallback!!(true)
        assertEquals(1, tts.spoken.size)

        val m2 = VoiceAssistantManager(recognizer, FakeTts().also { it.languageOk = { false } }, backgroundScope)
        m2.speak("hi") // must not crash; caption only
        assertEquals("hi", m2.transcript.value)
    }

    @Test
    fun `release shuts engines down and tts is re-created lazily`() = runTest {
        val m = manager()
        m.speak("hi")
        tts.initCallback!!(true)

        m.release()

        assertEquals(1, tts.shutdowns)
        assertTrue(recognizer.calls.contains("destroy"))
        assertEquals(VoiceState.IDLE, m.voiceState.value)

        m.speak("again")
        assertEquals(2, tts.initCount)
    }

    @Test
    fun `late tts init callback after release is ignored`() = runTest {
        val m = manager()
        m.speak("hi")
        val staleInit = tts.initCallback!!
        m.release()
        m.speak("again")
        val freshInit = tts.initCallback!!

        staleInit(true) // from the released generation: must not mark TTS ready or speak
        assertTrue(tts.spoken.isEmpty())
        freshInit(true)
        assertEquals(listOf("again"), tts.spoken.map { it.first })
    }

    @Test
    fun `late recognizer error after results does not overwrite later speak`() = runTest {
        val m = manager()
        m.startListening {}
        val cb = recognizer.callback!!
        cb.onResults(listOf("fuel"))
        m.speak("Your fuel is fine")
        cb.onError(SpeechRecognizer.ERROR_CLIENT)
        assertNull(m.error.value)
        assertEquals(VoiceState.SPEAKING, m.voiceState.value)
    }

    @Test
    fun `permission message names the microphone`() = runTest {
        recognizer.hasPermission = false
        val m = manager()
        m.startListening {}
        assertTrue(m.transcript.value.contains("Microphone permission", ignoreCase = true))
    }

    @Test
    fun `simulateListen is explicit and delivers the command`() = runTest {
        val m = manager()
        var recognized: String? = null
        m.simulateListen("navigate home") { recognized = it }
        assertEquals(VoiceState.LISTENING, m.voiceState.value)
        advanceTimeBy(3_000)
        assertEquals("navigate home", recognized)
    }
}
