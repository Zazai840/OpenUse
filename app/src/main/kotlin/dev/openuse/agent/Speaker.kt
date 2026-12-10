package dev.openuse.agent

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Speech into a text field, shared by the panel and the home bar. It only fills the field: the owner reads it and sends it. */
class Speaker(private val activity: Activity, private val onText: (String) -> Unit, private val say: (String) -> Unit) {
    private var recognizer: SpeechRecognizer? = null

    fun listen() {
        // On-device only: what the owner says is not sent to a speech service.
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) { say("On-device speech recognition is not available on this phone. Type instead."); return }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) { results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(onText) }
                override fun onError(error: Int) { say("Could not hear that (speech error $error). Type instead.") }
                override fun onReadyForSpeech(params: Bundle?) { say("Listening…") }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        }
    }

    fun onPermission(grantResults: IntArray) {
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) listen() else say("Without the microphone permission, type instead.")
    }

    fun destroy() { recognizer?.destroy() }
}
