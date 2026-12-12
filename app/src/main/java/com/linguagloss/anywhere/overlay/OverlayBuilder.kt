package com.linguagloss.anywhere.overlay

import android.content.Context
import android.util.TypedValue
import com.linguagloss.anywhere.core.BubbleColors
import com.linguagloss.anywhere.core.BubblePalette
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.ExtractionResult
import com.linguagloss.anywhere.core.Layer
import com.linguagloss.anywhere.core.InterUnit
import com.linguagloss.anywhere.core.LayerBuilder
import com.linguagloss.anywhere.core.LayerKind
import com.linguagloss.anywhere.core.LayeredPlan
import com.linguagloss.anywhere.core.LayeredPlanner
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.core.UserSettings

/** Un mensaje listo para pintar: capas apiladas sobre un relleno del color de la burbuja. */
class DrawItem(
    val plan: LayeredPlan, val blocks: List<Block>, val palette: BubblePalette,
    val hits: List<WordHit>, val message: ChatMessage, val model: String = "ML Kit", val fallback: String? = null,
) {
    fun at(message: ChatMessage, index: Int): DrawItem {
        val dx = message.bounds.left - this.message.bounds.left
        val dy = message.bounds.top - this.message.bounds.top
        val moved = plan.copy(fill = plan.fill.offset(dx, dy), textBox = plan.textBox.offset(dx, dy),
            clipOut = plan.clipOut.map { it.offset(dx, dy) })
        return DrawItem(moved, blocks, palette, hits.map {
            it.copy(box = it.box.offset(dx, dy), group = "m$index:" + it.group.substringAfter(':'))
        }, message, model, fallback)
    }
}

internal fun Box.offset(dx: Int, dy: Int) = Box(left + dx, top + dy, right + dx, bottom + dy)

internal fun ChatMessage.relative(): ChatMessage {
    val dx = -bounds.left
    val dy = -bounds.top
    return copy(trackingId = 0, timestamp = null, bounds = bounds.offset(dx, dy), avoid = avoid.filter { it.intersects(bounds) }.map { it.offset(dx, dy) })
}

class BuiltOverlay(val items: List<DrawItem>, val hasMore: Boolean) {
    /** Palabras tocables visibles (coordenadas de pantalla). */
    val hits: List<WordHit> get() = items.flatMap { it.hits }
}

/** Entrada del modo lector ampliado (mensaje completo con sus tres capas). */
data class ReaderEntry(val side: Side, val layers: List<Layer>, val original: String, val provenance: String,
    val id: Long, val timestamp: String?, val spanishMissing: Boolean)

/** Colores de burbuja muestreados (o de respaldo) por lado. */
class BubbleTheme(private val sampled: Map<Side, Int>, private val dark: Boolean) {
    fun palette(side: Side): BubblePalette = BubbleColors.palette(sampled[side] ?: BubbleColors.fallbackFill(side, dark))
    fun hasSample(side: Side) = sampled.containsKey(side)
}

/** Convierte una extracción + traducciones disponibles en elementos pintables. Usar desde un único hilo. */
class OverlayBuilder(context: Context, source: UnitSource) {
    private val metrics = context.resources.displayMetrics
    private val measurer = AndroidLayerMeasurer(source)
    private val planner = LayeredPlanner(measurer, metrics.density)
    private data class Key(val message: ChatMessage, val layers: List<Layer>, val spanish: String?,
        val palette: BubblePalette, val size: Float, val sameLanguage: Boolean, val annotations: List<List<InterUnit>>, val model: String, val fallback: String?)
    private val layouts = android.util.LruCache<Key, DrawItem>(180)

    fun clear() = layouts.evictAll()

    @Volatile var layoutBuilds = 0L
        private set

    fun baseSize(settings: UserSettings): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f * settings.fontScale, metrics)

    fun build(
        extraction: ExtractionResult,
        settings: UserSettings,
        theme: BubbleTheme,
        translationOf: (String) -> Translated?,
    ): BuiltOverlay {
        val baseSize = baseSize(settings)
        val items = ArrayList<DrawItem>()
        var hasMore = false
        for ((index, m) in extraction.messages.withIndex()) {
            val t = translationOf(m.text) ?: continue
            val layers = LayerBuilder.wanted(settings, t)
            // Sin nada que añadir (nombre propio, mensaje ya en el idioma de aprendizaje sin pinyin): se deja el original.
            if (layers.size == 1 && layers[0].kind == LayerKind.TARGET && layers[0].text.trim() == m.text.trim()) continue
            val palette = theme.palette(m.side)
            val relative = m.relative()
            val sameLanguage = LayerBuilder.isSameLanguage(settings, t)
            val annotations = layers.filter { it.annotated }.map {
                measurer.source.analyze(it.text, it.lang ?: settings.target,
                    it.kind == LayerKind.TARGET_RUBY, it.wordGloss).units
            }
            val key = Key(relative, layers, t.spanish, palette, baseSize, sameLanguage, annotations, t.model, t.fallbackReason)
            val saved = layouts.get(key)
            if (saved != null) {
                items += saved.at(m, index)
                hasMore = hasMore || saved.plan.hasMore
                continue
            }
            val plan = planner.plan(relative, layers, baseSize, minAbsoluteSizePx = 11f * metrics.density,
                preferSpanish = sameLanguage)
            if (plan == null) {
                hasMore = true
                continue
            }
            val blocks = LayerBlocks.build(plan.layers, plan.sizePx, plan.textBox.width, plan.maxLines, palette, measurer)
            val hits = LayerBlocks.hits(blocks, plan.textBox.left, plan.textBox.top, plan.gapPx, t.spanish, "m$index")
                .filter { h -> plan.clipOut.none { it.intersects(h.box) } && plan.textBox.intersects(h.box) }
            val layout = DrawItem(plan, blocks, palette, hits, relative, t.model, t.fallbackReason)
            layoutBuilds++
            layouts.put(key, layout)
            items += layout.at(m, index)
            if (plan.hasMore) hasMore = true
        }
        return BuiltOverlay(items, hasMore)
    }

    /** Capas completas (con español) de todos los mensajes visibles traducidos, de arriba abajo. */
    fun readerEntries(extraction: ExtractionResult, settings: UserSettings, translationOf: (String) -> Translated?): List<ReaderEntry> =
        com.linguagloss.anywhere.core.readerMessages(extraction.messages).mapNotNull { m ->
            val t = translationOf(m.text) ?: return@mapNotNull null
            ReaderEntry(m.side, LayerBuilder.wanted(settings, t, includeSpanish = true), m.text,
                t.model + (t.fallbackReason?.let { " · Respaldo: $it" } ?: ""), m.trackingId, m.timestamp, settings.target != com.linguagloss.anywhere.core.Lang.SPANISH && t.spanish.isNullOrBlank())
        }
}

internal fun Box.toRectF() = android.graphics.RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
