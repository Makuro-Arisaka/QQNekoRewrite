package com.neko.rewrite.core.ai

import java.util.LinkedHashMap

class RewriteCache(private val maxEntries: Int = 200) {

    private val lock = Any()

    private val store = object : LinkedHashMap<String, String>(
        minOf(maxEntries.coerceAtLeast(1), 64),
        0.75f,
        true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean {
            return size > maxEntries
        }
    }

    fun buildKey(original: String, systemPrompt: String, model: String): String {
        return "$model$SEP$systemPrompt$SEP$original"
    }

    fun get(original: String, systemPrompt: String, model: String): String? {
        return getByKey(buildKey(original, systemPrompt, model))
    }

    fun getByKey(key: String): String? {
        if (maxEntries <= 0) return null
        synchronized(lock) {
            return store[key]
        }
    }

    fun put(original: String, rewritten: String, systemPrompt: String, model: String) {
        putByKey(buildKey(original, systemPrompt, model), rewritten)
    }

    fun putByKey(key: String, rewritten: String) {
        if (maxEntries <= 0 || rewritten.isBlank()) return
        synchronized(lock) {
            store[key] = rewritten
        }
    }

    fun size(): Int = synchronized(lock) { store.size }

    fun clear() {
        synchronized(lock) {
            store.clear()
        }
    }

    companion object {
        private const val SEP = "\u0001"
    }
}
