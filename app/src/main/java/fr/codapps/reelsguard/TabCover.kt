package fr.codapps.reelsguard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Cache posé exactement sur le bouton des vidéos courtes (barre d'onglets), de la couleur
 * de la barre, prélevée par capture d'écran une fois par app et par thème, puis mémorisée.
 */
class TabCover(private val svc: AccessibilityService, private val onTap: () -> Unit) {

    private val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var cover: View? = null
    private val coverBounds = Rect()
    private var wantedBounds: Rect? = null
    private var screenshotInFlight = false
    private val colorCache = HashMap<String, Int>()

    fun update(tab: AccessibilityNodeInfo?, pkg: String) {
        val bounds = tab?.bounds()
        if (bounds == null || bounds.isEmpty) { remove(); return }
        wantedBounds = Rect(bounds)
        val existing = cover
        if (existing != null) {
            if (bounds != coverBounds) {
                coverBounds.set(bounds)
                runCatching { wm.updateViewLayout(existing, params(bounds)) }
            }
            return
        }

        val key = "$pkg|${isNight()}|${bounds.top}"
        colorCache[key]?.let { add(bounds, it); return }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (screenshotInFlight) return
            screenshotInFlight = true
            val target = Rect(bounds)
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    screenshotInFlight = false
                    val color = runCatching { sample(result, target) }.getOrNull() ?: fallback()
                    runCatching { result.hardwareBuffer.close() }
                    colorCache[key] = color
                    if (cover == null && wantedBounds == target) add(target, color)
                }

                override fun onFailure(errorCode: Int) {
                    screenshotInFlight = false
                    if (cover == null && wantedBounds == target) add(target, fallback())
                }
            })
        } else add(bounds, fallback())
    }

    /** Prend plusieurs points en bordure du bouton et garde la couleur la plus fréquente. */
    private fun sample(result: AccessibilityService.ScreenshotResult, r: Rect): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace) ?: return null
        val bmp = hw.copy(Bitmap.Config.ARGB_8888, false)
        hw.recycle()
        val points = listOf(
            r.left + 4 to r.centerY(), r.right - 5 to r.centerY(),
            r.centerX() to r.top + 3, r.centerX() to r.bottom - 4,
            r.left + 4 to r.top + 3, r.right - 5 to r.bottom - 4,
        )
        val colors = points.mapNotNull { (x, y) ->
            if (x in 0 until bmp.width && y in 0 until bmp.height) bmp.getPixel(x, y) else null
        }
        bmp.recycle()
        return colors.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    }

    private fun params(b: Rect) = WindowManager.LayoutParams(
        b.width(), b.height(),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START; x = b.left; y = b.top }

    private fun add(bounds: Rect, color: Int) {
        if (cover != null) return
        val view = View(svc).apply {
            setBackgroundColor(color)
            isClickable = true // absorbe les appuis
            contentDescription = tr("Indisponible pour l'instant", "Unavailable for now")
            setOnClickListener { onTap() }
        }
        runCatching { wm.addView(view, params(bounds)) }.onSuccess {
            cover = view
            coverBounds.set(bounds)
        }
    }

    fun remove() {
        wantedBounds = null
        cover?.let { runCatching { wm.removeView(it) } }
        cover = null
        coverBounds.setEmpty()
    }

    private fun isNight() =
        (svc.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun fallback() = if (isNight()) Color.BLACK else Color.WHITE
}
