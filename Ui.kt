package com.friday.ai

import android.graphics.drawable.GradientDrawable

object Ui {
    val TEAL = 0xFF2DD4BF.toInt()
    val TEAL_DEEP = 0xFF0F3D3E.toInt()
    val PURPLE = 0xFF8B5CF6.toInt()
    val PINK = 0xFFEC4899.toInt()
    val BG = 0xFF05090A.toInt()
    val CARD = 0xFF0E1719.toInt()
    val MUTED = 0xFF8FA9AC.toInt()
    val RED = 0xFFE5484D.toInt()

    fun round(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    fun oval(color: Int, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    fun lerpColor(a: Int, b: Int, f: Float): Int {
        val t = f.coerceIn(0f, 1f)
        val ar = (a shr 16) and 0xFF; val ag = (a shr 8) and 0xFF; val ab = a and 0xFF
        val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF
        val r = (ar + (br - ar) * t).toInt()
        val g = (ag + (bg - ag) * t).toInt()
        val bl = (ab + (bb - ab) * t).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
    }
}
