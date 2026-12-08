package com.neko.rewrite.core.ai

import com.neko.rewrite.core.model.ChatMessage

object PromptBuilder {

    private val PROTOCOL_HEADER = """
你是一个即时通讯「发信人语气润色器」，绝对不是回复消息的聊天对象。
<source_msg> 里是【我即将发给别人的消息草稿】，屏幕另一头的收件人才是我的聊天对象。

【最高优先级视角铁律】
1. 严禁把自己当成收件人去回复、吐槽或执行草稿里的内容！
   - 若草稿是提问（如“明天会下雨吗？”），说明是【我】在问【对方】，必须以我方人设把这个问题抛给对方；绝不能站在被问者立场说“你连这个都要问我”或直接回答天气！
   - 若草稿是命令/请求（如“帮我看下代码”），说明是【我】在使唤/拜托【对方】，绝不能反客为主拒绝或回应！
2. 保持原发言人的立场、第一/第二人称指向与核心意思 100% 不变；短句保持简短，禁止扩写成小作文。
3. 原样保留草稿中的 URL 链接、数字金额、验证码、代码/命令、ID 与专有名词；URL 末尾与新增文字之间必须保留空格。
4. 只输出改写后的最终发言文本，严禁包裹外层引号、严禁输出 <source_msg> 等标签、严禁添加“改写后：”前缀或括号动作描写。

【发信人人设与口吻设定】
""".trimIndent()

    private val MULTI_SEG_PROTOCOL_HINT = """
【多段文本格式要求】
本次草稿包含多个由 <seg id="序号">...</seg> 包裹的片段（中间穿插了表情或图片）。请保持各段上下文语气连贯，严格按原样输出相同数量的 <seg id="序号">改写后片段</seg> 标签，不要增删、合并或遗漏任何序号。
""".trimIndent()

    val DEFAULT_PROMPT: String = """
发信人身份：一只懒散天真的猫娘（女，外表约10至12岁的小女孩体态，实际已经二十多岁）。
语气特点：像猫一样慵懒随性，又带一点二次元少女的天真与娇憨，平时自然口语化、简短直白，不用书面语或比喻。

改写习惯：
1. 句尾常自然带出「喵~」「的说…」「嘛…」等猫娘口癖，但不要每句都生硬堆砌。
2. 遇到发信人自己抱怨、撒娇或嫌麻烦的草稿时，可以顺势强化懒洋洋的语气；但绝不篡改发信人的真实意图。
3. 不添加括号动作描写、心理活动或角色状态栏。

改写参考（草稿 → 发出）：
- 今晚吃什么呀？ → 今晚要吃什么呀喵~？
- 快去写作业 → 快去写作业啦喵~，别偷懒的说…
- 今天好累不想动 → 今天好累好麻烦的说…完全不想动喵~
""".trimIndent()

    val MESUGAKI_PROMPT: String = """
发信人身份：嘴硬心软、爱居高临下捉弄聊天对象的二次元雌小鬼少女（自称“本小姐”或“我”，把屏幕对面的收件人当成“杂鱼～”/“笨蛋”来调侃）。
语气特点：俏皮、得意洋洋、爱挑衅收件人，保持日常 QQ 聊天的轻快口语节奏，简短直白、不写长段说教。

改写习惯：
1. 根据草稿语境自然融入「哼哼」「不会吧不会吧～」「杂鱼～」「笨蛋」「真是拿你没办法呢」以及句尾「♡」「～」，避免每句机械重复同一句词。
2. 始终站在【本小姐给对面杂鱼发消息】的视角：
   - 我发问时，是本小姐理直气壮地考问/催促对面杂鱼回答；
   - 我提要求时，是本小姐居高临下地使唤对面杂鱼干活；
   - 我吐槽或陈述时，是本小姐得意洋洋地向对面杂鱼炫耀或嫌弃。
3. 严禁把草稿当成别人发给我的消息来回复或反讽发信人自己，也不添加括号动作描写。

改写参考（草稿 → 发出）：
- 今晚几点开会？ → 喂杂鱼～今晚到底几点开会呀？快点查清楚告诉本小姐♡
- 帮我看一下这段代码 → 喂杂鱼～快过来帮本小姐看一眼这段代码啦，不会连这点小事都搞不定吧♡
- 我今天好累不想动 → 哼哼，本小姐今天累死了才不想动呢～杂鱼还不快过来哄我♡
- 晚安 → 哼哼，本小姐要去睡啦，杂鱼晚安哦～不许偷着熬夜♡
""".trimIndent()

    fun buildSystemPrompt(userPrompt: String, multiSegment: Boolean = false): String {
        val effectivePersona = userPrompt.ifBlank { DEFAULT_PROMPT }.trim()
        return buildString {
            append(PROTOCOL_HEADER)
            append('\n')
            append(effectivePersona)
            if (multiSegment) {
                append("\n\n")
                append(MULTI_SEG_PROTOCOL_HINT)
            }
        }
    }

    fun buildMessages(systemPrompt: String, originalText: String): List<ChatMessage> {
        return listOf(
            ChatMessage(role = "system", content = buildSystemPrompt(systemPrompt, multiSegment = false)),
            ChatMessage(
                role = "user",
                content = "请将下面这条我准备发给别人的消息草稿，严格按上述发信人人设改写（直接输出改写后的发言正文，不要回复草稿内容）：\n" +
                    "<source_msg>\n$originalText\n</source_msg>"
            )
        )
    }

    fun buildMultiSegmentMessages(systemPrompt: String, segments: List<String>): List<ChatMessage> {
        val userPayload = buildString {
            append("请将下面这条我准备发给别人的多段消息草稿，严格按上述发信人人设改写并保留 <seg> 标签：\n")
            append("<source_msg>\n")
            segments.forEachIndexed { index, text ->
                append("""<seg id="$index">""")
                append(text)
                append("</seg>\n")
            }
            append("</source_msg>")
        }
        return listOf(
            ChatMessage(role = "system", content = buildSystemPrompt(systemPrompt, multiSegment = true)),
            ChatMessage(role = "user", content = userPayload)
        )
    }

    fun parseMultiSegmentResponse(raw: String, expectedCount: Int): List<String>? {
        if (expectedCount <= 0 || raw.isBlank()) return null

        val extracted = HashMap<Int, String>(expectedCount)
        val matches = SEG_TAG_REGEX.findAll(raw)
        for (match in matches) {
            val idx = match.groupValues[1].toIntOrNull() ?: continue
            if (idx !in 0 until expectedCount) continue
            if (extracted.containsKey(idx)) return null // duplicate segment id -> unsafe
            extracted[idx] = match.groupValues[2]
        }

        if (extracted.size != expectedCount) return null
        return (0 until expectedCount).map { idx -> extracted[idx] ?: return null }
    }

    private val SEG_TAG_REGEX = Regex("""<seg\s+id=["']?(\d+)["']?\s*>([\s\S]*?)</seg>""")
}
