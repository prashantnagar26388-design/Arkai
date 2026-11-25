package com.arka.assistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

/** Lets Arka read (and screenshot) the screen, but only when you ask "what is this?". Turn it on in Android Accessibility settings. */
class ArkaAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    companion object { @Volatile var instance: ArkaAccessibilityService? = null }
}

data class Screen(val app: String, val text: String, val imageB64: String?)
class ScreenResult(val screen: Screen?, val problem: String?)

object ScreenIntent {
    private val ASK = Regex(
        "(this screen|my screen|on screen|on the screen|screen par|screen pe|is screen|ye kya hai|yeh kya hai|ye kya likha|kya likha hai|isko samjha|ise samjha|explain this|what is this|what's this|what does this say|read this|padh ke sunao|isko padh|ise padh|translate this|is this real|is this fake|scam hai|fraud hai|kya ye sahi hai)",
        RegexOption.IGNORE_CASE
    )
    private val PIC = Regex("(picture|photo|image|video|meme|dikh raha|dekh ke|look at)", RegexOption.IGNORE_CASE)
    fun wantsScreen(text: String) = ASK.containsMatchIn(text)
    fun wantsPicture(text: String) = PIC.containsMatchIn(text)
}

object ScreenReader {
    // Banking, payment and password apps are never read.
    private val SENSITIVE = Regex("bank|upi|paytm|phonepe|gpay|googlepay|wallet|authenticator|bitwarden|keepass|lastpass|1password|password|sbi|hdfc|icici|axis|kotak|paisa|bhim", RegexOption.IGNORE_CASE)

    fun enabled(): Boolean = ArkaAccessibilityService.instance != null

    suspend fun capture(ctx: Context, wantPicture: Boolean): ScreenResult {
        val svc = ArkaAccessibilityService.instance
            ?: return ScreenResult(null, "I need your permission to see the screen. Open Arka Setup, step 6, and turn on Arka screen helper.")
        val root = svc.rootInActiveWindow ?: return ScreenResult(null, "I can't see the screen right now. Try again in a second.")
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg == ctx.packageName) return ScreenResult(null, "I am the app on screen right now. Open what you want explained, then call me.")
        if (SENSITIVE.containsMatchIn(pkg)) return ScreenResult(null, "That looks like a banking or password app, so I won't read it. Safety first.")

        val text = withContext(Dispatchers.Default) {
            val sb = StringBuilder()
            walk(root, sb, 0)
            sb.toString()
        }
        var image: String? = null
        if ((wantPicture || text.trim().length < 150) && Build.VERSION.SDK_INT >= 30) image = shot(svc)
        if (text.isBlank() && image == null) return ScreenResult(null, "I could not read anything on this screen.")
        return ScreenResult(Screen(appLabel(ctx, pkg), text.take(5000), image), null)
    }

    private fun appLabel(ctx: Context, pkg: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun walk(n: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (n == null || depth > 40 || sb.length > 6000) return
        if (n.isPassword) return
        val t = n.text?.toString()?.trim().orEmpty()
        val d = n.contentDescription?.toString()?.trim().orEmpty()
        if (t.isNotEmpty()) sb.append(t).append('\n') else if (d.isNotEmpty()) sb.append(d).append('\n')
        for (i in 0 until n.childCount) walk(n.getChild(i), sb, depth + 1)
    }

    private suspend fun shot(svc: AccessibilityService): String? = suspendCancellableCoroutine { cont ->
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    var out: String? = null
                    try {
                        val hb = result.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                        val soft = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        hb.close()
                        if (soft != null) {
                            val scale = 1024f / maxOf(soft.width, soft.height)
                            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(soft, (soft.width * scale).toInt(), (soft.height * scale).toInt(), true) else soft
                            val bos = ByteArrayOutputStream()
                            scaled.compress(Bitmap.CompressFormat.JPEG, 60, bos)
                            out = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                        }
                    } catch (_: Exception) {}
                    if (cont.isActive) cont.resume(out)
                }
                override fun onFailure(errorCode: Int) { if (cont.isActive) cont.resume(null) }
            })
        } catch (_: Exception) { if (cont.isActive) cont.resume(null) }
    }
}
