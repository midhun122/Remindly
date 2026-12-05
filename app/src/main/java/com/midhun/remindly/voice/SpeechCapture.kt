package com.midhun.remindly.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/** What the voice sheet needs to show while dictating. */
sealed interface SpeechEvent {
    data object Listening : SpeechEvent
    data class Partial(val text: String) : SpeechEvent
    /** All transcripts the recognizer returned; accented speech often needs an alternative. */
    data class Result(val candidates: List<String>) : SpeechEvent
    data class Failure(val message: String) : SpeechEvent
}

/**
 * Wraps the phone's system speech recognizer. It never stores audio: recognition is delegated to
 * the system service, which may need internet and may send audio to its provider.
 */
class SpeechCapture(
    private val context: Context,
    private val onEvent: (SpeechEvent) -> Unit
) {
    private var recognizer: SpeechRecognizer? = null
    private var cancelled = false

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start() {
        stop()
        if (!isAvailable()) {
            onEvent(SpeechEvent.Failure("Speech recognition is not available on this phone."))
            return
        }
        val speech = try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Exception) {
            Log.e(TAG, "Could not create the speech recognizer", e)
            onEvent(SpeechEvent.Failure("Speech recognition could not start."))
            return
        }
        cancelled = false
        recognizer = speech
        speech.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                onEvent(SpeechEvent.Listening)
            }

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onPartialResults(partialResults: Bundle?) {
                if (cancelled) return
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!text.isNullOrBlank()) onEvent(SpeechEvent.Partial(text))
            }

            override fun onEndOfSpeech() = Unit

            override fun onResults(results: Bundle?) {
                if (cancelled) return
                val candidates = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.map { it.trim() }
                    ?.filter { it.isNotBlank() }
                    .orEmpty()
                if (candidates.isEmpty()) {
                    onEvent(SpeechEvent.Failure("I didn't catch that. Try again."))
                } else {
                    onEvent(SpeechEvent.Result(candidates))
                }
                stop()
            }

            override fun onError(error: Int) {
                if (cancelled) return
                onEvent(SpeechEvent.Failure(messageFor(error)))
                stop()
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            // Ask for Indian English explicitly; otherwise the device default locale is used.
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, SpeechLanguage.current(context))
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // Keep alternatives: an accented phrase is often misheard in only one of them.
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Say your reminder")
        try {
            speech.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Could not start listening", e)
            onEvent(SpeechEvent.Failure("Speech recognition could not start."))
            stop()
        }
    }

    /** Stop listening and release the recognizer; safe to call more than once. */
    fun stop() {
        if (recognizer == null) return
        cancelled = true
        recognizer?.let {
            try {
                it.stopListening()
            } catch (e: Exception) {
                // Not recording any more; nothing to stop.
            }
            try {
                it.destroy()
            } catch (e: Exception) {
                // Already released.
            }
        }
        recognizer = null
    }

    private fun messageFor(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed to dictate a reminder."
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            "I didn't catch that. Try again."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Speech recognition needs an internet connection."
        SpeechRecognizer.ERROR_AUDIO -> "The microphone could not be used. Try again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognition is busy. Try again."
        SpeechRecognizer.ERROR_CLIENT -> "Speech recognition could not start."
        else -> "Speech recognition failed. Try again."
    }

    private companion object {
        const val TAG = "SpeechCapture"
    }
}
