package com.neko.rewrite.app.tile

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.neko.rewrite.R
import com.neko.rewrite.app.NekoApp

/**
 * Quick Settings Tile hosted by SystemUI for toggling global Neko rewrite on/off.
 * Decoupled from QQ multi-process lifecycle and backed by [com.neko.rewrite.sync.ModuleConfigRepository].
 */
class QuickTileService : TileService() {

    companion object {
        private const val TAG = "NekoQuickTile"
        private const val TILE_LABEL = "猫娘改写"
        private const val SUBTITLE_ACTIVE = "已启用"
        private const val SUBTITLE_INACTIVE = "已停用"

        fun refresh(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    val appContext = context.applicationContext
                    requestListeningState(
                        appContext,
                        ComponentName(appContext, QuickTileService::class.java)
                    )
                } catch (t: Throwable) {
                    Log.w(TAG, "请求磁贴刷新失败: ${t.message}")
                }
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        try {
            val config = NekoApp.repositoryOf(this).reload()
            applyTileUi(config.enabled)
        } catch (t: Throwable) {
            Log.w(TAG, "磁贴状态同步失败: ${t.message}")
        }
    }

    override fun onClick() {
        super.onClick()
        try {
            val repository = NekoApp.repositoryOf(this)
            val updated = repository.updateEnabled(!repository.reload().enabled)
            applyTileUi(updated.enabled)
        } catch (t: Throwable) {
            Log.e(TAG, "磁贴切换失败: ${t.message}", t)
        }
    }

    private fun applyTileUi(enabled: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = TILE_LABEL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (enabled) SUBTITLE_ACTIVE else SUBTITLE_INACTIVE
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_neko)
        tile.updateTile()
    }
}
