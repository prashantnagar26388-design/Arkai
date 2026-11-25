package com.arka.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageView
import kotlin.math.abs

/** Small floating Arka ball over other apps. Tap = talk to Arka, drag = move it (it snaps to the nearest screen edge). */
class BubbleOverlay(private val ctx: Context, private val onTap: () -> Unit) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dp = ctx.resources.displayMetrics.density
    private var view: ImageView? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (view != null) return
        if (!Settings.canDrawOverlays(ctx)) return
        val size = (58 * dp).toInt()
        val sw = ctx.resources.displayMetrics.widthPixels
        val sh = ctx.resources.displayMetrics.heightPixels
        val v = ImageView(ctx).apply {
            setImageResource(R.drawable.arka_ball)
            scaleType = ImageView.ScaleType.FIT_CENTER
            alpha = 0.95f
        }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val sx = Store.bubbleX(ctx)
        val sy = Store.bubbleY(ctx)
        lp.x = if (sx >= 0) sx.coerceIn(0, sw - size) else sw - size
        lp.y = if (sy >= 0) sy.coerceIn(0, sh - size) else (sh * 0.4f).toInt()

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragging = false
        val slop = 8 * dp
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        lp.x = (startX + dx).toInt().coerceIn(0, sw - size)
                        lp.y = (startY + dy).toInt().coerceIn(0, sh - size)
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        lp.x = if (lp.x + size / 2 < sw / 2) 0 else sw - size
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                        Store.setBubblePos(ctx, lp.x, lp.y)
                    } else {
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }
        try { wm.addView(v, lp); view = v } catch (_: Exception) {}
    }

    fun hide() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
    }
}
