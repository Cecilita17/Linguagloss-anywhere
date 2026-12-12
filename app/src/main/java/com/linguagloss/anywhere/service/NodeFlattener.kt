package com.linguagloss.anywhere.service

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.RawNode

/**
 * Convierte el árbol de AccessibilityNodeInfo en una lista plana de [RawNode] y
 * libera cada nodo al terminar: no se conservan referencias a nodos reales.
 * Nunca lee el texto de campos editables ni de contraseñas ni entra en ellos.
 */
class NodeFlattener(private val maxNodes: Int = 700, private val maxDepth: Int = 40) {

    private var count = 0

    fun flatten(root: AccessibilityNodeInfo): List<RawNode> {
        count = 0
        val out = ArrayList<RawNode>(256)
        walk(root, 0, out, null)
        return out
    }

    private fun walk(node: AccessibilityNodeInfo, depth: Int, out: MutableList<RawNode>, rowId: Int?) {
        if (count >= maxNodes || depth > maxDepth) return
        count++
        if (!node.isVisibleToUser) return            // poda subárboles fuera de pantalla

        val className = node.className?.toString().orEmpty()
        val editable = node.isEditable || className.contains("EditText")
        val password = node.isPassword
        val rect = Rect()
        node.getBoundsInScreen(rect)

        val sensitive = editable || password
        out += RawNode(
            className = className,
            text = if (sensitive) null else node.text?.toString(),
            contentDescription = if (sensitive) null else node.contentDescription?.toString()?.take(MAX_TEXT),
            bounds = Box(rect.left, rect.top, rect.right, rect.bottom),
            editable = editable,
            scrollable = node.isScrollable,
            clickable = node.isClickable,
            password = password,
            rowId = rowId,
        )
        if (sensitive) return                        // no se desciende a campos de escritura

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                walk(child, depth + 1, out, if (node.isScrollable) count else rowId)
            } finally {
                recycleCompat(child)
            }
        }
    }

    private companion object { const val MAX_TEXT = 4000 }
}

@Suppress("DEPRECATION")
internal fun recycleCompat(node: AccessibilityNodeInfo?) {
    if (node != null && Build.VERSION.SDK_INT < 33) node.recycle()
}

@Suppress("DEPRECATION")
internal fun recycleCompat(window: android.view.accessibility.AccessibilityWindowInfo?) {
    if (window != null && Build.VERSION.SDK_INT < 33) window.recycle()
}
