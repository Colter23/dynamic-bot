package top.colter.dynamic.template

import java.net.URI
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MessageTextRun
import top.colter.dynamic.core.data.MessageTextStyle
import top.colter.dynamic.core.data.MessageTextAction
import top.colter.dynamic.core.data.MessageButtonStyle

/** 只解析模板原文。变量在此处仍是占位索引，正文中的标点不会被识别成排版指令。 */
internal object RichTemplate {
    const val PREFIX = "{rich}"
    private val inline = Regex("""\[\[([^|\]\n]+)\|([^|\]\n]*)(?:\|([^]\n]*))?]]|\*\*([^*\n]+)\*\*|\[([^\[\]\n]+)]\(([^()\s]*)\)""")

    /** 只去掉缺值对应的排版外壳；清理后不能留下空标题、星号或半截链接。 */
    fun cleanMissingLine(line: String, marker: String, missingLabel: Regex, trimMissing: (String) -> String?): String? {
        val plain = StringBuilder()
        val result = StringBuilder()
        var trimLine = false
        fun flushPlain() {
            if (marker in plain) {
                trimLine = true
                result.append(plain.replace(missingLabel, ""))
            } else result.append(plain)
            plain.clear()
        }
        var start = 0
        for (match in inline.findAll(line)) {
            plain.append(line, start, match.range.first)
            start = match.range.last + 1
            // 链接和按钮缺值时整体移除；加粗内容可以由多个独立字段组成。
            val styled = if (marker !in match.value) match.value else {
                match.groups[4]?.value?.replace(missingLabel, "")?.let(trimMissing)?.let { "**$it**" }
            }
            if (styled == null) plain.append(marker) else {
                // 清理标签不能越过完整的排版片段，例如 **姓名**：{area}。
                flushPlain()
                result.append(styled)
            }
        }
        plain.append(line, start, line.length)
        flushPlain()
        if (!trimLine) return result.toString()
        return trimMissing(result.toString())?.takeUnless { it == "#" || it == "##" || it == ">" }
    }

    private fun isWebUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme?.lowercase() in setOf("http", "https") && uri.host != null && uri.userInfo == null
    }

    fun render(source: String, tokens: Regex, values: List<List<MessageContent>>, format: String? = null): MessageBatch? {
        val result = mutableListOf<MessageContent>()
        val runs = mutableListOf<MessageTextRun>()
        fun flush() {
            if (runs.isEmpty()) return
            result += if (runs.all { it.style == MessageTextStyle.PLAIN && it.action == null }) {
                MessageContent.Text(runs.joinToString("") { it.text })
            } else MessageContent.Text.formatted(runs)
            runs.clear()
        }
        fun emit(value: String, style: MessageTextStyle) {
            if (value.isNotEmpty()) runs += MessageTextRun(value, style)
        }
        fun parts(value: String, style: MessageTextStyle = MessageTextStyle.PLAIN) {
            var start = 0
            for (match in tokens.findAll(value)) {
                emit(value.substring(start, match.range.first), style)
                for (item in values[match.groupValues[1].toInt()]) {
                    if (item is MessageContent.Text) emit(item.fallbackText, style)
                    else {
                        flush()
                        result += item
                    }
                }
                start = match.range.last + 1
            }
            emit(value.substring(start), style)
        }
        fun textValue(value: String): String? {
            var onlyText = true
            val text = tokens.replace(value) { token ->
                values[token.groupValues[1].toInt()].joinToString("") {
                    if (it !is MessageContent.Text) onlyText = false
                    it.fallbackText
                }
            }
            return text.takeIf { onlyText }
        }
        fun line(value: String) {
            when {
                value.startsWith("## ") -> return parts(value.drop(3), MessageTextStyle.HEADING)
                value.startsWith("# ") -> return parts(value.drop(2), MessageTextStyle.TITLE)
                value.startsWith("> ") -> return parts(value.drop(2), MessageTextStyle.QUOTE)
                value == "---" || value == "***" -> return emit("──────", MessageTextStyle.DIVIDER)
            }
            var start = 0
            for (match in inline.findAll(value)) {
                parts(value.substring(start, match.range.first))
                if (match.groups[1] != null) {
                    val label = textValue(match.groupValues[1])?.trim()
                    val raw = match.groupValues[2].trimStart()
                    val style = when (match.groupValues[3].trim().lowercase()) {
                        "primary", "solid", "4" -> MessageButtonStyle.PRIMARY
                        "danger", "red", "3" -> MessageButtonStyle.DANGER
                        else -> MessageButtonStyle.SECONDARY
                    }
                    // 只允许模板字面量声明命令和预填文本，字段值不能决定或改写命令。
                    val button = when {
                        label.isNullOrBlank() || label.any(Char::isISOControl) -> null
                        raw.startsWith("cmd:", true) || raw.startsWith('/') -> {
                            val command = (if (raw.startsWith('/')) raw else raw.drop(4)).trim()
                            command.takeIf { it.startsWith('/') && !it.startsWith("//") && it.length in 2..500 && !it.any(Char::isISOControl) }
                                ?.let { MessageTextRun(label, action = MessageTextAction.SEND_COMMAND, actionData = it, buttonStyle = style) }
                        }
                        raw.startsWith("input:", true) -> raw.drop(6)
                            .takeIf { it.isNotBlank() && it.length <= 500 && !it.any(Char::isISOControl) }
                            ?.let { MessageTextRun(label, action = MessageTextAction.INPUT_TEXT, actionData = it, buttonStyle = style) }
                        else -> textValue(raw)?.trim()?.takeIf(::isWebUrl)
                            ?.let { MessageTextRun(label, url = it, action = MessageTextAction.OPEN_URL, buttonStyle = style) }
                    }
                    if (button != null) runs += button else parts(match.value)
                } else if (match.groups[4] != null) {
                    val body = match.groupValues[4]
                    val text = textValue(body)
                    if (text == null) parts(body, MessageTextStyle.BOLD)
                    else emit(text, MessageTextStyle.BOLD)
                } else {
                    val label = textValue(match.groupValues[5])
                    val url = textValue(match.groupValues[6])?.trim()
                    when {
                        label == null || url == null -> parts(match.value)
                        url.isEmpty() -> Unit
                        isWebUrl(url) ->
                            runs += MessageTextRun(label.ifBlank { url }, MessageTextStyle.LINK, url)
                        else -> emit("$label：$url", MessageTextStyle.PLAIN)
                    }
                }
                start = match.range.last + 1
            }
            parts(value.substring(start))
        }
        source.trim('\r', '\n').lineSequence().forEachIndexed { index, value ->
            if (index > 0) emit("\n", MessageTextStyle.PLAIN)
            line(value)
        }
        flush()
        return result.takeIf { it.any { item -> item !is MessageContent.Text || item.fallbackText.isNotBlank() } }
            ?.let { MessageBatch(it, format) }
    }
}
