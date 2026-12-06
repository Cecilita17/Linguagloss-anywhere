package com.linguagloss.anywhere.core

/**
 * Caché LRU en memoria. Nunca se persiste en disco. La clave incluye el par de
 * idiomas, así que cambiar de idioma no mezcla resultados.
 */
class TranslationCache(private val maxEntries: Int = 600) {
    data class Key(val source: String, val target: String, val text: String)

    init { require(maxEntries > 0) }

    private val map = object : LinkedHashMap<Key, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, String>?): Boolean =
            size > maxEntries
    }

    @Synchronized fun get(key: Key): String? = map[key]
    @Synchronized fun put(key: Key, value: String) { map[key] = value }
    @Synchronized fun contains(key: Key): Boolean = map.containsKey(key)
    @Synchronized fun clear() = map.clear()
    @Synchronized fun size(): Int = map.size
}
