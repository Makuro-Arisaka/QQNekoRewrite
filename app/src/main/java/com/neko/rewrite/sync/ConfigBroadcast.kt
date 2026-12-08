package com.neko.rewrite.sync

import android.content.Context
import android.content.Intent
import com.neko.rewrite.core.model.ModuleConfig

object ConfigBroadcast {

    fun send(context: Context, config: ModuleConfig) {
        val intent = Intent(SyncContract.ACTION_CONFIG_UPDATE).apply {
            setPackage(SyncContract.QQ_PACKAGE)
            putExtra(SyncContract.EXTRA_CONFIG_JSON, ConfigCodec.encode(config))
        }
        context.sendBroadcast(intent)
    }

    fun parseIntent(intent: Intent?): ModuleConfig? {
        if (intent == null) return null
        val action = intent.action
        if (action != null && action != SyncContract.ACTION_CONFIG_UPDATE) {
            return null
        }
        val rawJson = intent.getStringExtra(SyncContract.EXTRA_CONFIG_JSON)
        return ConfigCodec.decodeOrNull(rawJson)
    }
}
