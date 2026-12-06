package com.linguagloss.anywhere.core

/** Rectángulo en coordenadas de pantalla. Independiente de android.graphics.Rect para poder probarlo en JVM. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val isEmpty: Boolean get() = right <= left || bottom <= top
    val area: Long get() = if (isEmpty) 0L else width.toLong() * height.toLong()

    fun intersects(o: Box): Boolean =
        left < o.right && o.left < right && top < o.bottom && o.top < bottom

    fun contains(o: Box): Boolean =
        o.left >= left && o.right <= right && o.top >= top && o.bottom <= bottom

    fun intersection(o: Box): Box? {
        val l = maxOf(left, o.left)
        val t = maxOf(top, o.top)
        val r = minOf(right, o.right)
        val b = minOf(bottom, o.bottom)
        return if (r > l && b > t) Box(l, t, r, b) else null
    }

    fun inflate(dx: Int, dy: Int = dx) = Box(left - dx, top - dy, right + dx, bottom + dy)
}
