package com.linguagloss.anywhere.overlay

import android.content.Context
import android.util.TypedValue
import com.linguagloss.anywhere.core.BubbleColors
import com.linguagloss.anywhere.core.BubblePalette
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ExtractionResult
import com.linguagloss.anywhere.core.Layer
import com.linguagloss.anywhere.core.LayerBuilder
import com.linguagloss.anywhere.core.LayerKind
import com.linguagloss.anywhere.core.LayeredPlan
import com.linguagloss.anywhere.core.LayeredPlanner
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.core.UserSettings

/** Un mensaje listo para pintar: capas apiladas sobre un relleno del color de la burbuja. */
class DrawItem(val plan: LayeredPlan, val blocks: List<Block>, val palette: BubblePalette, val hits: List<WordHit> = emptyList())

class BuiltOverlay(val items: List<DrawItem>, val hasMore: Boolean) {
    /** Palabras tocables visibles (coordenadas de pantalla). */
    val hits: List<WordHit> get() = items.flatMap { it.hits }
}

/** Entrada del modo lector ampliado (mensaje completo con sus tres capas). */
class ReaderEntry(val side: Side, val layers: List<Layer>, val original: String)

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
            val plan = planner.plan(
                m, layers, baseSize, minAbsoluteSizePx = 11f * metrics.density,
                preferSpanish = LayerBuilder.isSameLanguage(settings, t),
            ) ?: continue
            val palette = theme.palette(m.side)
            val blocks = LayerBlocks.build(plan.layers, plan.sizePx, plan.textBox.width, plan.maxLines, palette, measurer)
            val hits = LayerBlocks.hits(blocks, plan.textBox.left, plan.textBox.top, plan.gapPx, t.spanish, "m$index")
                .filter { h -> plan.clipOut.none { it.intersects(h.box) } && plan.textBox.intersects(h.box) }
            items += DrawItem(plan, blocks, palette, hits)
            if (plan.hasMore) hasMore = true
        }
        return BuiltOverlay(items, hasMore)
    }

    /** Capas completas (con español) de todos los mensajes visibles traducidos, de arriba abajo. */
    fun readerEntries(extraction: ExtractionResult, settings: UserSettings, translationOf: (String) -> Translated?): List<ReaderEntry> =
        extraction.messages.sortedBy { it.bounds.top }.mapNotNull { m ->
            val t = translationOf(m.text) ?: return@mapNotNull null
            ReaderEntry(m.side, LayerBuilder.wanted(settings, t, includeSpanish = true), m.text)
        }
}

internal fun Box.toRectF() = android.graphics.RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
