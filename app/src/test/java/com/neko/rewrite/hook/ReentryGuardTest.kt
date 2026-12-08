package com.neko.rewrite.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ReentryGuardTest {

    @Test
    fun `blocks nested reentry and runs only outermost block`() {
        val guard = ReentryGuard()
        val outerRuns = AtomicInteger(0)
        val innerRuns = AtomicInteger(0)

        assertFalse(guard.isEntered)
        assertEquals(0, guard.currentDepth)

        val outerExecuted = guard.runIfNotReentered {
            outerRuns.incrementAndGet()
            assertTrue(guard.isEntered)
            assertEquals(1, guard.currentDepth)

            val innerExecuted = guard.runIfNotReentered {
                innerRuns.incrementAndGet()
            }
            assertFalse(innerExecuted)
            assertEquals(1, guard.currentDepth)
        }

        assertTrue(outerExecuted)
        assertEquals(1, outerRuns.get())
        assertEquals(0, innerRuns.get())
        assertFalse(guard.isEntered)
        assertEquals(0, guard.currentDepth)
    }

    @Test
    fun `resets depth cleanly even if inner or outer block throws`() {
        val guard = ReentryGuard()

        // Inner block throws inside a manual enter/exit or nested withGuardActive
        try {
            guard.runIfNotReentered {
                try {
                    guard.withGuardActive {
                        assertEquals(2, guard.currentDepth)
                        throw IllegalStateException("boom inside guarded replay")
                    }
                } finally {
                    // Outer block still active at depth 1
                    assertEquals(1, guard.currentDepth)
                }
            }
        } catch (_: IllegalStateException) {
            // Expected
        }

        assertFalse(guard.isEntered)
        assertEquals(0, guard.currentDepth)

        // Subsequent invocation must still run normally
        var ranAgain = false
        val executed = guard.runIfNotReentered {
            ranAgain = true
        }
        assertTrue(executed)
        assertTrue(ranAgain)
        assertEquals(0, guard.currentDepth)
    }

    @Test
    fun `withGuardActive blocks nested runIfNotReentered and cleans up on throw`() {
        val guard = ReentryGuard()
        var nestedRan = false

        try {
            guard.withGuardActive {
                assertTrue(guard.isEntered)
                assertEquals(1, guard.currentDepth)
                val executed = guard.runIfNotReentered {
                    nestedRan = true
                }
                assertFalse(executed)
                throw RuntimeException("replay failure")
            }
        } catch (_: RuntimeException) {
            // Expected
        }

        assertFalse(nestedRan)
        assertFalse(guard.isEntered)
        assertEquals(0, guard.currentDepth)
    }

    @Test
    fun `thread-local guard isolates concurrent threads`() {
        val guard = ReentryGuard()
        val enteredLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val otherThreadExecuted = CountDownLatch(1)

        val worker = Thread {
            guard.runIfNotReentered {
                enteredLatch.countDown()
                releaseLatch.await(5, TimeUnit.SECONDS)
            }
        }
        worker.start()

        assertTrue(enteredLatch.await(5, TimeUnit.SECONDS))

        // Main thread must NOT be blocked by worker thread's guard depth
        val mainRan = guard.runIfNotReentered {
            otherThreadExecuted.countDown()
        }
        assertTrue(mainRan)
        assertTrue(otherThreadExecuted.await(1, TimeUnit.SECONDS))

        releaseLatch.countDown()
        worker.join(5000)
        assertEquals(0, guard.currentDepth)
    }

    @Test
    fun `extra exit on zero depth stays at zero`() {
        val guard = ReentryGuard()
        guard.exit()
        guard.exit()
        assertEquals(0, guard.currentDepth)
        assertFalse(guard.isEntered)
    }
}
