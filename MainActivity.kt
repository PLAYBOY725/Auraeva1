package com.friday.ai

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.lang.ref.WeakReference

/**
 * EVA has no home screen: opening the app just starts listening (voice panel over your screen).
 * Only the first time (or when something is missing) it shows this small setup page.
 */
class MainActivity : Activity() {
    companion object {
        var current: WeakReference<MainActivity>? = null
    }

    @Volatile var isResumedNow = false
    private var built = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun micOk() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun ready() = EvaService.instance != null && Prefs.activeKey(this).isNotBlank() && micOk()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        ChatLog.init(this)
        if (handleLaunch(intent)) return
        buildUi()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleLaunch(intent)) return
        buildUi()
    }

    /** Returns true if the activity finished itself (ready -> just start listening). */
    private fun handleLaunch(i: Intent?): Boolean {
        val wantSettings = i?.getBooleanExtra("settings", false) == true
        if (!wantSettings && ready()) {
            activate()
            finish()
            return true
        }
        return false
    }

    private fun activate() {
        WakeService.pendingCommand = true
        val w = WakeService.instance
        if (w != null) w.enterCommandFromUi().also { WakeService.pendingCommand = false }
        else WakeService.start(this)
    }

    override fun onResume() {
        super.onResume()
        isResumedNow = true
        if (built && !isFinishing) buildUi()
    }

    override fun onPause() {
        isResumedNow = false
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (micOk()) WakeService.start(this)
        buildUi()
    }

    // ---------------------------------------------------------------- UI helpers

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(label: String, filled: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(if (filled) Ui.BG else Ui.TEAL)
        setPadding(dp(18), dp(10), dp(18), dp(10))
        background = if (filled) Ui.round(Ui.TEAL, dp(22).toFloat()) else Ui.round(0, dp(22).toFloat(), dp(2), Ui.TEAL)
        setOnClickListener { onClick() }
    }

    private fun card(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = Ui.round(Ui.CARD, dp(18).toFloat())
        views.forEach { addView(it) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }
    }

    private fun step(ok: Boolean, title: String, hint: String, action: String?, onClick: () -> Unit): View {
        val head = text((if (ok) "✓  " else "✗  ") + title, 15f, if (ok) Ui.TEAL else Color.WHITE, true)
        val sub = text(hint, 12f, Ui.MUTED).apply { setPadding(0, dp(4), 0, dp(8)) }
        val v = ArrayList<View>()
        v.add(head); v.add(sub)
        if (!ok && action != null) v.add(button(action, true, onClick))
        return card(*v.toTypedArray())
    }

    private fun field(hint: String, key: String, def: String, secret: Boolean = false) = EditText(this).apply {
        setText(Prefs.get(this@MainActivity, key, def))
        setHint(hint)
        setTextColor(Color.WHITE)
        setHintTextColor(Ui.MUTED)
        textSize = 14f
        setSingleLine()
        inputType = if (secret) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT
        background = Ui.round(0xFF16282A.toInt(), dp(12).toFloat())
        setPadding(dp(12), dp(10), dp(12), dp(10))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                Prefs.put(this@MainActivity, key, s?.toString() ?: "")
            }
        })
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
    }

    private fun toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        var state = on
        val t = TextView(this)
        fun paint() {
            t.text = (if (state) "●  " else "○  ") + label
            t.setTextColor(if (state) Ui.TEAL else Ui.MUTED)
        }
        t.textSize = 14f
        t.setPadding(0, dp(8), 0, dp(8))
        paint()
        t.setOnClickListener { state = !state; onChange(state); paint() }
        return t
    }

    // ---------------------------------------------------------------- setup screen

    private fun buildUi() {
        built = true
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(48), dp(20), dp(40))
        }
        root.addView(text("EVA", 34f, Color.WHITE, true))
        root.addView(text("Setup — sirf ek baar", 14f, Ui.MUTED))

        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val accOn = EvaService.instance != null
        val notifOn = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")?.contains(packageName) == true
        val batOk = pm.isIgnoringBatteryOptimizations(packageName)

        root.addView(step(micOk(), "Mic + contacts + notification permission", "EVA ko sunne ke liye.", "Allow") {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS), 1
            )
        })
        root.addView(step(accOn, "Accessibility: EVA", "Settings > Accessibility > Installed apps > EVA > ON. Agar toggle grey hai: Settings > Apps > EVA > ⋮ (3 dot) > 'Allow restricted settings', phir dobara try karo.", "Open settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(step(notifOn, "Notification access (optional)", "Notifications padhne aur summary ke liye.", "Open settings") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        root.addView(step(batOk, "Battery: Unrestricted", "Taaki EVA background me band na ho. Realme: Settings > Battery > EVA > Allow background activity + Auto-launch ON.", "Allow") {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })

        // Brain
        val provider = Prefs.provider(this)
        val claudeBtn = button("Claude", provider == "claude") {}
        val geminiBtn = button("Gemini", provider == "gemini") {}
        claudeBtn.setOnClickListener { Prefs.put(this, "provider", "claude"); buildUi() }
        geminiBtn.setOnClickListener { Prefs.put(this, "provider", "gemini"); buildUi() }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(claudeBtn)
            addView(geminiBtn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })
        }
        val brain = ArrayList<View>()
        brain.add(text("EVA ka dimaag (AI)", 15f, Color.WHITE, true))
        brain.add(row.apply { setPadding(0, dp(8), 0, 0) })
        if (provider == "claude") {
            brain.add(field("Claude API key (sk-ant-...)", "claude_key", "", true))
            brain.add(field("Model", "claude_model", Prefs.DEFAULT_CLAUDE_MODEL))
            brain.add(text("Key: console.anthropic.com > API keys", 11f, Ui.MUTED).apply { setPadding(0, dp(6), 0, 0) })
        } else {
            brain.add(field("Gemini API key (AIza...)", "gemini_key", "", true))
            brain.add(field("Model", "gemini_model", Prefs.DEFAULT_GEMINI_MODEL))
            brain.add(text("Key: aistudio.google.com > Get API key (free tier)", 11f, Ui.MUTED).apply { setPadding(0, dp(6), 0, 0) })
        }
        root.addView(card(*brain.toTypedArray()))

        // Personal
        root.addView(card(
            text("Tum aur awaaz", 15f, Color.WHITE, true),
            field("Tumhara naam", "user_name", "Boss"),
            field("Bolne ki language (hi-IN / en-IN)", "stt_lang", "hi-IN"),
            field("EVA ki awaaz language (en-IN / hi-IN)", "tts_lang", "en-IN"),
            toggle("EVA bolkar jawab de", Prefs.ttsOn(this)) { Prefs.putBool(this, "tts_on", it) },
            toggle("Jawab ke baad follow-up sune (bina 'Hey EVA' ke)", Prefs.convMode(this)) { Prefs.putBool(this, "conv_mode", it) },
            toggle("Bolte waqt 'STOP' / 'ruko' bolke EVA ko rok sako", Prefs.bargeIn(this)) { Prefs.putBool(this, "barge_in", it) }
        ))

        // Memory
        val mem = Prefs.memories(this)
        root.addView(card(
            text("EVA ki memory (${mem.size})", 15f, Color.WHITE, true),
            text(if (mem.isEmpty()) "Abhi kuch nahi. Bolo: 'Hey EVA, yaad rakh ...'" else mem.joinToString("\n") { "• $it" }, 12f, Ui.MUTED)
                .apply { setPadding(0, dp(6), 0, dp(8)) },
            button("Memory clear karo") { Prefs.setMemories(this, emptyList()); buildUi() }
        ))

        val go = button("EVA shuru karo", true) {
            if (!micOk()) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS), 1)
            } else if (Prefs.activeKey(this).isBlank()) {
                android.widget.Toast.makeText(this, "Pehle API key daalo", android.widget.Toast.LENGTH_SHORT).show()
            } else {
                WakeService.start(this)
                if (EvaService.instance == null) {
                    android.widget.Toast.makeText(this, "Ab Accessibility me EVA ON karo", android.widget.Toast.LENGTH_LONG).show()
                } else {
                    activate()
                    finish()
                }
            }
        }
        root.addView(go, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
        root.addView(
            text("Ek baar ready hone ke baad bas 'Hey EVA' bolo ya app icon dabao. Is page par wapas aane ke liye voice screen ka ⚙ dabao.", 11f, Ui.MUTED)
                .apply { setPadding(0, dp(12), 0, 0) }
        )

        val sv = ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            isFillViewport = true
            addView(root)
        }
        setContentView(sv)
    }
}
