package com.neko.rewrite.hook

import android.util.Log
import com.neko.rewrite.core.logging.NekoLogger
import de.robv.android.xposed.XposedBridge

/**
 * Logger implementation for the QQ host process (`com.neko.rewrite.hook`).
 *
 * Routes logs to [XposedBridge.log] in LSPosed/Xposed runtime and falls back
 * gracefully to [Log] when running inside pure JVM unit tests.
 */
object HookLogger : NekoLogger {
    private const val PREFIX = "[NekoRewrite]"
    private const val LOGCAT_TAG = "NekoRewrite"

    override fun debug(tag: String, msg: String) {
        logInternal(level = "D", tag = tag, msg = msg, tr = null)
    }

    override fun info(tag: String, msg: String) {
        logInternal(level = "I", tag = tag, msg = msg, tr = null)
    }

    override fun warn(tag: String, msg: String) {
        logInternal(level = "W", tag = tag, msg = msg, tr = null)
    }

    override fun error(tag: String, msg: String, tr: Throwable?) {
        logInternal(level = "E", tag = tag, msg = msg, tr = tr)
    }

    private fun logInternal(level: String, tag: String, msg: String, tr: Throwable?) {
        val errorSuffix = if (tr != null) " (${tr.javaClass.simpleName}: ${tr.message})" else ""
        val formatted = if (tag.isNotBlank()) {
            "$PREFIX [$level/$tag] $msg$errorSuffix"
        } else {
            "$PREFIX [$level] $msg$errorSuffix"
        }

        try {
            XposedBridge.log(formatted)
        } catch (_: Throwable) {
            runCatching {
                when (level) {
                    "D" -> Log.d(LOGCAT_TAG, formatted)
                    "I" -> Log.i(LOGCAT_TAG, formatted)
                    "W" -> Log.w(LOGCAT_TAG, formatted)
                    "E" -> if (tr != null) Log.e(LOGCAT_TAG, formatted, tr) else Log.e(LOGCAT_TAG, formatted)
                    else -> Log.i(LOGCAT_TAG, formatted)
                }
            }
        }
    }
}
