package com.neko.rewrite.core.model

enum class ErrorKind {
    INVALID_INPUT, AUTH, RATE_LIMIT, CLIENT, SERVER, TIMEOUT, DNS, SSL, NETWORK, PARSE, UNKNOWN
}

sealed interface RewriteOutcome {
    val finalText: String

    data class Rewritten(
        override val finalText: String,
        val fromCache: Boolean,
        val deduplicated: Boolean = false,
        val elapsedMs: Long = 0L
    ) : RewriteOutcome

    data class Unchanged(
        override val finalText: String,
        val reason: String
    ) : RewriteOutcome

    data class Fallback(
        override val finalText: String,
        val kind: ErrorKind,
        val error: String,
        val elapsedMs: Long = 0L
    ) : RewriteOutcome
}

sealed interface ProbeResult {
    val message: String
    val isSuccess: Boolean

    data class Ok(
        val code: Int,
        override val message: String = "连接正常，API Key 有效 (HTTP $code)"
    ) : ProbeResult {
        override val isSuccess: Boolean = true
    }

    data class Failure(
        val kind: ErrorKind,
        override val message: String
    ) : ProbeResult {
        override val isSuccess: Boolean = false
    }
}

sealed interface ModelsFetchResult {
    data class Success(val models: List<String>) : ModelsFetchResult
    data class Failure(val kind: ErrorKind, val message: String) : ModelsFetchResult
}
