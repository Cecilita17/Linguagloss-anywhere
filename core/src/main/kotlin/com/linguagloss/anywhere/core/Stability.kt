package com.linguagloss.anywhere.core

/** Marca el instante del último evento de desplazamiento. */
class ScrollGate(private val stableAfterMs: Long = 150) {
    private var last = Long.MIN_VALUE / 2
    fun onScroll(nowMs: Long) { last = nowMs }
    fun isStable(nowMs: Long): Boolean = nowMs - last >= stableAfterMs
    /** Milisegundos hasta considerar estable el desplazamiento (0 si ya lo es). */
    fun remainingMs(nowMs: Long): Long = maxOf(0L, stableAfterMs - (nowMs - last))
}

/**
 * Confirma que las posiciones dejaron de moverse: devuelve true cuando dos
 * instantáneas consecutivas tienen la misma firma.
 */
class StabilityDetector {
    private var previous: Int? = null
    fun update(signature: Int): Boolean {
        val stable = previous == signature
        previous = signature
        return stable
    }
    fun reset() { previous = null }

    companion object {
        fun signature(messages: List<ChatMessage>): Int {
            var h = 17
            for (m in messages) {
                h = 31 * h + m.bounds.hashCode()
                h = 31 * h + m.text.hashCode()
            }
            return h
        }
    }
}

/**
 * Detecta un cambio de conversación sin leer nada más que los textos visibles: si ninguno de
 * los mensajes anteriores sigue en pantalla y no hubo desplazamiento, es otra conversación
 * (se cancelan las traducciones y consultas pendientes de la anterior).
 */
object ConversationChange {
    fun changed(previous: Set<String>, current: Set<String>, scrolledRecently: Boolean): Boolean =
        !scrolledRecently && previous.isNotEmpty() && current.isNotEmpty() && previous.none { it in current }
}

/**
 * Una lectura del árbol que no contiene NINGUNO de los mensajes que se están mostrando, sin que
 * haya habido desplazamiento, suele ser un árbol a medio actualizar: se reintenta antes de borrar.
 */
object SnapshotTrust {
    fun looksIncomplete(shown: Collection<String>, read: Collection<String>): Boolean =
        shown.isNotEmpty() && shown.none { it in read }
}
