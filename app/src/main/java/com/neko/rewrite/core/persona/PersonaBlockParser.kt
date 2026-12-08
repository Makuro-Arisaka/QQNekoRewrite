package com.neko.rewrite.core.persona

/**
 * Deterministic parser for `Persona` fenced code blocks following Persona Spec v1:
 *
 * ```Persona
 * name: 角色名称
 * description: 一句话简介（可选）
 * tags: 标签1, 标签2（可选）
 * ---
 * 发信人身份：...
 * ```
 */
object PersonaBlockParser {

    const val MIN_BODY_LENGTH = 20
    const val MAX_NAME_LENGTH = 32
    const val MAX_DESCRIPTION_LENGTH = 80
    const val MAX_TAGS_COUNT = 5
    const val WARN_BODY_LENGTH = 1500

    private val SEPARATOR_REGEX = Regex("""^-{3,}\s*$""")
    private val HEADER_KV_REGEX = Regex("""^([A-Za-z0-9_-]+)\s*[:：]\s*(.*)$""")
    private val TAG_SPLIT_REGEX = Regex("""[,，、]+""")
    private val PROTOCOL_LEAK_KEYWORDS = listOf(
        "<source_msg>",
        "</source_msg>",
        "<seg ",
        "【最高优先级视角铁律】",
        "发信人语气润色器"
    )

    fun parse(rawBlockContent: String): PersonaParseResult {
        val normalized = rawBlockContent
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()

        if (normalized.isEmpty()) {
            return PersonaParseResult.Invalid(
                errors = listOf("Persona 代码块内容为空"),
                fallbackPrompt = null
            )
        }

        val lines = normalized.lines()
        val separatorIndex = lines.indexOfFirst { SEPARATOR_REGEX.matches(it.trim()) }

        val errors = mutableListOf<String>()
        if (separatorIndex < 0) {
            errors += "缺少独立的 `---` 分隔线（需放在头部字段与人设正文之间）"
            val fallback = normalized.takeIf { it.length >= MIN_BODY_LENGTH }
            return PersonaParseResult.Invalid(errors = errors, fallbackPrompt = fallback)
        }

        val headerLines = lines.subList(0, separatorIndex)
        val bodyLines = lines.subList(separatorIndex + 1, lines.size)

        val headers = parseHeaders(headerLines)
        val rawName = headers["name"].orEmpty()
        val name = cleanScalarValue(rawName)
        val description = cleanScalarValue(
            headers["description"] ?: headers["desc"] ?: headers["summary"].orEmpty()
        ).take(MAX_DESCRIPTION_LENGTH)
        val specVersion = cleanScalarValue(headers["spec"].orEmpty()).ifBlank { "1" }
        val tags = parseTags(headers["tags"].orEmpty())

        val bodyPrompt = bodyLines.joinToString("\n").trim()

        if (name.isEmpty()) {
            errors += "缺少必填头部字段 `name`"
        } else if (name.length > MAX_NAME_LENGTH) {
            errors += "`name` 长度不能超过 $MAX_NAME_LENGTH 个字（当前 ${name.length} 字）"
        }

        if (bodyPrompt.length < MIN_BODY_LENGTH) {
            errors += "分隔线下方的人设正文过短（至少需 $MIN_BODY_LENGTH 个字，当前 ${bodyPrompt.length} 字）"
        }

        if (bodyPrompt.contains("```")) {
            errors += "人设正文中禁止嵌套 ``` 代码围栏"
        }

        if (errors.isNotEmpty()) {
            val fallback = bodyPrompt.takeIf { it.length >= MIN_BODY_LENGTH && !it.contains("```") }
            return PersonaParseResult.Invalid(errors = errors, fallbackPrompt = fallback)
        }

        val warnings = buildWarnings(bodyPrompt)
        return PersonaParseResult.Valid(
            ParsedPersonaBlock(
                name = name,
                description = description,
                tags = tags,
                specVersion = specVersion,
                prompt = bodyPrompt,
                warnings = warnings
            )
        )
    }

    private fun parseHeaders(lines: List<String>): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val match = HEADER_KV_REGEX.matchEntire(trimmed) ?: continue
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim()
            if (!map.containsKey(key)) {
                map[key] = value
            }
        }
        return map
    }

    private fun parseTags(rawTags: String): List<String> {
        if (rawTags.isBlank()) return emptyList()
        return cleanScalarValue(rawTags)
            .split(TAG_SPLIT_REGEX)
            .map { cleanScalarValue(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_TAGS_COUNT)
    }

    private fun cleanScalarValue(raw: String): String {
        var value = raw.trim()
        if (value.length >= 2) {
            val first = value.first()
            val last = value.last()
            val matchedQuote = (first == '"' && last == '"') ||
                (first == '\'' && last == '\'') ||
                (first == '“' && last == '”') ||
                (first == '「' && last == '」')
            if (matchedQuote) {
                value = value.substring(1, value.length - 1).trim()
            }
        }
        return value
    }

    private fun buildWarnings(prompt: String): List<PersonaWarning> {
        val warnings = mutableListOf<PersonaWarning>()
        if (!prompt.contains("改写参考") && !prompt.contains("→")) {
            warnings += PersonaWarning.MISSING_EXAMPLES
        }
        if (PROTOCOL_LEAK_KEYWORDS.any { prompt.contains(it, ignoreCase = true) }) {
            warnings += PersonaWarning.CONTAINS_PROTOCOL_LEAK
        }
        if (prompt.length > WARN_BODY_LENGTH) {
            warnings += PersonaWarning.PROMPT_TOO_LONG
        }
        return warnings
    }
}
