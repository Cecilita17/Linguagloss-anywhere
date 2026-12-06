package com.linguagloss.anywhere.overlay

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import com.linguagloss.anywhere.core.BubbleColors
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Side
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Lee el color de fondo de las burbujas para que la traducción se integre sin parches.
 * Toma una captura puntual (el overlay debe estar oculto), lee unos pocos píxeles junto
 * al texto de cada mensaje y descarta la captura de inmediato: no se guarda, no se
 * muestra y no sale del dispositivo. Requiere Android 11+ (si no, se usan colores de respaldo).
 */
class BubbleColorSampler(private val service: AccessibilityService) {

    val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Devuelve un color por lado (solo los que se pudieron determinar con fiabilidad). */
    suspend fun sample(messages: List<ChatMessage>, screen: Box, density: Float): Map<Side, Int> {
        if (!isSupported || messages.isEmpty()) return emptyMap()
        val bitmap = capture() ?: return emptyMap()
        try {
            val sx = bitmap.width.toFloat() / maxOf(1, screen.width)
            val sy = bitmap.height.toFloat() / maxOf(1, screen.height)
            val out = HashMap<Side, Int>()
            for (side in Side.entries) {
                val pixels = ArrayList<Int>()
                for (m in messages.filter { it.side == side }.take(8)) {
                    val b = m.bounds
                    val pad = (3 * density).toInt()
                    // A la izquierda y a la derecha del texto, dentro del relleno de la burbuja.
                    for ((x, y) in listOf(b.left - pad to b.centerY, b.right + pad to b.top + b.height / 4, b.left - pad to b.top + b.height / 4)) {
                        val px = (x * sx).toInt(); val py = (y * sy).toInt()
                        if (px in 0 until bitmap.width && py in 0 until bitmap.height) pixels += bitmap.getPixel(px, py)
                    }
                }
                BubbleColors.pick(pixels.toIntArray())?.let { out[side] = it }
            }
            return out
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun capture(): Bitmap? = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) { cont.resume(null); return@suspendCancellableCoroutine }
        try {
            service.takeScreenshot(
                Display.DEFAULT_DISPLAY, service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                        val buffer = result.hardwareBuffer
                        val copy = try {
                            Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.let { hw ->
                                try { hw.copy(Bitmap.Config.ARGB_8888, false) } finally { hw.recycle() }
                            }
                        } catch (e: Throwable) { null } finally { buffer.close() }
                        if (cont.isActive) cont.resume(copy) else copy?.recycle()
                    }
                    override fun onFailure(errorCode: Int) { if (cont.isActive) cont.resume(null) }
                },
            )
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }
}
