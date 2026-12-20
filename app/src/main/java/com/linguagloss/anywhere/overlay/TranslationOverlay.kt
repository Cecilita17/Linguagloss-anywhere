package com.linguagloss.anywhere.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Region
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.linguagloss.anywhere.core.BubbleColors
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.PanelColors
import kotlin.math.abs

/**
 * Vista que dibuja las traducciones con Canvas. En modo normal es totalmente pasiva (la
 * ventana es FLAG_NOT_TOUCHABLE). En modo diccionario la ventana solo acepta toques dentro
 * de los rectángulos de las palabras visibles (región táctil, Android 14+): el resto de la
 * pantalla —scroll, teclado, botones, navegación— sigue llegando a WhatsApp/WeChat.
 */
class OverlayCanvasView(context: Context) : View(context) {
    private var items: List<DrawItem> = emptyList()
    private var region: Box? = null
    private var occlusions = emptyList<Box>()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val loc = IntArray(2)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var selectedGroup: String? = null

    /** Mientras la conversación se mueve no se pinta nada (las posiciones llegan cada ~100 ms y quedarían desfasadas). */
    var moving = false
        set(value) { if (field != value) { field = value; invalidate() } }

    var onSizeChanged: (() -> Unit)? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        onSizeChanged?.invoke()
    }

    /** Toque en una palabra (coordenadas de pantalla). */
    var onWordTap: ((WordHit) -> Unit)? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
        setWillNotDraw(false)
    }

    fun setItems(newItems: List<DrawItem>, newRegion: Box?, exclusions: List<Box> = emptyList()) {
        items = newItems
        region = newRegion
        occlusions = exclusions
        if (selectedGroup != null && newItems.none { i -> i.hits.any { it.group == selectedGroup } }) selectedGroup = null
        invalidate()
    }

    fun select(group: String?) { selectedGroup = group; invalidate() }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; return true }
            MotionEvent.ACTION_UP -> {
                if (abs(event.rawX - downX) > touchSlop || abs(event.rawY - downY) > touchSlop) return true
                val x = event.rawX.toInt(); val y = event.rawY.toInt()
                val hit = items.asSequence().flatMap { it.hits }.firstOrNull {
                    x >= it.box.left && x < it.box.right && y >= it.box.top && y < it.box.bottom
                } ?: return true
                onWordTap?.invoke(hit)
                return true
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (items.isEmpty() || moving) return
        getLocationOnScreen(loc)           // las coordenadas de los nodos son de pantalla
        canvas.save()
        canvas.translate(-loc[0].toFloat(), -loc[1].toFloat())
        region?.let { canvas.clipRect(it.left, it.top, it.right, it.bottom) }
        for (box in occlusions) canvas.clipOutRect(box.left, box.top, box.right, box.bottom)
        for (item in items) {
            val p = item.plan
            canvas.save()
            for (c in p.clipOut) canvas.clipOutRect(c.left, c.top, c.right, c.bottom)   // no tapar hora/ticks
            fillPaint.color = item.palette.fill
            canvas.drawRect(p.fill.toRectF(), fillPaint)
            canvas.clipRect(p.textBox.left, p.textBox.top, p.textBox.right, p.textBox.bottom)
            canvas.translate(p.textBox.left.toFloat(), p.textBox.top.toFloat())
            val sel = selectedGroup?.let { g -> item.hits.firstOrNull { it.group == g } }
            if (sel != null) {
                val dark = BubbleColors.luminance(item.palette.fill) < 0.35
                highlightPaint.color = if (dark) PanelColors.DARK.highlightOnDark else PanelColors.LIGHT.highlightOnLight
            }
            for ((bi, block) in item.blocks.withIndex()) {
                if (sel != null && sel.group.split(':').getOrNull(1)?.toIntOrNull() == bi) block.drawHighlight(canvas, sel.wordIndex, highlightPaint)
                block.draw(canvas)
                canvas.translate(0f, (block.height + p.gapPx).toFloat())
            }
            canvas.restore()
        }
        canvas.restore()
    }
}

/** Gestiona la ventana TYPE_ACCESSIBILITY_OVERLAY que contiene la vista de traducciones. */
class TranslationOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: OverlayCanvasView? = null
    private var params: WindowManager.LayoutParams? = null
    private var touchable = false
    private var currentRegions = emptyList<Box>()
    var onSizeChanged: (() -> Unit)? = null
    var canvasCreations = 0L
        private set
    private val loc = IntArray(2)

    var onWordTap: ((WordHit) -> Unit)? = null
        set(value) { field = value; view?.onWordTap = value }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "LinguaGloss translations"
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun show(items: List<DrawItem>, region: Box?, occlusions: List<Box> = emptyList()) {
        if (view == null && items.isEmpty()) return
        val v = view ?: OverlayCanvasView(service).also {
            val p = params()
            wm.addView(it, p)
            canvasCreations++
            view = it; params = p; touchable = false
            it.onWordTap = onWordTap
            it.onSizeChanged = { onSizeChanged?.invoke() }
            it.moving = moving
        }
        v.setItems(items, region, occlusions)
    }

    fun select(group: String?) { view?.select(group) }

    /** Oculta (true) o vuelve a mostrar (false) las traducciones sin descartarlas. */
    var moving = false
        set(value) { field = value; view?.moving = value }

    /**
     * Limita los toques a [regions] (pantalla). Vacío = ventana no tocable (modo normal).
     * Solo Android 14+ (API 34) permite fijar la región táctil de una ventana; en versiones
     * anteriores el modo diccionario usa el lector ampliado.
     */
    fun setTouchRegions(regions: List<Box>) {
        val v = view ?: return
        val p = params ?: return
        if (currentRegions == regions) return
        currentRegions = regions
        val want = regions.isNotEmpty() && supportsTouchRegions
        if (want) {
            v.getLocationOnScreen(loc)
            val r = Region()
            for (b in regions) r.op(b.left - loc[0], b.top - loc[1], b.right - loc[0], b.bottom - loc[1], Region.Op.UNION)
            if (Build.VERSION.SDK_INT >= 34) runCatching { v.rootSurfaceControl?.setTouchableRegion(r) }
        }
        if (want != touchable) {
            touchable = want
            p.flags = if (want) BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            runCatching { wm.updateViewLayout(v, p) }
            if (!want && Build.VERSION.SDK_INT >= 34) runCatching { v.rootSurfaceControl?.setTouchableRegion(null) }
            else if (want && Build.VERSION.SDK_INT >= 34) {
                // updateViewLayout puede reiniciar la región: se vuelve a fijar tras el relayout.
                v.post { if (view === v && currentRegions == regions) setTouchRegionsNow(v, regions) }
            }
        }
    }

    private fun setTouchRegionsNow(v: View, regions: List<Box>) {
        if (!touchable || Build.VERSION.SDK_INT < 34) return
        v.getLocationOnScreen(loc)
        val r = Region()
        for (b in regions) r.op(b.left - loc[0], b.top - loc[1], b.right - loc[0], b.bottom - loc[1], Region.Op.UNION)
        runCatching { v.rootSurfaceControl?.setTouchableRegion(r) }
    }

    /** Quita las traducciones (la ventana transparente permanece hasta [detach]). */
    fun clear() {
        view?.setItems(emptyList(), null)
        view?.select(null)
        setTouchRegions(emptyList())
    }

    fun detach() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null; params = null; touchable = false; currentRegions = emptyList()
    }

    companion object {
        private const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        /** ¿Se puede limitar la zona táctil a las palabras? (Android 14+). */
        val supportsTouchRegions: Boolean get() = Build.VERSION.SDK_INT >= 34
    }
}
