package com.linguagloss.anywhere.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.linguagloss.anywhere.core.BubbleColors
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.LayerKind
import com.linguagloss.anywhere.core.PanelColors
import kotlin.math.abs
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.linguagloss.anywhere.core.Layer
import com.linguagloss.anywhere.core.BubblePalette
import com.linguagloss.anywhere.core.Side

/** Dibuja una pila de capas (pinyin / palabras / glosas / español) a todo el ancho; las palabras se pueden tocar. */
class LayersView(
    context: Context,
    private val layers: List<Layer>,
    private val palette: BubblePalette,
    private val sizePx: Float,
    source: UnitSource,
    private val onWordTap: ((WordHit) -> Unit)? = null,
) : View(context) {
    private val measurer = AndroidLayerMeasurer(source)
    private val gap = (4 * resources.displayMetrics.density).toInt()
    private var blocks: List<Block> = emptyList()
    private var hits: List<WordHit> = emptyList()
    private var selected: WordHit? = null
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loc = IntArray(2)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val dark = BubbleColors.luminance(palette.fill) < 0.35
        highlight.color = if (dark) PanelColors.DARK.highlightOnDark else PanelColors.LIGHT.highlightOnLight
    }

    fun clearSelection() { selected = null; invalidate() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (onWordTap == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; return hits.any { it.box.inflate(slop).containsPoint(e.x, e.y) } }
            MotionEvent.ACTION_UP -> {
                if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) return false
                val hit = hits.firstOrNull { it.box.inflate(slop / 2).containsPoint(e.x, e.y) } ?: return false
                getLocationOnScreen(loc)
                val b = hit.box
                onWordTap.invoke(hit.copy(box = Box(b.left + loc[0], b.top + loc[1], b.right + loc[0], b.bottom + loc[1])))
                selected = hit; invalidate()     // después: el callback limpia la selección de las demás tarjetas
                return true
            }
        }
        return true
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val inner = maxOf(1, w - paddingLeft - paddingRight)
        blocks = LayerBlocks.build(layers, sizePx, inner, null, palette, measurer)
        val es = layers.firstOrNull { it.kind == LayerKind.SPANISH }?.text
        hits = LayerBlocks.hits(blocks, paddingLeft, paddingTop, gap, es, "r")
        val h = blocks.sumOf { it.height } + gap * maxOf(0, blocks.size - 1) + paddingTop + paddingBottom
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        val sel = selected
        for ((bi, b) in blocks.withIndex()) {
            if (sel != null && sel.group.split(':').getOrNull(1)?.toIntOrNull() == bi) b.drawHighlight(canvas, sel.wordIndex, highlight)
            b.draw(canvas); canvas.translate(0f, (b.height + gap).toFloat())
        }
    }
}

/**
 * Contenido del lector ampliado: todos los mensajes visibles con sus capas completas.
 * [update] reconstruye las tarjetas conservando la posición de desplazamiento.
 */
class ReaderPanel(
    private val context: Context,
    private val dark: Boolean,
    private val source: UnitSource,
    private val onWordTap: ((WordHit) -> Unit)? = null,
) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12f), dp(4f), dp(12f), dp(12f)) }
    val scroll = ScrollView(context).apply { addView(list) }
    private val emptyText = TextView(context)

    fun update(entries: List<ReaderEntry>, theme: BubbleTheme, fontScale: Float) {
        val keep = scroll.scrollY
        list.removeAllViews()
        if (entries.isEmpty()) {
            emptyText.text = "Aún no hay mensajes traducidos en pantalla."
            emptyText.setTextColor(if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt())
            emptyText.setPadding(dp(8f), dp(16f), dp(8f), dp(16f))
            list.addView(emptyText)
            return
        }
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f * fontScale, context.resources.displayMetrics)
        for (e in entries) {
            val palette = theme.palette(e.side)
            val card = LayersView(context, e.layers, palette, size, source, onWordTap?.let { cb ->
                { hit: WordHit -> clearOthers(); cb(hit) }
            }).apply {
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(palette.fill) }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8f); if (e.side == Side.SENT) marginStart = dp(24f) else marginEnd = dp(24f) }
            }
            list.addView(TextView(context).apply {
                text = e.provenance
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt())
                setPadding(dp(8f), dp(12f), dp(8f), 0)
            })
            list.addView(card)
        }
        scroll.post { scroll.scrollTo(0, keep) }
    }

    private fun clearOthers() {
        for (i in 0 until list.childCount) (list.getChildAt(i) as? LayersView)?.clearSelection()
    }
}

private fun Box.containsPoint(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
