package app.own.launcher

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView

internal enum class VoicePhase { IDLE, PREPARING, LISTENING, PROCESSING }
internal enum class VoiceTap { START, CANCEL, FINISH, IGNORE }
internal fun voiceTap(phase: VoicePhase): VoiceTap = when (phase) {
    VoicePhase.IDLE -> VoiceTap.START
    VoicePhase.PREPARING -> VoiceTap.CANCEL
    VoicePhase.LISTENING -> VoiceTap.FINISH
    VoicePhase.PROCESSING -> VoiceTap.IGNORE
}

/** Owns a short on-device recognition session. Never persists or logs audio or text. */
class ThoughtDictation(private val activity: Activity, private val isCurrent: (EditText) -> Boolean) {
    companion object { const val REQUEST_MICROPHONE = 714 }
    private val handler = Handler(Looper.getMainLooper())
    private var watchdog: Runnable? = null
    private var phase = VoicePhase.IDLE
    private var recognizer: SpeechRecognizer? = null
    private var field: EditText? = null
    private var control: ImageButton? = null
    private var status: TextView? = null
    private var waitingForPermission = false
    private var startWhenResumed = false
    private var pendingPermissionResult: Boolean? = null
    private var generation = 0

    private fun diagnostic(message: String) {
        if (activity.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
            Log.d("OWNVoice", message)
    }

    fun attach(field: EditText, control: ImageButton, status: TextView) {
        if (recognizer != null) cancelSession(R.string.voice_cancelled)
        this.field = field
        this.control = control
        this.status = status
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        control.setOnClickListener {
            when (voiceTap(phase)) {
                VoiceTap.START -> requestStart()
                VoiceTap.CANCEL -> cancelSession(R.string.voice_cancelled)
                VoiceTap.FINISH -> finishListening()
                VoiceTap.IGNORE -> Unit
            }
        }
        pendingPermissionResult?.let {
            pendingPermissionResult = null
            applyPermissionResult(it)
        }
    }

    fun saveState(outState: Bundle) { outState.putBoolean("voicePermissionPending", waitingForPermission) }
    fun restoreState(state: Bundle?) { waitingForPermission = state?.getBoolean("voicePermissionPending") == true }

    private fun requestStart() {
        val target = field ?: return
        if (!isCurrent(target) || phase != VoicePhase.IDLE) return
        val available = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)
        diagnostic("api=${Build.VERSION.SDK_INT} onDeviceAvailable=$available")
        if (!available) { showStatus(R.string.voice_unavailable); return }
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
        diagnostic("microphonePermission=$granted")
        if (field == null) { pendingPermissionResult = granted; return }
        applyPermissionResult(granted)
    }

    private fun applyPermissionResult(granted: Boolean) {
        if (granted) { startWhenResumed = true; resumePending() }
        else showStatus(R.string.voice_permission_denied, openSettings = true)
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
        val language = activity.resources.configuration.locales[0].toLanguageTag()
        diagnostic("language=$language")
        try {
            val engine = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
            recognizer = engine
            setPhase(VoicePhase.PREPARING, R.string.voice_preparing)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            fun current() = session == generation && recognizer === engine && isCurrent(target)
            engine.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (current() && phase == VoicePhase.PREPARING) {
                        clearWatchdog()
                        setPhase(VoicePhase.LISTENING, R.string.voice_listening)
                    }
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    if (current() && phase != VoicePhase.PROCESSING) {
                        setPhase(VoicePhase.PROCESSING, R.string.voice_processing)
                        armWatchdog(20_000, session)
                    }
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onError(error: Int) {
                    if (!current()) return
                    diagnostic("recognitionError=$error")
                    val message = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.voice_permission_denied
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> R.string.voice_language_unavailable
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.voice_no_speech
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> R.string.voice_busy
                        SpeechRecognizer.ERROR_AUDIO -> R.string.voice_microphone_blocked
                        else -> R.string.voice_error
                    }
                    finishSession(message, error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                }
                override fun onResults(results: Bundle?) {
                    if (!current()) return
                    val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (words.isEmpty()) { finishSession(R.string.voice_no_speech); return }
                    val insertion = voiceInsertion(target.text, target.selectionStart, target.selectionEnd, words)
                    target.text.replace(insertion.start, insertion.end, insertion.text)
                    target.requestFocus()
                    finishSession(R.string.voice_inserted)
                }
            })
            var listeningStarted = false
            fun startListening() {
                if (!current() || listeningStarted) return
                listeningStarted = true
                armWatchdog(12_000, session)
                try { engine.startListening(intent) } catch (_: RuntimeException) { finishSession(R.string.voice_error) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Providers may not implement support checks; do not strand the user waiting.
                armWatchdog(3_000, session) { startListening() }
                try { engine.checkRecognitionSupport(intent, activity.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(support: RecognitionSupport) {
                        if (!current() || listeningStarted) return
                        fun matches(tags: List<String>) = tags.any { it.equals(language, ignoreCase = true) }
                        val availability = when {
                            matches(support.installedOnDeviceLanguages) -> "installed"
                            matches(support.pendingOnDeviceLanguages) -> "pending"
                            matches(support.supportedOnDeviceLanguages) -> "downloadable"
                            else -> "unsupported"
                        }
                        diagnostic("languageModel=$availability")
                        when (availability) {
                            "installed" -> startListening()
                            "pending" -> finishSession(R.string.voice_language_pending)
                            "downloadable" -> finishSession(R.string.voice_language_download)
                            else -> finishSession(R.string.voice_language_unavailable)
                        }
                    }
                    override fun onError(error: Int) {
                        if (!current() || listeningStarted) return
                        diagnostic("supportCheckError=$error")
                        startListening()
                    }
                }) } catch (_: RuntimeException) {
                    diagnostic("supportCheckUnavailable")
                    startListening()
                }
            } else startListening()
        } catch (_: RuntimeException) { finishSession(R.string.voice_unavailable) }
    }

    private fun finishListening() {
        val engine = recognizer ?: return
        setPhase(VoicePhase.PROCESSING, R.string.voice_processing)
        armWatchdog(20_000, generation)
        try { engine.stopListening() } catch (_: RuntimeException) { finishSession(R.string.voice_error) }
    }

    private fun setPhase(next: VoicePhase, message: Int) {
        phase = next
        control?.setImageResource(if (next == VoicePhase.IDLE) R.drawable.ic_mic else R.drawable.ic_voice_stop)
        control?.background = OwnViews(activity).ripple(
            if (next == VoicePhase.IDLE) android.graphics.Color.TRANSPARENT else activity.getColor(R.color.selected_tile), 24)
        control?.contentDescription = activity.getString(when (next) {
            VoicePhase.IDLE -> R.string.voice_start_description
            VoicePhase.PREPARING -> R.string.voice_cancel
            VoicePhase.LISTENING -> R.string.voice_finish
            VoicePhase.PROCESSING -> R.string.voice_processing_description
        })
        control?.isEnabled = next != VoicePhase.PROCESSING
        showStatus(message)
    }

    private fun showStatus(message: Int, openSettings: Boolean = false) {
        status?.apply {
            visibility = View.VISIBLE
            setText(message)
            isClickable = openSettings
            isFocusable = openSettings
            setOnClickListener(if (openSettings) View.OnClickListener {
                try { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))) }
                catch (_: RuntimeException) { }
            } else null)
        }
    }

    private fun clearWatchdog() { watchdog?.let(handler::removeCallbacks); watchdog = null }
    private fun armWatchdog(delay: Long, session: Int, action: (() -> Unit)? = null) {
        clearWatchdog()
        val task = Runnable { if (session == generation && recognizer != null) action?.invoke() ?: finishSession(R.string.voice_timeout) }
        watchdog = task
        handler.postDelayed(task, delay)
    }
    private fun finishSession(message: Int, openSettings: Boolean = false) {
        ++generation
        clearWatchdog()
        recognizer?.destroy()
        recognizer = null
        setPhase(VoicePhase.IDLE, message)
        if (openSettings) showStatus(message, true)
    }
    private fun cancelSession(message: Int) { recognizer?.cancel(); finishSession(message) }
    fun cancelForModal() {
        startWhenResumed = false
        waitingForPermission = false
        pendingPermissionResult = null
        if (recognizer != null) cancelSession(R.string.voice_cancelled)
    }
    fun onPause() { if (recognizer != null) cancelSession(R.string.voice_cancelled) }
    fun detach() {
        cancelForModal()
        field = null
        control = null
        status = null
    }
}
