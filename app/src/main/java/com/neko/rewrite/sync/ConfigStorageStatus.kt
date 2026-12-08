package com.neko.rewrite.sync

data class ConfigStorageStatus(
    val worldReadableActive: Boolean,
    val hasSavedConfig: Boolean,
    val lastUpdated: Long
)
