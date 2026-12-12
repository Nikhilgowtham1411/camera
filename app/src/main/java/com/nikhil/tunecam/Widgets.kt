package com.nikhil.tunecam

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

private fun View.dpf(v: Float): Float = v * resources.displayMetrics.density

class GridView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(110, 255, 255, 255)
        strokeWidth = dpf(0.8f)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 1..2) {
            canvas.drawLine(w * i / 3f, 0f, w * i / 3f, h, p)
            canvas.drawLine(0f, h * i / 3f, w, h * i / 3f, p)
        }
    }
}

class IconView(c: Context, val type: Int) : View(c) {
    companion object {
        const val FLASH = 0
        const val GRID = 1
        const val SWITCH = 2
    }

    /** FLASH: 0 off, 1 auto, 2 on. GRID: 0 off, 1 on. */
    var state = 0
        set(v) { field = v; invalidate() }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val sz = minOf(width, height).toFloat()
        canvas.save()
        canvas.translate((width - sz) / 2f, (height - sz) / 2f)
        val k = sz / 24f
        canvas.scale(k, k)
        stroke.strokeWidth = 1.8f
        when (type) {
            FLASH -> {
                val on = state == 2
                val col = if (on) Color.parseColor("#FFD54F") else Color.WHITE
                stroke.color = col
                fill.color = col
                val path = Path().apply {
                    moveTo(13f, 2.5f); lineTo(5.5f, 13f); lineTo(11f, 13f)
                    lineTo(10f, 21.5f); lineTo(18.5f, 10.5f); lineTo(13f, 10.5f); close()
                }
                if (on) canvas.drawPath(path, fill) else canvas.drawPath(path, stroke)
                if (state == 0) canvas.drawLine(3.5f, 3.5f, 20.5f, 20.5f, stroke)
                if (state == 1) {
                    text.textSize = 9f
                    canvas.drawText("A", 19f, 20f, text)
                }
            }
            GRID -> {
                stroke.color = if (state == 1) Color.parseColor("#FFD54F") else Color.WHITE
                canvas.drawRoundRect(RectF(3.5f, 3.5f, 20.5f, 20.5f), 2f, 2f, stroke)
                canvas.drawLine(9.2f, 3.5f, 9.2f, 20.5f, stroke)
                canvas.drawLine(14.8f, 3.5f, 14.8f, 20.5f, stroke)
                canvas.drawLine(3.5f, 9.2f, 20.5f, 9.2f, stroke)
                canvas.drawLine(3.5f, 14.8f, 20.5f, 14.8f, stroke)
            }
            SWITCH -> {
                stroke.color = Color.WHITE
                fill.color = Color.WHITE
                val r = RectF(4f, 4f, 20f, 20f)
                canvas.drawArc(r, 200f, 130f, false, stroke)
                canvas.drawArc(r, 20f, 130f, false, stroke)
                arrow(canvas, 330f)
                arrow(canvas, 150f)
            }
        }
        canvas.restore()
    }

    private fun arrow(canvas: Canvas, deg: Float) {
        val a = Math.toRadians(deg.toDouble())
        val px = 12f + 8f * cos(a).toFloat()
        val py = 12f + 8f * sin(a).toFloat()
        val tx = -sin(a).toFloat()
        val ty = cos(a).toFloat()
        val nx = cos(a).toFloat()
        val ny = sin(a).toFloat()
        val path = Path().apply {
            moveTo(px + tx * 3.6f, py + ty * 3.6f)
            lineTo(px + nx * 2.8f, py + ny * 2.8f)
            lineTo(px - nx * 2.8f, py - ny * 2.8f)
            close()
        }
        canvas.drawPath(path, fill)
    }
}

class ShutterView(c: Context) : View(c) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = dpf(4f)
    }
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var down = false

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(width, height) / 2f - dpf(3f)
        canvas.drawCircle(cx, cy, r, ring)
        canvas.drawCircle(cx, cy, (r - dpf(7f)) * (if (down) 0.86f else 1f), inner)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = true; invalidate(); return true }
            MotionEvent.ACTION_UP -> {
                down = false
                invalidate()
                if (e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat()) performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> { down = false; invalidate(); return true }
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean = super.performClick()
}

class ChipView(c: Context, val look: Look) : View(c) {
    var sel = false
        set(v) { field = v; invalidate() }

    private val circle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dpf(11.5f)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = dpf(36f)
        val r = dpf(25f)
        circle.shader = LinearGradient(cx - r, cy - r, cx + r, cy + r, look.swatchA, look.swatchB, Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, circle)
        ring.strokeWidth = if (sel) dpf(2.6f) else dpf(1f)
        ring.color = if (sel) Color.WHITE else Color.argb(90, 255, 255, 255)
        canvas.drawCircle(cx, cy, r + dpf(4f), ring)
        label.color = if (sel) Color.WHITE else Color.argb(190, 255, 255, 255)
        label.typeface = if (sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        canvas.drawText(look.label, cx, cy + r + dpf(20f), label)
    }
}

/** Focus ring with a small vertical exposure (sun) slider. */
class FocusView(c: Context) : View(c) {
    var cx = 0f
    var cy = 0f
    var evNorm = 0.5f
    var active = false

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeWidth = dpf(2f)
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 255, 255)
        strokeWidth = dpf(1.5f)
    }
    private val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FFD54F") }

    fun showAt(x: Float, y: Float, norm: Float) {
        cx = x
        cy = y
        evNorm = norm
        active = true
        invalidate()
    }

    fun hideNow() {
        active = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!active) return
        canvas.drawCircle(cx, cy, dpf(34f), ring)
        val sx = if (cx + dpf(90f) > width) cx - dpf(62f) else cx + dpf(62f)
        val half = dpf(56f)
        canvas.drawLine(sx, cy - half, sx, cy + half, line)
        val sy = cy + (0.5f - evNorm) * 2f * half
        canvas.drawCircle(sx, sy, dpf(7f), sun)
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            val r1 = dpf(10f)
            val r2 = dpf(14f)
            canvas.drawLine(
                sx + r1 * cos(a).toFloat(), sy + r1 * sin(a).toFloat(),
                sx + r2 * cos(a).toFloat(), sy + r2 * sin(a).toFloat(), sun.apply { strokeWidth = dpf(1.6f) }
            )
        }
    }
}
