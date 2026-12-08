package com.neko.rewrite.core.logging

interface NekoLogger {
    fun debug(tag: String, msg: String)
    fun info(tag: String, msg: String)
    fun warn(tag: String, msg: String)
    fun error(tag: String, msg: String, tr: Throwable? = null)
}

object NoOpLogger : NekoLogger {
    override fun debug(tag: String, msg: String) {}
    override fun info(tag: String, msg: String) {}
    override fun warn(tag: String, msg: String) {}
    override fun error(tag: String, msg: String, tr: Throwable?) {}
}
