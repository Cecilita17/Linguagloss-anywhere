package com.linguagloss.anywhere.core

/**
 * Caché LRU en memoria. Nunca se persiste en disco. La clave incluye el modo de
 * origen y el idioma destino, así que cambiar de idioma no mezcla resultados.
 */
class TranslationCache<V : Any>(private val maxEntries: Int = 600) {
    data class Key(val source: String, val target: String, val text: String)

    init { require(maxEntries > 0) }

    private val map = object : LinkedHashMap<Key, V>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, V>?): Boolean =
            size > maxEntries
    }

    @Synchronized fun get(key: Key): V? = map[key]
    @Synchronized fun put(key: Key, value: V) { map[key] = value }
    @Synchronized fun contains(key: Key): Boolean = map.containsKey(key)
    @Synchronized fun clear() = map.clear()
    @Synchronized fun size(): Int = map.size
    @Synchronized fun snapshot(): Map<Key, V> = map.toMap()
}
