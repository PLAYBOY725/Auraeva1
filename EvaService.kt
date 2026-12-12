package com.friday.ai

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch

/** EVA's hands: the accessibility service that reads the screen and performs actions. */
class EvaService : AccessibilityService() {
    companion object {
        @Volatile var instance: EvaService? = null
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var overlay: Overlay
    lateinit var tools: PhoneTools
    lateinit var speaker: Speaker
    lateinit var panel: VoicePanel
    private var job: Job? = null
    private val main = Handler(Looper.getMainLooper())
    val history = ArrayDeque<Pair<String, String>>()
    @Volatile var lastAppPkg = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        ChatLog.init(this)
        speaker = Speaker(this)
        overlay = Overlay(this)
        panel = VoicePanel(this)
        tools = PhoneTools(this)
        try { overlay.show() } catch (_: Exception) {}
        instance = this
        // Bring the "Hey EVA" listener up (works after reboot once accessibility is on)
        WakeService.start(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = event.packageName?.toString() ?: return
        if (p == packageName || p == "com.android.systemui" || p.contains("inputmethod")) return
        lastAppPkg = p
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (instance === this) instance = null
        job?.cancel()
        try { panel.closeNow() } catch (_: Exception) {}
        try { overlay.hide() } catch (_: Exception) {}
        try { speaker.shutdown() } catch (_: Exception) {}
        scope.cancel()
    }

    fun isLocked(): Boolean = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    /** Run one voice/text command through the agent loop. */
    fun runCommand(text: String) {
        job?.cancel()
        speaker.stop()
        speaker.whenDone = null
        ChatLog.add("user", text)
        WakeService.instance?.pauseForTask()
        job = scope.launch {
            val me = coroutineContext.job
            ChatLog.setBusy(true)
            panel.thinking(text)
            overlay.setStatus("Soch rahi hoon…")
            val reply = try {
                Agent(this@EvaService).run(text)
            } catch (e: CancellationException) {
                overlay.clear()
                throw e
            } catch (e: Exception) {
                "Gadbad ho gayi: ${e.message ?: e.javaClass.simpleName}"
            }
            ChatLog.add("friday", reply)
            overlay.clear()
            history.addLast(text to reply.take(300))
            while (history.size > 10) history.removeFirst()
            if (job === me) ChatLog.setBusy(false)
            panel.speaking(reply)
            val spoken = Prefs.ttsOn(this@EvaService)
            speaker.whenDone = { main.postDelayed({ afterReply() }, 700) }
            // If TTS is off, give the user time to read the text on screen
            if (!spoken) speaker.whenDone = { main.postDelayed({ afterReply() }, (2000 + reply.length * 40L).coerceAtMost(9000)) }
            WakeService.instance?.startBargeIn()
            speaker.speak(reply)
        }
    }

    private fun afterReply() {
        val w = WakeService.instance
        if (w != null) w.afterReply() else panel.close()
    }

    fun stopTask() {
        job?.cancel()
        speaker.stop()
        speaker.whenDone = null
        ChatLog.setBusy(false)
        overlay.clear()
        panel.close()
        WakeService.instance?.exitToWake()
    }

    fun openAppAndListen() {
        WakeService.start(this)
        WakeService.instance?.enterCommandFromUi()
    }
}
