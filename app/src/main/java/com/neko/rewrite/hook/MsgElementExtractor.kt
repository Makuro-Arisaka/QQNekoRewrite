package com.neko.rewrite.hook

import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap

/**
 * Pure Java reflection extractor for NTQQ `MsgElement` / `TextElement` lists (Fixes P1-1).
 *
 * Uses standard Java reflection with an accessible [Field] cache rather than `XposedHelpers`
 * so behavior is 100% identical in QQ ART runtime and pure JVM JUnit tests.
 */
object MsgElementExtractor {

    /** NTQQ `MsgConstant.KELEMTYPETEXT` */
    const val KELEMTYPETEXT = 1

    /** `TextElement.atType == 0` indicates plain text (non-zero indicates `@mention` / `@all`). */
    const val AT_TYPE_NONE = 0

    data class TextSegment(
        val textElement: Any,
        val content: String
    )

    private data class FieldKey(
        val ownerClass: Class<*>,
        val fieldName: String
    )

    private class CachedField(val field: Field?)

    private val fieldCache = ConcurrentHashMap<FieldKey, CachedField>()

    /**
     * Traverses method arguments to find all rewritable plain-text segments.
     *
     * Skips:
     * - Non-list arguments (`ArrayList<MsgElement>` implements [List])
     * - Elements where `elementType != 1` ([KELEMTYPETEXT]), e.g. images, stickers, replies
     * - Elements where `textElement == null`
     * - Elements where `textElement.atType != 0` (`@某人`, `@全体成员`, role/channel mentions)
     * - Elements where `textElement.content` is null or blank
     */
    fun extractRewritableSegments(args: Array<Any?>?): List<TextSegment> {
        if (args.isNullOrEmpty()) return emptyList()

        val segments = ArrayList<TextSegment>()
        for (arg in args) {
            if (arg !is List<*>) continue
            for (element in arg) {
                if (element == null) continue
                try {
                    val elementType = readIntFieldOrNull(element, "elementType") ?: continue
                    if (elementType != KELEMTYPETEXT) continue

                    val textElement = readObjectFieldOrNull(element, "textElement") ?: continue

                    val atType = readIntFieldOrNull(textElement, "atType") ?: AT_TYPE_NONE
                    if (atType != AT_TYPE_NONE) continue

                    val content = readObjectFieldOrNull(textElement, "content") as? String
                    if (!content.isNullOrBlank()) {
                        segments.add(TextSegment(textElement = textElement, content = content))
                    }
                } catch (_: Throwable) {
                    // Not a valid MsgElement/TextElement; continue scanning safely
                }
            }
        }
        return segments
    }

    /**
     * Writes [newContent] back into `textElement.content` via cached Java reflection.
     *
     * @return `true` if the `content` field was found and updated, `false` otherwise.
     */
    fun writeContent(textElement: Any, newContent: String): Boolean {
        return try {
            val field = resolveField(textElement.javaClass, "content") ?: return false
            field.set(textElement, newContent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun readIntFieldOrNull(target: Any, fieldName: String): Int? {
        val field = resolveField(target.javaClass, fieldName) ?: return null
        return (field.get(target) as? Number)?.toInt()
    }

    private fun readObjectFieldOrNull(target: Any, fieldName: String): Any? {
        val field = resolveField(target.javaClass, fieldName) ?: return null
        return field.get(target)
    }

    private fun resolveField(clazz: Class<*>, fieldName: String): Field? {
        val key = FieldKey(clazz, fieldName)
        fieldCache[key]?.let { return it.field }

        var current: Class<*>? = clazz
        var found: Field? = null
        while (current != null && current != Any::class.java) {
            try {
                found = current.getDeclaredField(fieldName).apply {
                    isAccessible = true
                }
                break
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }

        val cached = CachedField(found)
        fieldCache.putIfAbsent(key, cached)
        return found
    }
}
