package com.friday.ai

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast

/**
 * Always-on listener: waits for "Hey EVA", then shows the voice panel and takes the command.
 * Runs as a foreground (microphone) service so it keeps working with the screen off.
 * While EVA is speaking it also listens for "STOP" so you can interrupt her.
 */
class WakeService : Service() {
    companion object {
        @Volatile var instance: WakeService? = null
        @Volatile var pendingCommand = false
        private const val CHANNEL = "eva_wake"

        fun start(c: Context) {
            try {
                c.startForegroundService(Intent(c, WakeService::class.java))
            } catch (_: Exception) {
            }
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, WakeService::class.java))
        }

        private val wakeRe = Regex(
            "(?i)(?<![\\p{L}\\p{M}])(?:hey |hi |hello |ok |okay |hay |he |अरे |हे |हाय )?(?:eva|eve|ewa|iva|eeva|ee va|e va|ayva|ava|ईवा|इवा|एवा|ईवा|ए वी ए|ई वी ए)(?![\\p{L}\\p{M}])"
        )
        private val stopRe = Regex(
            "(?i)(?<![\\p{L}\\p{M}])(stop|ruko|ruk jao|ruk ja|chup|shut up|cancel|स्टॉप|रुको|रुक जाओ|चुप)(?![\\p{L}\\p{M}])"
        )
    }

    private enum class Mode { WAKE, COMMAND, SPEAKING, PAUSED }

    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var mode = Mode.WAKE
    private var misses = 0
    private var followUp = false
    private var wl: PowerManager.WakeLock? = null
    private var restartPending = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNow()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "EVA: mic permission do", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        if (wl == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "eva:wake").apply { acquire() }
        }
        main.post {
            if (rec == null) createRecognizer()
            if (pendingCommand) {
                pendingCommand = false
                enterCommand(false)
            } else if (mode == Mode.WAKE) {
                listen()
            }
        }
        return START_STICKY
    }

    private fun startForegroundNow() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "EVA listening", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).putExtra("settings", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("EVA active")
            .setContentText("\"Hey EVA\" bolo")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
        startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // If the system kills us when the app is swiped away, come back in a moment.
        try {
            val pi = PendingIntent.getForegroundService(
                this, 1, Intent(this, WakeService::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
            )
            (getSystemService(Context.ALARM_SERVICE) as AlarmManager)
                .set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 2000, pi)
        } catch (_: Exception) {
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        instance = null
        main.removeCallbacksAndMessages(null)
        try { rec?.destroy() } catch (_: Exception) {}
        rec = null
        try { wl?.release() } catch (_: Exception) {}
        super.onDestroy()
    }

    // ---------------------------------------------------------------- recognizer

    private fun createRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Is phone me speech recognition (Google) nahi mila", Toast.LENGTH_LONG).show()
            return
        }
        try { rec?.destroy() } catch (_: Exception) {}
        rec = SpeechRecognizer.createSpeechRecognizer(this).apply { setRecognitionListener(listener) }
    }

    private fun listen() {
        if (mode == Mode.PAUSED) return
        val r = rec ?: run { createRecognizer(); rec } ?: return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.sttLang(this))
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        try {
            r.cancel()
            r.startListening(i)
        } catch (e: Exception) {
            restartSoon(1500, recreate = true)
        }
    }

    private fun restartSoon(delay: Long, recreate: Boolean = false) {
        if (restartPending) return
        restartPending = true
        main.postDelayed({
            restartPending = false
            if (mode == Mode.PAUSED) return@postDelayed
            if (recreate) createRecognizer()
            listen()
        }, delay)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onRmsChanged(rmsdB: Float) {
            if (mode == Mode.COMMAND) EvaService.instance?.panel?.level(rmsdB)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
            when (mode) {
                Mode.COMMAND -> EvaService.instance?.panel?.partial(t)
                Mode.SPEAKING -> checkStop(listOf(t))
                else -> {}
            }
        }

        override fun onResults(results: Bundle?) {
            val alts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            when (mode) {
                Mode.WAKE -> handleWake(alts)
                Mode.COMMAND -> {
                    val text = alts.firstOrNull().orEmpty().trim()
                    if (text.isBlank()) onMiss() else dispatch(stripWake(text))
                }
                Mode.SPEAKING -> if (!checkStop(alts)) restartSoon(150)
                Mode.PAUSED -> {}
            }
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                    if (mode == Mode.COMMAND) onMiss() else restartSoon(250)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> restartSoon(1200, recreate = true)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    Toast.makeText(this@WakeService, "EVA: mic permission do", Toast.LENGTH_LONG).show()
                    stopSelf()
                }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER ->
                    restartSoon(3000, recreate = true)
                else -> restartSoon(800, recreate = true)
            }
        }
    }

    // ---------------------------------------------------------------- logic

    private fun stripWake(s: String): String {
        val m = wakeRe.find(s) ?: return s.trim()
        val rest = s.substring(m.range.last + 1).trim(' ', ',', '.', '!', '?')
        return if (rest.isEmpty()) s.trim() else rest
    }

    /** True (and EVA stops talking) if a short utterance contains a stop word. */
    private fun checkStop(alts: List<String>): Boolean {
        for (a in alts) {
            // short utterances only, so EVA's own voice picked up by the mic doesn't stop her
            if (a.length < 30 && stopRe.containsMatchIn(a)) {
                main.post { EvaService.instance?.stopTask() }
                return true
            }
        }
        return false
    }

    private fun handleWake(alts: List<String>) {
        for (alt in alts) {
            val m = wakeRe.find(alt) ?: continue
            val rest = alt.substring(m.range.last + 1).trim(' ', ',', '.', '!', '?')
            if (rest.length >= 3) dispatch(rest) else enterCommand(false)
            return
        }
        restartSoon(150)
    }

    private fun dispatch(command: String) {
        mode = Mode.PAUSED
        try { rec?.cancel() } catch (_: Exception) {}
        val eva = EvaService.instance
        if (eva == null) {
            Toast.makeText(this, "EVA: Accessibility service ON karo (EVA app kholo)", Toast.LENGTH_LONG).show()
            mode = Mode.WAKE
            listen()
            return
        }
        eva.runCommand(command)
    }

    fun enterCommandFromUi() {
        main.post { enterCommand(false) }
    }

    private fun enterCommand(follow: Boolean) {
        val eva = EvaService.instance
        if (eva == null) {
            Toast.makeText(this, "EVA: Accessibility service ON karo (EVA app kholo)", Toast.LENGTH_LONG).show()
            mode = Mode.WAKE
            listen()
            return
        }
        mode = Mode.COMMAND
        followUp = follow
        misses = 0
        eva.panel.listening()
        listen()
    }

    private fun onMiss() {
        misses++
        if (misses >= 2) exitToWake() else listen()
    }

    /** Back to waiting for "Hey EVA"; panel goes away. */
    fun exitToWake() {
        main.post {
            mode = Mode.WAKE
            EvaService.instance?.panel?.close()
            restartSoon(400)
        }
    }

    /** Called when EVA has finished answering. */
    fun afterReply() {
        main.post {
            if (Prefs.convMode(this) && EvaService.instance?.isLocked() == false) enterCommand(true) else exitToWake()
        }
    }

    fun pauseForTask() {
        main.post {
            mode = Mode.PAUSED
            try { rec?.cancel() } catch (_: Exception) {}
        }
    }

    /** EVA started speaking: listen for STOP so the user can interrupt. */
    fun startBargeIn() {
        main.post {
            if (!Prefs.bargeIn(this)) return@post
            if (mode == Mode.PAUSED || mode == Mode.SPEAKING) {
                mode = Mode.SPEAKING
                listen()
            }
        }
    }

    fun cancelListening() {
        main.post {
            mode = Mode.WAKE
            restartSoon(300)
        }
    }
}
