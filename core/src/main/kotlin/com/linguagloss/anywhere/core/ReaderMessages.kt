package com.linguagloss.anywhere.core

private val attachmentSize = Regex("""(?i)^\d+(?:[.,]\d+)?\s*(?:kib|kb|mib|mb|gib|gb)$""")
private val attachmentType = Regex("""(?i)^(?:pdf|docx?|xlsx?|pptx?|zip|rar|epub)$""")

/** A document card can expose its type and size as separate accessibility text nodes. */
fun readerMessages(messages: List<ChatMessage>): List<ChatMessage> {
    val ordered = messages.sortedBy { it.bounds.top }
    val metadata = mutableSetOf<Int>()
    for (i in 0 until ordered.lastIndex) {
        val a = ordered[i]
        val b = ordered[i + 1]
        if (a.side != b.side || a.timestamp != null || b.timestamp != null) continue
        val isMetadata = (attachmentSize.matches(a.text) && attachmentType.matches(b.text)) ||
            (attachmentType.matches(a.text) && attachmentSize.matches(b.text))
        val nearby = b.bounds.top <= a.bounds.bottom + minOf(a.bounds.height, b.bounds.height) &&
            kotlin.math.abs(a.bounds.left - b.bounds.left) <= maxOf(a.bounds.width, b.bounds.width)
        if (isMetadata && nearby) {
            metadata += i
            metadata += i + 1
        }
    }
    return ordered.filterIndexed { index, _ -> index !in metadata }
}
