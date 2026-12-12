package com.linguagloss.anywhere.core

import kotlin.math.abs

/** Reconciles consecutive accessibility snapshots. Geometry only breaks ties between repeated text. */
class ViewportTracker {
    private data class Identity(val text: String, val side: Side, val timestamp: String?)
    private fun ChatMessage.identity() = Identity(text, side, timestamp)
    private var previous = emptyList<ChatMessage>()
    private var nextId = 1L

    fun clear() { previous = emptyList() }

    fun reconcile(messages: List<ChatMessage>, scrollDelta: Int? = null): List<ChatMessage> {
        val old = previous.groupBy { it.identity() }
        val next = messages.groupBy { it.identity() }
        val shifts = next.mapNotNull { (key, group) ->
            val before = old[key]?.singleOrNull()
            if (before != null && group.size == 1) group.first().bounds.top - before.bounds.top else null
        }.sorted()
        val shift = shifts.getOrNull(shifts.size / 2) ?: scrollDelta
        val used = mutableSetOf<Long>()
        return messages.map { message ->
            val key = message.identity()
            val candidates = old[key].orEmpty()
            val existing = when {
                candidates.size == 1 && next[key]?.size == 1 -> candidates.first()
                shift != null -> {
                    val ordered = candidates.filterNot { it.trackingId in used }.sortedBy {
                        abs(it.bounds.top + shift - message.bounds.top)
                    }
                    ordered.firstOrNull()?.takeIf {
                        val distance = abs(it.bounds.top + shift - message.bounds.top)
                        distance <= maxOf(4, message.bounds.height / 3) &&
                            ordered.getOrNull(1)?.let { other -> abs(other.bounds.top + shift - message.bounds.top) != distance } != false
                    }
                }
                candidates.size == next[key]?.size -> candidates.firstOrNull {
                    it.trackingId !in used && it.bounds.top == message.bounds.top
                }
                else -> null
            }
            val id = existing?.trackingId ?: nextId++
            used.add(id)
            message.copy(trackingId = id)
        }.also { previous = it }
    }

    companion object {
        /** Positive content scroll moves bubbles upward. No prediction across a whole viewport. */
        fun translationForScroll(delta: Int, viewport: Box): Int? =
            (-delta).takeIf { delta != -1 && delta != 0 && abs(delta.toLong()) < viewport.height }
    }
}
