package com.neko.rewrite.hook

import android.content.Context
import com.neko.rewrite.sync.SyncContract
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

/**
 * Xposed/LSPosed module entrypoint (`assets/xposed_init` -> `com.neko.rewrite.hook.MainHook`).
 */
class MainHook : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        // P0-3 fix: strictly allow ONLY QQ main process (`com.tencent.mobileqq`).
        // Subprocesses (:MSF, :tool, :peak, :qzone, :video, etc.) are ignored completely.
        if (lpparam.packageName != SyncContract.QQ_PACKAGE ||
            lpparam.processName != SyncContract.QQ_PACKAGE
        ) {
            return
        }

        try {
            HookLogger.info(TAG, "========================================")
            HookLogger.info(TAG, "QQNekoRewrite v2 已注入宿主主进程: ${lpparam.processName}")
            HookLogger.info(TAG, "========================================")

            hookHostApplicationOnCreate(lpparam.classLoader)
            SendMsgHook.install(lpparam.classLoader)

            HookLogger.info(TAG, "所有 Hook 挂载流程已完成")
        } catch (t: Throwable) {
            HookLogger.error(TAG, "handleLoadPackage 致命异常", t)
        }
    }

    private fun hookHostApplicationOnCreate(classLoader: ClassLoader) {
        try {
            XposedHelpers.findAndHookMethod(
                BASE_APPLICATION_IMPL,
                classLoader,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            val context = param.thisObject as? Context
                            if (context == null) {
                                HookLogger.error(TAG, "BaseApplicationImpl.onCreate thisObject 不是 Context")
                                return
                            }
                            HookLogger.info(TAG, "宿主 BaseApplicationImpl.onCreate 已触发")
                            HookRuntime.init(context)
                        } catch (t: Throwable) {
                            HookLogger.error(TAG, "HookRuntime 初始化失败", t)
                        }
                    }
                }
            )
            HookLogger.info(TAG, "BaseApplicationImpl.onCreate Hook 已注册")
        } catch (t: Throwable) {
            HookLogger.error(TAG, "注册 BaseApplicationImpl.onCreate Hook 失败", t)
        }
    }

    companion object {
        private const val TAG = "MainHook"
        private const val BASE_APPLICATION_IMPL = "com.tencent.common.app.BaseApplicationImpl"
    }
}
