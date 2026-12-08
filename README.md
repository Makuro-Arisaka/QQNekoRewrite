# QQ NekoRewrite

基于 **LSPosed (API 93+)** 的 QQ 消息改写模块：拦截 NTQQ 底层发送管线，按自定义人设调用 OpenAI 兼容接口润色文本后无感重放发出。

---

## 核心特性

- **无感语气改写 & 防回复协议**：Hook `MsgService.sendMsg`，外层注入发信人视角协议并隔离 `<source_msg>`，避免轻量模型把提问当成来信回复；移除 `temperature` 与 `max_tokens`，自动剥离 `<think>` 思考链与多余外层引号。
- **首页「改写演练场」**：App 内直接试改任意文本，完整复用转义、过滤与改写管线并实时显示耗时。
- **AI 人设工坊（SSE 流式 + 多会话持久化）**：复用现有模型进行多轮 Markdown 对话（思考过程独立折叠），支持类 DeepSeek 历史会话抽屉管理；AI 按 `Persona Spec v1` 生成的卡片可一键存入本地人设存档。
- **本地人设存档 (SL)**：内置「懒散猫娘（默认）」与「嚣张雌小鬼」，支持新建、覆盖、重命名、删除及草稿差异覆盖提示。
- **智能安全保护**：自动保留 `@提及`、图片与表情（多段纯文本合并批处理）；`//` 开头自动去前缀直发；纯链接、纯数字（验证码/金额）与纯符号自动跳过。
- **可靠异步与安全同步**：`ThreadLocal` 防重入 + 200 条 LRU 缓存 + 单线程保序重放 + 并发合并，超时（默认 8 秒，可设 `1000–60000 ms`）自动回退原文；通过 `xposedsharedprefs` 与 `signature` 权限广播实现冷启与热更新同步，支持快捷磁贴与 Material You 动态取色。

---

## 环境要求

| 项目 | 要求 |
|---|---|
| 目标宿主 | QQ Android `9.1.35`（`com.tencent.mobileqq`） |
| 注入框架 | LSPosed（Zygisk / Riru，需 **Xposed API 93+**） |
| 系统版本 | Android 8.0+（`targetSdk = 35`，Android 12+ 支持动态取色） |
| AI 接口 | 任意兼容 OpenAI Chat Completions 与 `/models` 的服务 |

> 不建议在高于 `9.1.35` 的 QQ 版本使用，较高版本存在额外环境检测风控风险。

---

## 快速上手

1. 安装签名 APK，在 **LSPosed 管理器**启用模块并将作用域仅勾选 **QQ**。
2. 打开模块确认首页状态为 `跨进程共享配置已就绪 (API 93)`，进入「**AI 接口**」选择服务商预设（DeepSeek / OpenAI / GLM / Qwen / Kimi / SiliconFlow 或自定义），填入 API Key 后打开模型列表自动拉取可用模型并保存。
3. 在「**人设与存档**」切换内置/自定义人设，或在底栏「**工坊**」Tab 通过 AI 对话生成 `Persona` 卡片一键存入本地存档。
4. 首次配置后重启一次 QQ（之后改开关、换人设或点快捷磁贴均实时热生效）。

---

## 改写流程

```text
QQ 点击发送
  │
  ▼
SendMsgHook (三级兜底拦截 sendMsg/addSendMsg + ThreadLocal 防重入)
  │
  ▼
MsgElementExtractor (仅提取 elementType == 1 且 atType == 0 的纯文本，保留 @提及/表情/图片)
  │
  ▼
前置过滤 ──► 命中 "//" 前缀（去前缀直发）或纯链接/数字/符号（直接放行）
  │
  ▼
缓存快路径 ─► 异步队列空闲且全部文本段命中 LRU 缓存 ─► 原地替换直发
  │
  ▼
AsyncReplayDispatcher (放行 QQ UI 线程 + 单线程有界 FIFO 队列保序执行)
  │
  ▼
AiRewriteService ─► PromptBuilder (发信人视角外层协议 + <source_msg> / <seg>)
  │                ─► AiClient (在途并发去重，超时/异常自动回退原文)
  │                ─► RewriteGuard.sanitize (剥离 <think>/标签/引号，补全 URL 边界空格)
  ▼
写回 textElement.content (保留 @提及 前导空格) ─► invokeOriginalMethod 无损重放
```

---

## 架构与构建

项目执行单向依赖与双进程隔离：**仅 `hook/` 引用 Xposed API**，`core/` 保持纯 Kotlin（零 Android/Xposed 依赖），全套 16 个单元测试套件（70 项用例）可在本地 JVM 直接运行。

- `core/` — 领域模型、提示词协议与防回复护栏、`RewriteGuard`、`AiClient`（同步/SSE 流式/探测/模型拉取）、`MarkdownParser`、`PersonaBlockParser`
- `sync/` — `xposedsharedprefs` 跨进程同步、`ConfigBroadcast`、人设存档仓库 (`personas_v2.json`) 与工坊会话仓库 (`studio_chats_v1.json`)
- `hook/` — `SendMsgHook`、防重入守卫、`MsgElementExtractor`、单线程保序重放队列
- `app/` — Jetpack Compose M3 三 Tab 界面（`首页 / 工坊 / 设置`）、二级配置页与快捷磁贴服务

```bash
./gradlew testDebugUnitTest      # 运行 JVM 单元测试（Windows 请使用 gradlew.bat）
./gradlew lintDebug              # 运行 Android Lint 静态检查
./gradlew assembleDebug          # 构建 Debug APK
./gradlew assembleRelease        # 构建 Release APK（设置 KEYSTORE_PASS 时自动签名）
```

> 私钥 `*.keystore` 与构建产物已由 `.gitignore` 排除；自签 Release 需在根目录放置 `neko-rewrite.keystore` 并配置环境变量 `KEYSTORE_PASS`。

---

## 免责声明 & License

本项目仅供学习与技术交流，请勿用于骚扰或欺骗场景；改写内容由第三方模型生成，建议开启「显示改写结果 Toast」确认发出文本，使用风险由使用者自行承担。开源协议见 [LICENSE](LICENSE)。
