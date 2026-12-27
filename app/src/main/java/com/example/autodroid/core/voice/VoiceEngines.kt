package com.example.autodroid.core.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import java.util.Locale

/** Callbacks from a [RecognizerEngine]; always delivered on the main thread. */
interface RecognizerCallback {
    fun onReady()
    fun onEndOfSpeech()
    fun onError(code: Int)
    fun onResults(matches: List<String>)
}

/** Thin seam over [SpeechRecognizer] so [VoiceAssistantManager] can be unit tested with fakes. */
interface RecognizerEngine {
    val isAvailable: Boolean
    val hasPermission: Boolean
    fun start(callback: RecognizerCallback)
    fun cancel()
    fun destroy()
}

/** Thin seam over [TextToSpeech]; callbacks are delivered on the main thread. */
interface TextToSpeechEngine {
    /** Starts async initialisation; [onReady] receives whether the engine is usable. */
    fun initialize(onReady: (Boolean) -> Unit)

    /** @return true if [locale] is usable. */
    fun setLanguage(locale: Locale): Boolean

    /** Speaks [text] (flushing anything queued). [onDone] fires for finish, error or interruption. */
    fun speak(text: String, utteranceId: String, onDone: (String) -> Unit)
    fun stop()
    fun shutdown()
}

private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

private fun runOnMain(block: () -> Unit) {
    if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
}

class AndroidRecognizerEngine(private val context: Context) : RecognizerEngine {

    private var recognizer: SpeechRecognizer? = null

    override val isAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    override val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    override fun start(callback: RecognizerCallback) = runOnMain {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = callback.onReady()
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() = callback.onEndOfSpeech()
            override fun onError(error: Int) = callback.onError(error)
            override fun onResults(results: Bundle?) {
                callback.onResults(
                    results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                )
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.cancel()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        r.startListening(intent)
    }

    override fun cancel() = runOnMain { recognizer?.cancel() }

    override fun destroy() = runOnMain {
        recognizer?.destroy()
        recognizer = null
    }
}

class AndroidTextToSpeechEngine(private val context: Context) : TextToSpeechEngine {

    private var tts: TextToSpeech? = null

    override fun initialize(onReady: (Boolean) -> Unit) {
        tts = TextToSpeech(context) { status ->
            runOnMain { onReady(status == TextToSpeech.SUCCESS) }
        }
    }

    override fun setLanguage(locale: Locale): Boolean {
        val result = tts?.setLanguage(locale) ?: return false
        return result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
    }

    override fun speak(text: String, utteranceId: String, onDone: (String) -> Unit) {
        val engine = tts ?: return onDone(utteranceId)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                utteranceId?.let { runOnMain { onDone(it) } }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                utteranceId?.let { runOnMain { onDone(it) } }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                utteranceId?.let { runOnMain { onDone(it) } }
            }
        })
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) == TextToSpeech.ERROR) {
            onDone(utteranceId)
        }
    }

    override fun stop() {
        tts?.stop()
    }

    override fun shutdown() {
        tts?.shutdown()
        tts = null
    }
}
