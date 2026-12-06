package com.linguagloss.anywhere.overlay

import android.content.Context
import android.graphics.Color
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.DisplayMode
import com.linguagloss.anywhere.core.ExtractionResult
import com.linguagloss.anywhere.core.OverlayPlan
import com.linguagloss.anywhere.core.OverlayPlanner
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.TextMeasurer
import com.linguagloss.anywhere.core.UserSettings

/** Un mensaje listo para pintar. */
class DrawItem(
    val plan: OverlayPlan,
    val translation: StaticLayout,
    val original: StaticLayout?,
    val fillColor: Int,
)

class TruncatedEntry(val original: String, val translated: String)

class BuiltOverlay(val items: List<DrawItem>, val truncated: List<TruncatedEntry>)

/** Colores aproximados de las burbujas de WhatsApp (pueden variar según versión y tema de chat). */
object BubbleColors {
    fun fill(side: Side, dark: Boolean): Int = when {
        dark && side == Side.SENT -> 0xFF144D37.toInt()
        dark -> 0xFF202C33.toInt()
        side == Side.SENT -> 0xFFD9FDD3.toInt()
        else -> 0xFFFFFFFF.toInt()
    }
    fun text(dark: Boolean): Int = if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
    fun dimText(dark: Boolean): Int = if (dark) 0xFF9FB0B8.toInt() else 0xFF54656F.toInt()
}

/** Mide texto con StaticLayout para el planificador (sin dependencias de UI). */
class StaticLayoutMeasurer : TextMeasurer {
    private val paint = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    override fun height(text: String, sizePx: Float, widthPx: Int): Int {
        paint.textSize = sizePx
        return buildLayout(text, paint, widthPx, null).height
    }
    override fun lineHeight(sizePx: Float): Int {
        paint.textSize = sizePx
        val fm = paint.fontMetricsInt
        return fm.descent - fm.ascent
    }
}

internal fun buildLayout(text: String, paint: TextPaint, width: Int, maxLines: Int?): StaticLayout {
    val b = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxOf(1, width))
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)       // respeta RTL: se alinea al inicio del párrafo
        .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .setIncludePad(false)
        .setLineSpacing(0f, 1f)
    if (maxLines != null) b.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
    return b.build()
}

/** Convierte una extracción + traducciones disponibles en elementos pintables. Seguro fuera del hilo principal. */
class OverlayBuilder(context: Context) {
    private val metrics = context.resources.displayMetrics
    private val planner = OverlayPlanner(StaticLayoutMeasurer(), metrics.density)

    fun build(
        extraction: ExtractionResult,
        settings: UserSettings,
        dark: Boolean,
        translationOf: (String) -> String?,
    ): BuiltOverlay {
        val baseSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 16f * settings.fontScale, metrics)
        val items = ArrayList<DrawItem>()
        val truncated = ArrayList<TruncatedEntry>()
        for (m in extraction.messages) {
            val translated = translationOf(m.text)?.trim() ?: continue
            if (translated.isEmpty() || translated == m.text.trim()) continue   // nombres propios, etc.
            val plan = planner.plan(m, translated, baseSize, settings.mode == DisplayMode.BILINGUAL) ?: continue
            val width = plan.textBox.width
            val tp = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = plan.sizePx; color = BubbleColors.text(dark)
            }
            val layout = buildLayout(translated, tp, width, plan.maxLines)
            val orig = if (plan.showOriginal) {
                val op = TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = plan.originalSizePx; color = BubbleColors.dimText(dark)
                }
                buildLayout(m.text, op, width, null)
            } else null
            items += DrawItem(plan, layout, orig, BubbleColors.fill(m.side, dark))
            if (plan.truncated) truncated += TruncatedEntry(m.text, translated)
        }
        return BuiltOverlay(items, truncated)
    }
}

internal fun Box.toRectF() = android.graphics.RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
internal val TRANSPARENT = Color.TRANSPARENT
