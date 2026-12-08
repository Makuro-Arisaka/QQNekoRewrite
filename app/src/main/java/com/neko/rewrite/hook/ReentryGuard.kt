package com.neko.rewrite.hook

/**
 * Per-thread call-stack depth guard preventing duplicate interception when
 * overloaded `MsgService.sendMsg` methods delegate internally to one another (Fixes P1-2).
 */
class ReentryGuard {

    private val depthHolder = object : ThreadLocal<Int>() {
        override fun initialValue(): Int = 0
    }

    /** Current nesting depth on the calling thread (`0` when idle). */
    val currentDepth: Int
        get() = depthHolder.get() ?: 0

    /** Whether the calling thread is currently inside a guarded frame. */
    val isEntered: Boolean
        get() = currentDepth > 0

    /**
     * Increments call-stack depth on the current thread.
     * Must always be paired with [exit].
     *
     * @return `true` if this is the outermost entry (`0 -> 1`), `false` if nested (`>=1 -> >=2`).
     */
    fun enter(): Boolean {
        val previous = depthHolder.get() ?: 0
        depthHolder.set(previous + 1)
        return previous == 0
    }

    /**
     * Decrements call-stack depth on the current thread and clears the [ThreadLocal]
     * slot once depth returns to `0`.
     */
    fun exit() {
        val next = (depthHolder.get() ?: 0) - 1
        if (next <= 0) {
            depthHolder.remove()
        } else {
            depthHolder.set(next)
        }
    }

    /**
     * Executes [block] only when the current thread is not already inside a guarded frame.
     * Resets depth cleanly even if [block] throws.
     *
     * @return `true` if [block] ran, `false` if skipped due to nested reentry.
     */
    inline fun runIfNotReentered(block: () -> Unit): Boolean {
        val topLevel = enter()
        return try {
            if (topLevel) {
                block()
                true
            } else {
                false
            }
        } finally {
            exit()
        }
    }

    /**
     * Executes [block] with the reentry guard active (`depth > 0`) so any nested hooked
     * overload invoked inside [block] (e.g. during `XposedBridge.invokeOriginalMethod`)
     * bypasses re-interception.
     */
    inline fun <T> withGuardActive(block: () -> T): T {
        enter()
        return try {
            block()
        } finally {
            exit()
        }
    }

    companion object {
        val DEFAULT = ReentryGuard()
    }
}
