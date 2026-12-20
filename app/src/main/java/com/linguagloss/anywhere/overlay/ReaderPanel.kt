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
import kotlin.math.ceil
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.Gravity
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
        val padding = paddingLeft + paddingRight
        val maxInner = maxOf(1, MeasureSpec.getSize(widthSpec) - padding)
        val measured = LayerBlocks.build(layers, sizePx, maxInner, null, palette, measurer)
        val tightWidth = if (MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) maxInner else
            (ceil(measured.maxOfOrNull { it.contentWidth } ?: 0f).toInt() + 2).coerceIn(1, maxInner)
        blocks = if (tightWidth == maxInner) measured else
            LayerBlocks.build(layers, sizePx, tightWidth, null, palette, measurer)
        val es = layers.firstOrNull { it.kind == LayerKind.SPANISH }?.text
        hits = LayerBlocks.hits(blocks, paddingLeft, paddingTop, gap, es, "r")
        val h = blocks.sumOf { it.height } + gap * maxOf(0, blocks.size - 1) + paddingTop + paddingBottom
        setMeasuredDimension(tightWidth + padding, h)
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
    private val colors = PanelColors.of(dark)
    private val list = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10f), dp(10f), dp(10f), dp(16f))
    }
    val scroll = ScrollView(context).apply {
        setBackgroundColor(if (dark) 0xFF141E27.toInt() else 0xFFF1F3F5.toInt())
        isFillViewport = true
        addView(list)
    }
    private var rendered = emptyList<ReaderEntry>()
    private var renderedPalettes = emptyMap<Side, BubblePalette>()
    private var renderedScale = 0f
    private var showDetails = false
    private val provenance = mutableListOf<TextView>()
    private val messageViews = mutableListOf<LayersView>()

    fun toggleDetails(): Boolean {
        showDetails = !showDetails
        val anchor = currentAnchor()
        for (view in provenance) view.visibility = if (showDetails) View.VISIBLE else View.GONE
        restoreAnchor(anchor)
        return showDetails
    }

    fun update(entries: List<ReaderEntry>, theme: BubbleTheme, fontScale: Float) {
        val palettes = Side.entries.associateWith(theme::palette)
        if (entries == rendered && palettes == renderedPalettes && fontScale == renderedScale) return
        val anchor = currentAnchor()
        rendered = entries
        renderedPalettes = palettes
        renderedScale = fontScale
        list.removeAllViews()
        provenance.clear()
        messageViews.clear()
        if (entries.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "Aún no hay mensajes traducidos en pantalla."
                setTextColor(colors.secondary)
                setPadding(dp(10f), dp(18f), dp(10f), dp(18f))
            })
            return
        }
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f * fontScale, context.resources.displayMetrics)
        for ((index, entry) in entries.withIndex()) {
            val palette = palettes.getValue(entry.side)
            val grouped = entries.getOrNull(index - 1)?.side == entry.side
            val sent = entry.side == Side.SENT
            val bubble = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    val round = dp(17f).toFloat()
                    val small = dp(if (grouped) 8f else 5f).toFloat()
                    val topLeft = if (sent) round else small
                    val topRight = if (sent) small else round
                    cornerRadii = floatArrayOf(topLeft, topLeft, topRight, topRight, round, round, round, round)
                    setColor(palette.fill)
                }
            }
            val card = LayersView(context, entry.layers, palette, size, source, onWordTap?.let { cb ->
                { hit: WordHit -> messageViews.forEach { it.clearSelection() }; cb(hit) }
            }).apply {
                setPadding(dp(11f), dp(7f), dp(11f), dp(if (entry.timestamp == null) 7f else 2f))
            }
            messageViews += card
            bubble.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            if (entry.spanishMissing) bubble.addView(TextView(context).apply {
                text = "Español aún no disponible"
                setTextColor(palette.dimText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(dp(11f), 0, dp(11f), dp(6f))
            })
            entry.timestamp?.let { timestamp ->
                bubble.addView(TextView(context).apply {
                    text = timestamp
                    setTextColor(palette.dimText)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                    setPadding(dp(10f), 0, dp(10f), dp(5f))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { gravity = Gravity.RIGHT })
            }
            val details = TextView(context).apply {
                text = entry.provenance
                visibility = if (showDetails) View.VISIBLE else View.GONE
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(palette.dimText)
                setPadding(dp(11f), 0, dp(11f), dp(7f))
            }
            provenance += details
            // WRAP_CONTENT: con MATCH_PARENT la burbuja no se ensancha y la etiqueta quedaba cortada («open»).
            bubble.addView(details, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            list.addView(bubble, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                gravity = if (sent) Gravity.RIGHT else Gravity.LEFT
                topMargin = dp(if (grouped) 3f else 11f)
                leftMargin = if (sent) dp(40f) else dp(2f)
                rightMargin = if (sent) dp(2f) else dp(40f)
            })
        }
        restoreAnchor(anchor)
    }

    private data class Anchor(val id: Long?, val offset: Int, val scrollY: Int)

    private fun currentAnchor(): Anchor {
        val y = scroll.scrollY
        val first = rendered.indices.firstOrNull { (list.getChildAt(it)?.bottom ?: 0) > y }
        return Anchor(first?.let { rendered[it].id }, first?.let { y - list.getChildAt(it).top } ?: 0, y)
    }

    private fun restoreAnchor(anchor: Anchor) {
        scroll.post {
            val index = rendered.indexOfFirst { it.id == anchor.id }
            val row = if (index >= 0) list.getChildAt(index) else null
            scroll.scrollTo(0, row?.let { it.top + anchor.offset } ?: anchor.scrollY)
        }
    }
}

private fun Box.containsPoint(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
