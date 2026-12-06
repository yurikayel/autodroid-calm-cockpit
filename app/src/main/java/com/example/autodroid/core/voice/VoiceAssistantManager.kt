package com.example.autodroid.core.voice

import android.content.Context
import android.speech.SpeechRecognizer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class VoiceState {
    IDLE, LISTENING, PROCESSING, SPEAKING
}

/** Why voice input is not (or no longer) working. [message] is user-presentable. */
enum class VoiceError(val message: String) {
    /** RECORD_AUDIO not granted. UI should request it, then call [VoiceAssistantManager.onPermissionResult]. */
    PERMISSION_REQUIRED("Microphone permission is required for voice commands."),
    RECOGNIZER_UNAVAILABLE("Speech recognition is not available on this device."),
    NO_MATCH("I didn't catch that. Please try again."),
    SPEECH_TIMEOUT("I didn't hear anything."),
    BUSY("Voice recognition is busy. Try again in a moment."),
    NETWORK("Voice recognition needs a network connection."),
    AUDIO("There was a problem with the microphone."),
    SERVER("The voice recognition service failed."),
    CLIENT("Voice recognition was interrupted."),
    LANGUAGE_UNAVAILABLE("The selected language is not available for voice recognition."),
    UNKNOWN("Voice recognition failed.");

    companion object {
        fun fromRecognizerCode(code: Int): VoiceError = when (code) {
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_NETWORK -> NETWORK
            SpeechRecognizer.ERROR_AUDIO -> AUDIO
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> SERVER
            SpeechRecognizer.ERROR_CLIENT -> CLIENT
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SPEECH_TIMEOUT
            SpeechRecognizer.ERROR_NO_MATCH -> NO_MATCH
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> BUSY
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> PERMISSION_REQUIRED
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> LANGUAGE_UNAVAILABLE
            else -> UNKNOWN
        }
    }
}

/**
 * Text-to-speech + speech recognition facade.
 *
 * UI contract (for the dashboard):
 *  - [voiceState] / [transcript] drive the orb and caption.
 *  - [error] is non-null after a failed [startListening]; [needsPermission] is true when RECORD_AUDIO is
 *    missing: request it, then call [onPermissionResult]. Nothing is ever simulated implicitly.
 *  - [simulateListen] is an explicit demo-only entry point (e.g. long press on an emulator).
 *  - Call [release] when voice is no longer needed; engines are re-created lazily on next use.
 *
 * Recognizer/TTS are created lazily, so constructing this class (and Hilt graph creation) is cheap.
 */
@Singleton
class VoiceAssistantManager internal constructor(
    private val recognizer: RecognizerEngine,
    private val tts: TextToSpeechEngine,
    private val scope: CoroutineScope,
    private val locale: () -> Locale = { Locale.getDefault() },
    private val minSpeakFallbackMillis: Long = 3_000L,
) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        recognizer = AndroidRecognizerEngine(context),
        tts = AndroidTextToSpeechEngine(context),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    )

    private enum class TtsStatus { NOT_STARTED, INITIALIZING, READY, UNAVAILABLE }

    private val _voiceState = MutableStateFlow(VoiceState.IDLE)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    private val _error = MutableStateFlow<VoiceError?>(null)
    val error: StateFlow<VoiceError?> = _error.asStateFlow()

    private val _needsPermission = MutableStateFlow(false)
    val needsPermission: StateFlow<Boolean> = _needsPermission.asStateFlow()

    private var ttsStatus = TtsStatus.NOT_STARTED
    private var pendingSpeech: Pair<String, String>? = null // text to utteranceId, latest wins (flush semantics)
    private var utteranceCounter = 0
    private var currentUtteranceId: String? = null
    private var speakResetJob: Job? = null
    private var simulationJob: Job? = null
    private var listenSession = 0
    private var ttsGeneration = 0 // bumped by release() so a late TTS onInit is ignored

    fun startListening(onCommandRecognized: (String) -> Unit) {
        cancelPendingTimers()
        stopSpeaking()

        if (!recognizer.hasPermission) {
            fail(VoiceError.PERMISSION_REQUIRED)
            return
        }
        if (!recognizer.isAvailable) {
            fail(VoiceError.RECOGNIZER_UNAVAILABLE)
            return
        }

        _error.value = null
        _needsPermission.value = false
        val session = ++listenSession

        recognizer.cancel() // never overlap an earlier session
        recognizer.start(object : RecognizerCallback {
            override fun onReady() {
                if (session != listenSession) return
                _voiceState.value = VoiceState.LISTENING
                _transcript.value = "Listening..."
            }

            override fun onEndOfSpeech() {
                if (session != listenSession) return
                _voiceState.value = VoiceState.PROCESSING
            }

            override fun onError(code: Int) {
                if (session != listenSession) return
                listenSession++ // a late callback must not overwrite whatever happens next
                fail(VoiceError.fromRecognizerCode(code))
            }

            override fun onResults(matches: List<String>) {
                if (session != listenSession) return
                listenSession++
                val command = matches.firstOrNull { it.isNotBlank() }
                if (command == null) {
                    fail(VoiceError.NO_MATCH)
                    return
                }
                _transcript.value = command
                _voiceState.value = VoiceState.IDLE
                onCommandRecognized(command)
            }
        })
    }

    /**
     * DEMO ONLY: fakes a recognition of [command]. Only reachable by explicit call; [startListening]
     * never falls back to it.
     */
    fun simulateListen(command: String, onCommandRecognized: (String) -> Unit) {
        cancelPendingTimers()
        listenSession++ // invalidate any real session
        recognizer.cancel()
        _error.value = null
        _voiceState.value = VoiceState.LISTENING
        _transcript.value = "Listening..."
        simulationJob = scope.launch {
            delay(1_500)
            _voiceState.value = VoiceState.PROCESSING
            _transcript.value = command
            delay(1_000)
            _voiceState.value = VoiceState.IDLE
            onCommandRecognized(command)
        }
    }

    fun speak(text: String) {
        speakResetJob?.cancel()
        simulationJob?.cancel()
        _voiceState.value = VoiceState.SPEAKING
        _transcript.value = text

        val id = "TTS_${++utteranceCounter}"
        currentUtteranceId = id
        when (ttsStatus) {
            TtsStatus.NOT_STARTED -> {
                pendingSpeech = text to id
                ttsStatus = TtsStatus.INITIALIZING
                val generation = ++ttsGeneration
                tts.initialize { ok -> if (generation == ttsGeneration) onTtsInitialized(ok) }
            }
            TtsStatus.INITIALIZING -> pendingSpeech = text to id
            TtsStatus.READY -> tts.speak(text, id, ::onUtteranceDone)
            TtsStatus.UNAVAILABLE -> Unit // caption only
        }

        // Safety net in case the engine never reports completion. Cancelled by any new speak/listen.
        val fallback = maxOf(minSpeakFallbackMillis, text.length * 80L)
        speakResetJob = scope.launch {
            delay(fallback)
            if (_voiceState.value == VoiceState.SPEAKING) resetToIdle()
        }
    }

    /** Tells the manager the OS permission dialog finished. Clears the "needs permission" state on grant. */
    fun onPermissionResult(granted: Boolean) {
        if (granted && _error.value == VoiceError.PERMISSION_REQUIRED) {
            _error.value = null
            _transcript.value = ""
        }
        if (granted) _needsPermission.value = false
    }

    fun clearError() {
        _error.value = null
        if (_voiceState.value == VoiceState.IDLE) _transcript.value = ""
    }

    /** Releases recognizer and TTS. Safe to call repeatedly; both are re-created lazily on next use. */
    fun release() {
        cancelPendingTimers()
        listenSession++
        ttsGeneration++
        recognizer.cancel()
        recognizer.destroy()
        tts.stop()
        tts.shutdown()
        ttsStatus = TtsStatus.NOT_STARTED
        pendingSpeech = null
        currentUtteranceId = null
        _voiceState.value = VoiceState.IDLE
        _transcript.value = ""
    }

    private fun onTtsInitialized(ok: Boolean) {
        val pending = pendingSpeech
        pendingSpeech = null
        val languageOk = ok && (tts.setLanguage(locale()) || tts.setLanguage(Locale.US))
        if (!languageOk) {
            ttsStatus = TtsStatus.UNAVAILABLE
            if (ok) tts.shutdown()
            return
        }
        ttsStatus = TtsStatus.READY
        if (pending != null && pending.second == currentUtteranceId) {
            tts.speak(pending.first, pending.second, ::onUtteranceDone)
        }
    }

    private fun onUtteranceDone(id: String) {
        if (id == currentUtteranceId && _voiceState.value == VoiceState.SPEAKING) resetToIdle()
    }

    private fun stopSpeaking() {
        if (_voiceState.value == VoiceState.SPEAKING) {
            currentUtteranceId = null
            pendingSpeech = null
            if (ttsStatus == TtsStatus.READY) tts.stop()
        }
    }

    private fun resetToIdle() {
        speakResetJob?.cancel()
        _voiceState.value = VoiceState.IDLE
        _transcript.value = ""
    }

    private fun cancelPendingTimers() {
        speakResetJob?.cancel()
        simulationJob?.cancel()
    }

    private fun fail(error: VoiceError) {
        _voiceState.value = VoiceState.IDLE
        _error.value = error
        _needsPermission.value = error == VoiceError.PERMISSION_REQUIRED
        _transcript.value = error.message
    }
}
