package app.own.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView

/** Owns one short, on-device recognition session. Audio and results are not persisted here. */
class ThoughtDictation(private val activity: Activity, private val isCurrent: (EditText) -> Boolean) {
    companion object { const val REQUEST_MICROPHONE = 714 }

    private var recognizer: SpeechRecognizer? = null
    private var field: EditText? = null
    private var control: ImageButton? = null
    private var status: TextView? = null
    private var waitingForPermission = false
    private var startWhenResumed = false
    private var pendingPermissionResult: Boolean? = null
    private var generation = 0

    fun attach(field: EditText, control: ImageButton, status: TextView) {
        if (recognizer != null) stopListening(R.string.voice_cancelled)
        this.field = field
        this.control = control
        this.status = status
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        control.setOnClickListener {
            if (recognizer != null) {
                stopListening(R.string.voice_cancelled)
            } else {
                requestStart()
            }
        }
        pendingPermissionResult?.let {
            pendingPermissionResult = null
            applyPermissionResult(it)
        }
    }

    fun saveState(outState: Bundle) {
        outState.putBoolean("voicePermissionPending", waitingForPermission)
    }

    fun restoreState(state: Bundle?) {
        waitingForPermission = state?.getBoolean("voicePermissionPending") == true
    }

    private fun requestStart() {
        val target = field ?: return
        if (!isCurrent(target)) return
        // EXTRA_PREFER_OFFLINE alone is advisory; do not use a network-capable fallback.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)
        ) {
            showStatus(R.string.voice_unavailable)
            return
        }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            waitingForPermission = true
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
            return
        }
        start(target)
    }

    fun onPermissionResult(granted: Boolean) {
        if (!waitingForPermission) return
        waitingForPermission = false
        if (field == null) {
            pendingPermissionResult = granted
            return
        }
        applyPermissionResult(granted)
    }

    private fun applyPermissionResult(granted: Boolean) {
        if (granted) {
            startWhenResumed = true
            resumePending()
        } else {
            showStatus(R.string.voice_permission_denied)
        }
    }

    fun resumePending() {
        if (!startWhenResumed) return
        val target = field ?: return
        target.post {
            if (startWhenResumed && isCurrent(target) && activity.hasWindowFocus()) {
                startWhenResumed = false
                requestStart()
            }
        }
    }

    private fun start(target: EditText) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isCurrent(target)) return
        val session = ++generation
        try {
            val engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
            recognizer = engine
            control?.setImageResource(R.drawable.ic_voice_stop)
            control?.background = OwnViews(activity).ripple(activity.getColor(R.color.selected_tile), 24)
            control?.contentDescription = activity.getString(R.string.voice_cancel)
            showStatus(R.string.voice_preparing)
            engine.setRecognitionListener(object : RecognitionListener {
                private fun current() = session == generation && recognizer === engine && isCurrent(target)
                override fun onReadyForSpeech(params: Bundle?) { if (current()) showStatus(R.string.voice_listening) }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() { if (current()) showStatus(R.string.voice_processing) }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onError(error: Int) {
                    if (!current()) return
                    val message = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.voice_permission_denied
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> R.string.voice_language_unavailable
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.voice_no_speech
                        else -> R.string.voice_error
                    }
                    finishSession(message)
                }
                override fun onResults(results: Bundle?) {
                    if (!current()) return
                    val recognized = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    if (recognized.isEmpty()) {
                        finishSession(R.string.voice_no_speech)
                        return
                    }
                    insertAtSelection(target, recognized)
                    finishSession(R.string.voice_inserted)
                }
            })
            engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, activity.resources.configuration.locales[0].toLanguageTag())
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
        } catch (_: RuntimeException) {
            finishSession(R.string.voice_unavailable)
        }
    }

    private fun insertAtSelection(target: EditText, words: String) {
        val text = target.text
        val insertion = voiceInsertion(text, target.selectionStart, target.selectionEnd, words)
        text.replace(insertion.start, insertion.end, insertion.text)
        target.requestFocus()
    }

    private fun showStatus(message: Int) {
        status?.apply { visibility = View.VISIBLE; setText(message) }
    }
    private fun finishSession(message: Int) {
        ++generation
        recognizer?.destroy()
        recognizer = null
        control?.setImageResource(R.drawable.ic_mic)
        control?.background = OwnViews(activity).ripple(android.graphics.Color.TRANSPARENT, 24)
        control?.contentDescription = activity.getString(R.string.voice_start_description)
        showStatus(message)
    }
    private fun stopListening(message: Int) {
        recognizer?.cancel()
        finishSession(message)
    }
    fun onPause() {
        if (recognizer != null) stopListening(R.string.voice_cancelled)
    }
    fun detach() {
        startWhenResumed = false
        waitingForPermission = false
        pendingPermissionResult = null
        if (recognizer != null) stopListening(R.string.voice_cancelled)
        field = null
        control = null
        status = null
    }
}
