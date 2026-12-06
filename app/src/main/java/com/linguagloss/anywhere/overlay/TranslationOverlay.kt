package com.linguagloss.anywhere.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.linguagloss.anywhere.core.Box

/**
 * Vista que dibuja las traducciones con Canvas. Es totalmente pasiva: no recibe
 * toques, no es accesible ni enfocable, así que no interfiere con WhatsApp.
 */
class OverlayCanvasView(context: Context) : View(context) {
    private var items: List<DrawItem> = emptyList()
    private var region: Box? = null
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val loc = IntArray(2)
    private val radius = 3f * resources.displayMetrics.density
    private val padX = (2 * resources.displayMetrics.density).toInt()
    private val padY = (1 * resources.displayMetrics.density).toInt()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
    }

    fun setItems(newItems: List<DrawItem>, newRegion: Box?) {
        items = newItems
        region = newRegion
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    override fun onDraw(canvas: Canvas) {
        if (items.isEmpty()) return
        getLocationOnScreen(loc)           // las coordenadas de los nodos son de pantalla
        canvas.save()
        canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
        region?.let { canvas.clipRect(it.left, it.top, it.right, it.bottom) }
        for (item in items) {
            val p = item.plan
            canvas.save()
            for (c in p.clipOut) canvas.clipOutRect(c.left, c.top, c.right, c.bottom)   // no tapar hora/ticks
            fillPaint.color = item.palette.fill
            canvas.drawRoundRect(p.fill.inflate(padX, padY).toRectF(), radius, radius, fillPaint)
            canvas.translate(p.textBox.left.toFloat(), p.textBox.top.toFloat())
            for (block in item.blocks) {
                block.draw(canvas)
                canvas.translate(0f, (block.height + p.gapPx).toFloat())
            }
            canvas.restore()
        }
        canvas.restore()
    }
}

/** Gestiona la ventana TYPE_ACCESSIBILITY_OVERLAY (no interactiva) que contiene la vista de traducciones. */
class TranslationOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: OverlayCanvasView? = null

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "LinguaGloss translations"
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun show(items: List<DrawItem>, region: Box?) {
        val v = view ?: OverlayCanvasView(service).also {
            wm.addView(it, params())
            view = it
        }
        v.setItems(items, region)
    }

    /** Quita las traducciones (la ventana transparente permanece hasta [detach]). */
    fun clear() { view?.setItems(emptyList(), null) }

    fun detach() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }
}
