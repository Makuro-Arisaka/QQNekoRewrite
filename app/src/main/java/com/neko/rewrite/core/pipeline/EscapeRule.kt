package com.neko.rewrite.core.pipeline

object EscapeRule {
    const val SKIP_PREFIX = "//"

    sealed interface Decision {
        data object Normal : Decision
        data class StripAndSkip(val strippedText: String) : Decision
        data object KeepRawAndSkip : Decision
    }

    fun evaluate(text: String): Decision {
        if (!text.startsWith(SKIP_PREFIX)) {
            return Decision.Normal
        }
        val stripped = text.removePrefix(SKIP_PREFIX).trimStart()
        return if (stripped.isNotBlank()) {
            Decision.StripAndSkip(stripped)
        } else {
            Decision.KeepRawAndSkip
        }
    }
}
