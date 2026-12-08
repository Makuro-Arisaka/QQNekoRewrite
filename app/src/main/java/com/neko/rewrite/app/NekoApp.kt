package com.neko.rewrite.app

import android.app.Application
import android.content.Context
import android.util.Log
import com.neko.rewrite.app.tile.QuickTileService
import com.neko.rewrite.core.ai.AiClient
import com.neko.rewrite.core.logging.NekoLogger
import com.neko.rewrite.sync.ModuleConfigRepository
import com.neko.rewrite.sync.PersonaRepository
import com.neko.rewrite.sync.StudioChatRepository

class NekoApp : Application() {

    val repository: ModuleConfigRepository by lazy {
        ModuleConfigRepository.getInstance(this).apply {
            onAfterSave = { QuickTileService.refresh(this@NekoApp) }
        }
    }

    val aiClient: AiClient by lazy {
        AiClient(logger = AppLogcatLogger)
    }

    val personaRepository: PersonaRepository by lazy {
        PersonaRepository.getInstance(this)
    }

    val studioChatRepository: StudioChatRepository by lazy {
        StudioChatRepository.getInstance(this)
    }

    override fun onCreate() {
        super.onCreate()
        // Trigger repository initialization and wire Quick Settings Tile sync hook.
        repository.onAfterSave = { QuickTileService.refresh(this) }
        syncUpgradedBuiltInPersonaIfActive()
    }

    private fun syncUpgradedBuiltInPersonaIfActive() {
        val activePrompt = repository.currentConfig.systemPrompt
        val upgradedPrompt = personaRepository.findUpgradedBuiltInPrompt(activePrompt)
        if (upgradedPrompt != null && upgradedPrompt != activePrompt.trim()) {
            repository.updateTransform(broadcast = true) { current ->
                if (current.systemPrompt.trim() == activePrompt.trim()) {
                    current.copy(systemPrompt = upgradedPrompt)
                } else {
                    current
                }
            }
        }
    }

    private object AppLogcatLogger : NekoLogger {
        override fun debug(tag: String, msg: String) {
            Log.d(tag, msg)
        }

        override fun info(tag: String, msg: String) {
            Log.i(tag, msg)
        }

        override fun warn(tag: String, msg: String) {
            Log.w(tag, msg)
        }

        override fun error(tag: String, msg: String, tr: Throwable?) {
            if (tr != null) {
                Log.e(tag, msg, tr)
            } else {
                Log.e(tag, msg)
            }
        }
    }

    companion object {
        fun repositoryOf(context: Context): ModuleConfigRepository {
            val app = context.applicationContext
            if (app is NekoApp) return app.repository
            return ModuleConfigRepository.getInstance(app).also { repo ->
                if (repo.onAfterSave == null) {
                    repo.onAfterSave = { QuickTileService.refresh(app) }
                }
            }
        }

        fun aiClientOf(context: Context): AiClient {
            val app = context.applicationContext
            return (app as? NekoApp)?.aiClient ?: AiClient(logger = AppLogcatLogger)
        }

        fun personaRepositoryOf(context: Context): PersonaRepository {
            val app = context.applicationContext
            return (app as? NekoApp)?.personaRepository ?: PersonaRepository.getInstance(app)
        }

        fun studioChatRepositoryOf(context: Context): StudioChatRepository {
            val app = context.applicationContext
            return (app as? NekoApp)?.studioChatRepository ?: StudioChatRepository.getInstance(app)
        }
    }
}
