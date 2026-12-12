package com.friday.ai

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Floating EVA bubble (tap = talk, long-press = stop), live status pill with STOP button,
 * and the confirmation popup for risky actions. Drawn as an accessibility overlay, so no extra permission.
 */
class Overlay(private val svc: EvaService) {
    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private lateinit var bubble: TextView
    private lateinit var status: TextView
    private lateinit var stopBtn: TextView
    private lateinit var params: WindowManager.LayoutParams
    private var pulse: ObjectAnimator? = null
    private var token = 0

    private fun dp(v: Int) = (v * svc.resources.displayMetrics.density).toInt()

    fun show() {
        if (root != null) return
        bubble = TextView(svc).apply {
            text = "E"
            textSize = 22f
            setTextColor(Ui.BG)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = Ui.oval(Ui.TEAL, dp(2), Color.WHITE)
            elevation = dp(6).toFloat()
            visibility = View.GONE // EVA is voice-only: no floating bubble
        }
        status = TextView(svc).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxWidth = dp(230)
            maxLines = 3
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = Ui.round(0xEE0B1214.toInt(), dp(16).toFloat(), dp(1), Ui.TEAL)
            visibility = View.GONE
        }
        stopBtn = TextView(svc).apply {
            text = "STOP"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = Ui.round(Ui.RED, dp(16).toFloat())
            visibility = View.GONE
            setOnClickListener { svc.stopTask() }
        }
        val r = LinearLayout(svc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            addView(bubble, LinearLayout.LayoutParams(dp(50), dp(50)))
            addView(status, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
            addView(stopBtn, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = dp(90)
        }
        bubble.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0
            var sy = 0
            var tx = 0f
            var ty = 0f
            var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        sx = params.x; sy = params.y; tx = e.rawX; ty = e.rawY; moved = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - tx
                        val dy = e.rawY - ty
                        if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                        if (moved) {
                            params.x = sx + dx.toInt()
                            params.y = sy + dy.toInt()
                            try { wm.updateViewLayout(root, params) } catch (_: Exception) {}
                        }
                    }
                    MotionEvent.ACTION_UP -> if (!moved) {
                        if (e.eventTime - e.downTime > 600) svc.stopTask() else svc.openAppAndListen()
                    }
                }
                return true
            }
        })
        wm.addView(r, params)
        root = r
    }

    fun hide() {
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null
    }

    /** Busy status with STOP button. */
    fun setStatus(text: String) {
        main.post {
            if (root == null) return@post
            token++
            status.text = text
            status.visibility = View.VISIBLE
            stopBtn.visibility = View.VISIBLE
            setPulse(true)
        }
    }

    /** Hide the status pill + STOP button. */
    fun clear() {
        main.post {
            if (root == null) return@post
            token++
            status.visibility = View.GONE
            stopBtn.visibility = View.GONE
            setPulse(false)
        }
    }

    /** Show EVA's final reply for a few seconds. */
    fun flash(text: String) {
        main.post {
            if (root == null) return@post
            token++
            val t = token
            status.text = text.take(180)
            status.visibility = View.VISIBLE
            stopBtn.visibility = View.GONE
            setPulse(false)
            main.postDelayed({ if (token == t) status.visibility = View.GONE }, 7000)
        }
    }

    fun listening(on: Boolean) {
        main.post {
            if (root == null) return@post
            bubble.background = Ui.oval(if (on) Ui.PURPLE else Ui.TEAL, dp(2), Color.WHITE)
        }
    }

    private fun setPulse(on: Boolean) {
        pulse?.cancel()
        bubble.alpha = 1f
        if (on) {
            pulse = ObjectAnimator.ofFloat(bubble, "alpha", 1f, 0.35f).apply {
                duration = 600
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                start()
            }
        }
    }

    /** Yes/No popup. Returns false if the user says no or ignores it for 60 s. */
    suspend fun confirm(question: String): Boolean = withContext(Dispatchers.Main) {
        withTimeoutOrNull(60_000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                svc.speaker.speak(question)
                val wrap = FrameLayout(svc).apply { setPadding(dp(20), 0, dp(20), 0) }
                val card = LinearLayout(svc).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(18), dp(20), dp(16))
                    background = Ui.round(Ui.CARD, dp(22).toFloat(), dp(1), Ui.TEAL)
                }
                card.addView(TextView(svc).apply {
                    text = "EVA permission maang rahi hai"
                    setTextColor(Ui.TEAL)
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                })
                card.addView(TextView(svc).apply {
                    text = question
                    setTextColor(Color.WHITE)
                    textSize = 18f
                    setPadding(0, dp(8), 0, dp(16))
                })
                val row = LinearLayout(svc).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
                val no = TextView(svc).apply {
                    text = "Nahi"
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    setPadding(dp(22), dp(10), dp(22), dp(10))
                    background = Ui.round(0x00000000, dp(20).toFloat(), dp(1), Color.WHITE)
                }
                val yes = TextView(svc).apply {
                    text = "Haan, karo"
                    setTextColor(Ui.BG)
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(22), dp(10), dp(22), dp(10))
                    background = Ui.round(Ui.TEAL, dp(20).toFloat())
                }
                row.addView(no)
                row.addView(yes, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(12) })
                card.addView(row)
                wrap.addView(card)

                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.CENTER
                    dimAmount = 0.6f
                }
                var done = false
                val finish = { ok: Boolean ->
                    if (!done) {
                        done = true
                        try { wm.removeView(wrap) } catch (_: Exception) {}
                        if (cont.isActive) cont.resume(ok)
                    }
                }
                yes.setOnClickListener { finish(true) }
                no.setOnClickListener { finish(false) }
                cont.invokeOnCancellation { main.post { if (!done) { done = true; try { wm.removeView(wrap) } catch (_: Exception) {} } } }
                wm.addView(wrap, lp)
            }
        } ?: false
    }
}
