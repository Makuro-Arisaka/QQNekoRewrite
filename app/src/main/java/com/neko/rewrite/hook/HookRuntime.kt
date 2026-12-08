package com.neko.rewrite.hook

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.neko.rewrite.core.ai.AiClient
import com.neko.rewrite.core.ai.AiRewriteService
import com.neko.rewrite.core.ai.RewriteCache
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.sync.ConfigBroadcast
import com.neko.rewrite.sync.ConfigCodec
import com.neko.rewrite.sync.SyncContract

/**
 * Singleton runtime state inside the QQ main process.
 *
 * Manages active [ModuleConfig], signature-authenticated broadcast hot-reload (Fixes P0-2),
 * shared [AiRewriteService], and main-Looper Toast helpers.
 */
@SuppressLint("StaticFieldLeak")
object HookRuntime {

    private const val TAG = "HookRuntime"

    private val lock = Any()

    @Volatile
    private var hostContext: Context? = null

    @Volatile
    var mainHandler: Handler? = null
        private set

    @Volatile
    private var receiverRegistered: Boolean = false

    @Volatile
    var config: ModuleConfig = ModuleConfig()
        private set

    @Volatile
    var configSource: HookConfigLoader.ConfigSource = HookConfigLoader.ConfigSource.DEFAULT
        private set

    val aiClient: AiClient by lazy {
        AiClient(logger = HookLogger)
    }

    val rewriteService: AiRewriteService by lazy {
        AiRewriteService(
            aiClient = aiClient,
            cache = RewriteCache(),
            logger = HookLogger
        )
    }

    /**
     * Initializes runtime state once `BaseApplicationImpl.onCreate` completes in the QQ main process.
     */
    fun init(context: Context) {
        val loaded: HookConfigLoader.LoadedConfig
        var shouldShowStartup = false

        synchronized(lock) {
            val resolvedContext = context.applicationContext ?: context
            hostContext = resolvedContext
            mainHandler = runCatching {
                Handler(resolvedContext.mainLooper ?: Looper.getMainLooper())
            }.getOrNull()

            loaded = HookConfigLoader.loadInitial(resolvedContext)
            config = loaded.config
            configSource = loaded.source

            if (!receiverRegistered) {
                registerConfigReceiverLocked(resolvedContext)
            }
            shouldShowStartup = loaded.config.showStartupToast
        }

        HookLogger.info(
            TAG,
            "配置初始化完成: 来源=${loaded.source.label}, ts=${loaded.config.lastUpdated}, " +
                "启用=${loaded.config.enabled}, 模型=${loaded.config.model}, " +
                "APIKey=${if (loaded.config.hasValidApiKey) "已配置" else "未配置"}"
        )

        if (shouldShowStartup) {
            showStartupToast()
        }
    }

    /**
     * Registers signature-permission-protected receiver for [SyncContract.ACTION_CONFIG_UPDATE] (Fixes P0-2).
     *
     * Because [SyncContract.PERMISSION_SYNC_CONFIG] is declared with `protectionLevel="signature"`,
     * Android's ActivityManager rejects broadcasts forged by any third-party app not signed with
     * the module's key.
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerConfigReceiverLocked(context: Context) {
        try {
            val filter = IntentFilter(SyncContract.ACTION_CONFIG_UPDATE)
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    handleConfigBroadcast(ctx ?: context, intent)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    receiver,
                    filter,
                    SyncContract.PERMISSION_SYNC_CONFIG,
                    null,
                    Context.RECEIVER_EXPORTED
                )
            } else {
                context.registerReceiver(
                    receiver,
                    filter,
                    SyncContract.PERMISSION_SYNC_CONFIG,
                    null
                )
            }

            receiverRegistered = true
            HookLogger.info(
                TAG,
                "配置同步广播接收器已注册 (要求签名权限 ${SyncContract.PERMISSION_SYNC_CONFIG})"
            )
        } catch (t: Throwable) {
            HookLogger.error(TAG, "注册配置同步广播接收器失败", t)
        }
    }

    internal fun handleConfigBroadcast(context: Context, intent: Intent?) {
        if (intent?.action != SyncContract.ACTION_CONFIG_UPDATE) return

        try {
            val incoming = ConfigBroadcast.parseIntent(intent)
            if (incoming == null) {
                HookLogger.warn(TAG, "收到无效配置广播载荷，已忽略")
                return
            }

            synchronized(lock) {
                val current = config
                if (incoming.lastUpdated < current.lastUpdated) {
                    HookLogger.warn(
                        TAG,
                        "忽略过期配置广播 (incoming=${incoming.lastUpdated} < current=${current.lastUpdated})"
                    )
                    return
                }

                runCatching {
                    val prefs = context.getSharedPreferences(
                        SyncContract.PREFS_NAME,
                        Context.MODE_PRIVATE
                    )
                    ConfigCodec.writeToPreferences(prefs, incoming)
                }.onFailure { t ->
                    HookLogger.warn(TAG, "写入 QQ 本地缓存 SP 失败: ${t.message}")
                }

                config = incoming
                configSource = HookConfigLoader.ConfigSource.BROADCAST
            }

            HookLogger.info(
                TAG,
                "配置已热更新: ts=${incoming.lastUpdated}, 启用=${incoming.enabled}, 模型=${incoming.model}"
            )
        } catch (t: Throwable) {
            HookLogger.error(TAG, "处理配置更新广播失败", t)
        }
    }

    /**
     * Posts [runnable] onto the QQ main thread Looper.
     */
    fun postToMain(runnable: Runnable): Boolean {
        return try {
            val handler = mainHandler ?: run {
                val looper = hostContext?.mainLooper ?: Looper.getMainLooper() ?: return false
                Handler(looper).also { mainHandler = it }
            }
            handler.post(runnable)
        } catch (t: Throwable) {
            HookLogger.error(TAG, "postToMain 调度失败", t)
            false
        }
    }

    /**
     * Displays a short Toast safely on the QQ main thread.
     */
    fun showToast(message: String) {
        val ctx = hostContext ?: return
        postToMain(
            Runnable {
                try {
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {
                }
            }
        )
    }

    fun showStartupToast() {
        if (!config.showStartupToast) return
        showToast("🐱 NekoRewrite 已加载！")
    }

    fun showRewriteToast(original: String, rewritten: String) {
        if (!config.showToast) return
        val shortOriginal = original.take(20) + if (original.length > 20) "…" else ""
        val shortRewritten = rewritten.take(30) + if (rewritten.length > 30) "…" else ""
        showToast("🐱 已改写: $shortOriginal → $shortRewritten")
    }

    fun showFallbackToast(original: String) {
        if (!config.showToast) return
        val shortOriginal = original.take(30) + if (original.length > 30) "…" else ""
        showToast("🐱 未改写，已发送原文: $shortOriginal")
    }

    fun showSkipToast(strippedContent: String) {
        if (!config.showToast) return
        val shortContent = strippedContent.take(30) + if (strippedContent.length > 30) "…" else ""
        showToast("🐱 // 已跳过改写: $shortContent")
    }
}
