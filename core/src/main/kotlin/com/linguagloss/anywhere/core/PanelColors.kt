package com.linguagloss.anywhere.core

/** Colores de los paneles flotantes (menú, lector, panel de palabra) para tema claro u oscuro. */
data class PanelColors(
    val background: Int,
    val text: Int,
    val secondary: Int,
    val accent: Int,
    val divider: Int,
    /** Resaltado de la palabra seleccionada (translúcido) sobre burbujas claras / oscuras. */
    val highlightOnLight: Int,
    val highlightOnDark: Int,
) {
    companion object {
        val LIGHT = PanelColors(0xFFFFFFFF.toInt(), 0xFF111B21.toInt(), 0xFF54656F.toInt(), 0xFF1F6F5E.toInt(),
            0x22000000, 0x553FBF9F, 0x667CD6BE)
        val DARK = PanelColors(0xFF1F2A30.toInt(), 0xFFE9EDEF.toInt(), 0xFFA9BBC3.toInt(), 0xFF7CD6BE.toInt(),
            0x33FFFFFF, 0x553FBF9F, 0x667CD6BE)
        fun of(dark: Boolean) = if (dark) DARK else LIGHT

        /** Contraste WCAG entre dos colores opacos. */
        fun contrast(a: Int, b: Int): Double {
            val la = BubbleColors.luminance(a); val lb = BubbleColors.luminance(b)
            return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
        }
    }
}
