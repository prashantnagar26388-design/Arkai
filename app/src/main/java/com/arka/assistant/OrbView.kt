package com.arka.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

enum class OrbState { IDLE, LISTENING, THINKING, SPEAKING }

/** The glowing Arka orb. Pulses softly when idle, brightly while listening, spins while thinking, ripples while speaking. */
class OrbView(ctx: Context) : View(ctx) {
    var state: OrbState = OrbState.IDLE
    var caption: String = ""
        set(v) {
            if (field != v) { field = v; layout = null }
        }

    private var layout: StaticLayout? = null
    private var layoutWidth = 0
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 16f * resources.displayMetrics.scaledDensity
        setShadowLayer(8f, 0f, 0f, Color.BLACK)
    }

    private fun withAlpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)

    private fun colors(): IntArray = when (state) {
        OrbState.IDLE -> intArrayOf(0xFF2B6BFF.toInt(), 0xFF35C8FF.toInt())
        OrbState.LISTENING -> intArrayOf(0xFF00A8FF.toInt(), 0xFF8CF3FF.toInt())
        OrbState.THINKING -> intArrayOf(0xFF8A5BFF.toInt(), 0xFFD0A8FF.toInt())
        OrbState.SPEAKING -> intArrayOf(0xFF14D6A0.toInt(), 0xFF9CFFE0.toInt())
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val t = (SystemClock.uptimeMillis() % 100000L) / 1000f
        val w = width.toFloat()
        val h = height.toFloat()
        val captionH = if (caption.isBlank()) 0f else h * 0.30f
        val cx = w / 2f
        val cy = (h - captionH) / 2f
        val base = min(w, h - captionH) * 0.19f

        val pulse = when (state) {
            OrbState.IDLE -> 0.04f * sin(t * 1.6f)
            OrbState.LISTENING -> 0.09f * sin(t * 5f) + 0.05f * sin(t * 9.3f)
            OrbState.THINKING -> 0.05f * sin(t * 3f)
            OrbState.SPEAKING -> 0.11f * abs(sin(t * 7f)) + 0.07f * sin(t * 12.7f) + 0.05f
        }
        val r = base * (1f + pulse)
        val col = colors()
        val c1 = col[0]
        val c2 = col[1]

        val glowR = r * (if (state == OrbState.IDLE) 2.1f else 2.7f)
        glow.shader = RadialGradient(
            cx, cy, glowR,
            intArrayOf(withAlpha(c2, if (state == OrbState.IDLE) 80 else 170), withAlpha(c1, 45), 0),
            floatArrayOf(0.25f, 0.6f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, glowR, glow)

        core.shader = RadialGradient(
            cx - r * 0.25f, cy - r * 0.3f, r * 1.25f,
            intArrayOf(Color.WHITE, c2, c1), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r, core)

        when (state) {
            OrbState.THINKING -> {
                ring.strokeWidth = r * 0.12f
                ring.color = withAlpha(c2, 230)
                val rr = r * 1.5f
                val rect = RectF(cx - rr, cy - rr, cx + rr, cy + rr)
                val start = (t * 260f) % 360f
                c.drawArc(rect, start, 90f, false, ring)
                c.drawArc(rect, start + 180f, 60f, false, ring)
            }
            OrbState.LISTENING, OrbState.SPEAKING -> {
                val speed = if (state == OrbState.LISTENING) 4f else 6f
                ring.strokeWidth = r * 0.06f
                ring.color = withAlpha(c2, (170 * (0.5f + 0.5f * sin(t * speed))).toInt())
                c.drawCircle(cx, cy, r * (1.55f + 0.18f * sin(t * speed)), ring)
            }
            OrbState.IDLE -> {}
        }

        if (captionH > 0f) {
            val wanted = (w * 0.9f).toInt()
            if (layout == null || layoutWidth != wanted) {
                layoutWidth = wanted
                layout = StaticLayout.Builder.obtain(caption, 0, caption.length, textPaint, wanted)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(3)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
            c.save()
            c.translate(w * 0.05f, h - captionH + 6f)
            layout?.draw(c)
            c.restore()
        }
        postInvalidateOnAnimation()
    }
}

/** Siri-style pop-up orb that floats over other apps (needs "Display over other apps"). */
class OrbOverlay(private val ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dp = ctx.resources.displayMetrics.density
    private var view: OrbView? = null

    fun show(state: OrbState, caption: String) {
        if (!Settings.canDrawOverlays(ctx)) return
        if (view == null) {
            val v = OrbView(ctx)
            val lp = WindowManager.LayoutParams(
                (320 * dp).toInt(), (340 * dp).toInt(),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            lp.y = (24 * dp).toInt()
            try { wm.addView(v, lp); view = v } catch (_: Exception) { return }
        }
        view?.state = state
        view?.caption = caption
    }

    fun hide() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
    }
}
