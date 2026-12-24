package top.colter.dynamic.template

import top.colter.dynamic.core.data.ForwardNode
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.plugin.MessageFormatDescriptor
import top.colter.dynamic.core.plugin.MessageTemplateSyntax

public data class TemplateStep(val value: String, val forward: Boolean, val fields: Set<String>, val rich: Boolean = false, val format: String? = null) {
    public val dependsOnVideo: Boolean get() = fields.any { it == "video" || it == "size" }
}

public data class CompiledMessageTemplate(val steps: List<TemplateStep>) {
    public val fields: Set<String> get() = steps.flatMap { it.fields }.toSet()
    public val requestsVideo: Boolean get() = "video" in fields
    // 一旦到达依赖边界，后面的步骤必须一起等待，不能越过视频提前发送。
    public val boundary: Int get() = if (requestsVideo) steps.indexOfFirst { it.dependsOnVideo } else steps.size
}

public data class TemplateSender(
    val id: String,
    val name: String,
    val avatar: MediaRef? = null,
    val time: Long = 0,
    val title: String = "$name 的原始内容",
)

/** 统一模板语法；字段取值及绘图、下载、出站策略由调用方提供。 */
public object MessageTemplateEngine {
    private val cache = object : LinkedHashMap<String, CompiledMessageTemplate>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CompiledMessageTemplate>?): Boolean = size > 256
    }
    private val placeholders = Regex("\\{([a-zA-Z0-9_]+)\\}")
    private val blockTags = Regex("""\{(>>|<<|format:([^{}]*)|/format)\}""")
    private val wrappedEscapes = Regex("""\\+[ \t]*\r?\n[ \t]*([nr])""")
    public val knownFields: Set<String> = TemplateCatalog.fields.map { it.key }.toSet()

    // 仅保存格式 ID，避免模板缓存持有已卸载插件。内置 markdown 在插件离线时仍能转为普通文字。
    private var richFormats = setOf("markdown")

    @Synchronized
    internal fun updateFormats(formats: List<MessageFormatDescriptor>) {
        val rich = formats.distinctBy { it.id }.filter { it.syntax == MessageTemplateSyntax.RICH }
            .mapTo(mutableSetOf("markdown")) { it.id }
        if (rich != richFormats) {
            richFormats = rich
            cache.clear()
        }
    }

    @Synchronized
    public fun compile(template: String): CompiledMessageTemplate = cache.getOrPut(template) {
        val rich = template.startsWith(RichTemplate.PREFIX)
        val value = wrappedEscapes.replace(template.removePrefix(RichTemplate.PREFIX)) { "\\${it.groupValues[1]}" }
        val steps = mutableListOf<TemplateStep>()
        fun add(text: String, forward: Boolean = false, format: String? = null) {
            val styled = if (format == null) rich else format in richFormats
            val fragments = if (forward) listOf(text) else text.split("\\r")
            for (part in fragments) {
                val fields = placeholders.findAll(part).map { it.groupValues[1] }.toSet()
                steps += TemplateStep(part, forward, fields, styled, format)
            }
        }
        var index = 0
        var forward = false
        var format: String? = null
        for (match in blockTags.findAll(value)) {
            val tag = match.groupValues[1]
            val body = value.substring(index, match.range.first)
            when (tag) {
                "<<" -> {
                    require(forward) { "合并转发模板结束标记 {<<} 缺少开始标记 {>>}" }
                    add(body, forward = true)
                    forward = false
                }
                "/format" -> {
                    require(format != null) { "自定义格式结束标记 {/format} 缺少开始标记" }
                    add(body, format = format)
                    format = null
                }
                else -> {
                    require(!forward && format == null) { "合并转发和自定义格式区块不支持嵌套" }
                    if (body.isNotEmpty()) add(body)
                    if (tag == ">>") forward = true else {
                        val id = match.groupValues[2]
                        require(MessageFormatDescriptor.isValidId(id)) { "自定义格式 ID 不合法：$id" }
                        format = id
                    }
                }
            }
            index = match.range.last + 1
        }
        require(!forward) { "合并转发模板开始标记 {>>} 缺少结束标记 {<<}" }
        require(format == null) { "自定义格式模板开始标记缺少结束标记 {/format}" }
        if (index < value.length) add(value.substring(index))
        CompiledMessageTemplate(steps)
    }

    public fun render(
        steps: List<TemplateStep>,
        sender: TemplateSender,
        resolve: (String, Boolean) -> List<MessageContent>?,
        missing: (String) -> Unit = {},
        unknown: (String) -> Unit = {},
        knownFields: Set<String> = this.knownFields,
    ): List<MessageBatch> {
        fun fragment(template: String, forward: Boolean, rich: Boolean, format: String? = null): MessageBatch? {
            val content = mutableListOf<MessageContent>()
            fun text(value: String) {
                if (value.isEmpty()) return
                val last = content.lastOrNull() as? MessageContent.Text
                if (last == null) content += MessageContent.Text(value)
                else content[content.lastIndex] = last.copy(fallbackText = last.fallbackText + value)
            }
            val input = template.replace("\\n", "\n")
            var valuePrefix = "\u0000TEMPLATE_VALUE_"
            while (valuePrefix in input) valuePrefix += "_"
            val values = mutableListOf<List<MessageContent>>()
            val source = StringBuilder()
            var position = 0
            placeholders.findAll(input).forEach { match ->
                source.append(input.substring(position, match.range.first))
                val field = match.groupValues[1]
                val result = if (forward && field == "atAll") emptyList() else resolve(field, !forward)
                when {
                    result != null && result.isNotEmpty() -> {
                        source.append(valuePrefix).append(values.size).append('\u0000')
                        values += result
                    }
                    field in knownFields -> { missing(field); source.append(MISSING) }
                    else -> { unknown(field); source.append(match.value) }
                }
                position = match.range.last + 1
            }
            source.append(input.substring(position))
            // 只清理模板文本；字段值保持隔离，避免正文、表情、URL 被当成空标签删除。
            val indexed = source.toString()
            val cleaned = cleanMissing(indexed, rich)
            val valueTokens = Regex("${Regex.escape(valuePrefix)}(\\d+)\u0000")
            if (rich) return RichTemplate.render(cleaned, valueTokens, values, format)
            position = 0
            valueTokens.findAll(cleaned).forEach { match ->
                text(cleaned.substring(position, match.range.first))
                values[match.groupValues[1].toInt()].forEach { item ->
                    if (item is MessageContent.Text) text(item.fallbackText) else content += item
                }
                position = match.range.last + 1
            }
            text(cleaned.substring(position))
            val normalized = content.toMutableList()
            (normalized.firstOrNull() as? MessageContent.Text)?.let { normalized[0] = it.copy(fallbackText = it.fallbackText.trimStart('\r', '\n')) }
            (normalized.lastOrNull() as? MessageContent.Text)?.let { normalized[normalized.lastIndex] = it.copy(fallbackText = it.fallbackText.trimEnd('\r', '\n')) }
            return normalized.filterNot { it is MessageContent.Text && it.fallbackText.isEmpty() }
                .takeIf { it.any { item -> item !is MessageContent.Text || item.fallbackText.isNotBlank() } }?.let { MessageBatch(it, format) }
        }
        return steps.mapNotNull { step ->
            if (!step.forward) fragment(step.value, false, step.rich, step.format)
            else {
                val nodes = step.value.split("\\r").mapNotNull { fragment(it, true, step.rich) }.map {
                    ForwardNode(senderId = sender.id, senderName = sender.name, senderAvatar = sender.avatar, time = sender.time, batches = listOf(it))
                }
                nodes.takeIf { it.isNotEmpty() }?.let {
                    MessageBatch(listOf(MessageContent.Forward(
                        fallbackText = "[合并转发] ${sender.title}", title = sender.title, summary = "共 ${nodes.size} 条内容",
                        sourceName = sender.name, sourceAvatar = sender.avatar, nodes = nodes,
                    )))
                }
            }
        }
    }

    private const val MISSING = "\u0000TEMPLATE_MISSING\u0000"
    private val missingLabel = Regex("[^\\s\u0000，,；;|/]*[：:][ \\t]*$MISSING")

    private fun cleanMissing(text: String, rich: Boolean): String {
        if (MISSING !in text) return text
        val lines = if (rich) text.lineSequence() else text.splitToSequence('\n')
        return lines.mapNotNull { line ->
            if (MISSING !in line) return@mapNotNull line
            if (rich) RichTemplate.cleanMissingLine(line, MISSING, missingLabel, ::trimMissing)
            else trimMissing(line.replace(missingLabel, ""))
        }.joinToString("\n")
    }

    private fun trimMissing(text: String): String? = text.replace(MISSING, "")
        .trim(' ', '\t', '，', ',', '；', ';', '|', '/', '：', ':', '-', '·')
        .takeIf { it.isNotBlank() }
}
