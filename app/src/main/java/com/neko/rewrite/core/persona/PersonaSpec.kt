package com.neko.rewrite.core.persona

/**
 * Non-blocking quality hints surfaced on a valid Persona block card.
 */
enum class PersonaWarning(val message: String) {
    MISSING_EXAMPLES("建议补充「改写参考（草稿 → 发出）」示例，可减少轻量模型退化成回复消息"),
    CONTAINS_PROTOCOL_LEAK("人设正文中疑似混入了外层协议标签（如 <source_msg> 或 <seg>），系统外层会自动注入，可考虑删去"),
    PROMPT_TOO_LONG("人设正文偏长（超过 1500 字），可能增加长思考与首字延迟")
}

data class ParsedPersonaBlock(
    val name: String,
    val description: String,
    val tags: List<String>,
    val specVersion: String,
    val prompt: String,
    val warnings: List<PersonaWarning>
)

sealed interface PersonaParseResult {
    data class Valid(val persona: ParsedPersonaBlock) : PersonaParseResult

    data class Invalid(
        val errors: List<String>,
        val fallbackPrompt: String?
    ) : PersonaParseResult
}
