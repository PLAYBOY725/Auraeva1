package com.friday.ai

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The transparent "Voice" screen that floats over the home screen / any app:
 * particle orb, "Kaise help karun?", waveform, See text / Cancel voice.
 */
class VoicePanel(private val svc: EvaService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private lateinit var orb: OrbView
    private lateinit var wave: WaveView
    private lateinit var title: TextView
    private lateinit var statusTv: TextView
    private lateinit var textTv: TextView
    private lateinit var seeBtn: TextView
    private var showText = false
    private var heard = ""
    private var answer = ""

    val isOpen get() = root != null

    private fun dp(v: Int) = (v * svc.resources.displayMetrics.density).toInt()

    private fun build(): FrameLayout {
        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x33000000, 0xB3051012.toInt(), 0xF2041012.toInt())
        )
        val r = FrameLayout(svc).apply { background = bg }

        val col = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(56), dp(24), dp(28))
        }
        val top = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(svc).apply {
            text = "EVA"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.2f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(TextView(svc).apply {
            text = "⚙"
            textSize = 22f
            setTextColor(Ui.MUTED)
            setPadding(dp(12), dp(4), dp(4), dp(4))
            setOnClickListener {
                cancel()
                svc.startActivity(Intent(svc, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("settings", true))
            }
        })
        col.addView(top)

        title = TextView(svc).apply {
            text = "Kaise help\nkarun, ${Prefs.userName(svc)}?"
            setTextColor(Color.WHITE)
            textSize = 30f
            setLineSpacing(0f, 1.05f)
            setPadding(0, dp(18), 0, 0)
        }
        col.addView(title)

        orb = OrbView(svc)
        col.addView(orb, LinearLayout.LayoutParams(-1, 0, 1f))

        val card = LinearLayout(svc).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
            background = GradientDrawable(
                GradientDrawable.Orientation.BL_TR,
                intArrayOf(0xE60D1416.toInt(), 0xE6123A3B.toInt())
            ).apply { cornerRadius = dp(26).toFloat() }
        }
        wave = WaveView(svc)
        card.addView(wave, LinearLayout.LayoutParams(dp(150), dp(56)))
        statusTv = TextView(svc).apply {
            setTextColor(0xFFCFE3E4.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(6))
        }
        card.addView(statusTv)
        textTv = TextView(svc).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            maxLines = 8
            visibility = View.GONE
            setPadding(0, dp(4), 0, dp(8))
        }
        card.addView(textTv)

        val row = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        seeBtn = pill("See text", Ui.TEAL) { showText = !showText; refreshText() }
        row.addView(seeBtn)
        row.addView(pill("Cancel voice", Color.WHITE) { cancel() }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(14) })
        card.addView(row, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        col.addView(card, LinearLayout.LayoutParams(-1, -2))

        r.addView(col, FrameLayout.LayoutParams(-1, -1))
        return r
    }

    private fun pill(label: String, color: Int, onClick: () -> Unit) = TextView(svc).apply {
        text = label
        setTextColor(color)
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(22), dp(10), dp(22), dp(10))
        background = Ui.round(0x00000000, dp(22).toFloat(), dp(2), color)
        setOnClickListener { onClick() }
    }

    private fun refreshText() {
        seeBtn.text = if (showText) "Hide text" else "See text"
        val s = buildString {
            if (heard.isNotEmpty()) append("“").append(heard).append("”")
            if (answer.isNotEmpty()) { if (isNotEmpty()) append("\n\n"); append(answer) }
        }
        textTv.text = s
        textTv.visibility = if (showText && s.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun ensureOpen() {
        if (root != null) return
        val r = build()
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm.addView(r, lp)
            root = r
            r.alpha = 0f
            r.animate().alpha(1f).setDuration(220).start()
        } catch (_: Exception) {
        }
    }

    // ---------------------------------------------------------------- states

    fun listening() = main.post {
        ensureOpen()
        if (root == null) return@post
        heard = ""; answer = ""
        orb.mode = 0; wave.active = true
        statusTv.text = "EVA sun rahi hai…"
        refreshText()
    }

    fun level(rmsDb: Float) = main.post {
        if (root == null) return@post
        val l = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)
        orb.level = l; wave.level = l
    }

    fun partial(text: String) = main.post {
        if (root == null) return@post
        heard = text
        statusTv.text = text.takeLast(60)
        refreshText()
    }

    fun thinking(command: String) = main.post {
        ensureOpen()
        if (root == null) return@post
        heard = command; answer = ""
        orb.mode = 1; wave.active = false
        statusTv.text = "Soch rahi hoon…"
        refreshText()
    }

    fun speaking(reply: String) = main.post {
        ensureOpen()
        if (root == null) return@post
        answer = reply
        orb.mode = 2; wave.active = true; wave.level = 0.5f
        statusTv.text = "EVA bol rahi hai…"
        refreshText()
    }

    fun message(text: String) = main.post {
        ensureOpen()
        if (root == null) return@post
        orb.mode = 3; wave.active = false
        statusTv.text = text
    }

    /** Panel closes but any running task keeps going. */
    fun close() = main.post {
        val r = root ?: return@post
        root = null
        r.animate().alpha(0f).setDuration(180).withEndAction { try { wm.removeView(r) } catch (_: Exception) {} }.start()
    }

    /** Close immediately (before screen actions / screenshots). */
    fun closeNow() {
        val r = root ?: return
        root = null
        try { wm.removeView(r) } catch (_: Exception) {}
    }

    private fun cancel() {
        WakeService.instance?.cancelListening()
        svc.stopTask()
        close()
    }
}
