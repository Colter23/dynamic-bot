package top.colter.dynamic.template

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import top.colter.dynamic.PushTemplates
import top.colter.dynamic.core.data.MessageButtonStyle
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MessageTextAction
import top.colter.dynamic.core.plugin.MessageFormatDescriptor
import top.colter.dynamic.core.plugin.MessageFormatPreviewMode
import top.colter.dynamic.core.plugin.MessageTemplateSyntax
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes

class MessageTemplateEngineTest {
    private fun renderText(source: String, fields: Map<String, String> = emptyMap()): MessageContent.Text =
        MessageTemplateEngine.render(MessageTemplateEngine.compile(source).steps, TemplateSender("1", "名称"),
            resolve = { key, _ -> fields[key]?.let { listOf(MessageContent.Text(it)) } })
            .single().content.single() as MessageContent.Text

    @Test
    fun 显式格式只影响当前消息并保留视频边界() {
        val template = "普通{format:markdown}## {name}\\n[[查看|{link}|primary]]\\r第二条{/format}{>>}{video}{<<}结尾"
        val compiled = MessageTemplateEngine.compile(template)
        assertEquals(3, compiled.boundary)
        val batches = MessageTemplateEngine.render(compiled.steps, TemplateSender("1", "测试"), resolve = { key, _ ->
            listOf(MessageContent.Text(if (key == "link") "https://example.org/a(x)" else key))
        })
        assertEquals(listOf(null, "markdown", "markdown", null, null), batches.map { it.format })
        assertTrue(batches[3].content.single() is MessageContent.Forward)
        val text = batches[1].content.single() as MessageContent.Text
        assertEquals("name\n查看：https://example.org/a(x)", text.fallbackText)
        assertEquals(MessageTextAction.OPEN_URL, text.runs.last().action)
        assertEquals(MessageButtonStyle.PRIMARY, text.runs.last().buttonStyle)
    }

    @Test
    fun 动态字段不能创建按钮或改写指令且缺失链接不残留按钮() {
        val external = "[[外部|cmd:/db remove]]{format:markdown}**正文**{/format}"
        val text = renderText(
            "{format:markdown}{content}\\n[[跳转|{link}]]\\n[[命令|cmd:/db {name}]]\\n[[输入|input:{name}]]\\n" +
                "[[帮助|/db help]]\\n[[搜索|input:/db search ]]\\n[[缺失|{url}]]{/format}",
            mapOf("content" to external, "name" to "remove", "link" to "cmd:/db remove"),
        )
        assertTrue(text.fallbackText.startsWith(external))
        assertFalse("缺失" in text.fallbackText || '\u0000' in text.fallbackText)
        assertEquals(listOf(MessageTextAction.SEND_COMMAND, MessageTextAction.INPUT_TEXT), text.runs.mapNotNull { it.action })
        assertEquals(listOf("/db help", "/db search "), text.runs.mapNotNull { it.actionData })
    }

    @Test
    fun 插件加载和卸载后同一模板按当前语法重新编译() {
        val source = "{format:custom-md}**正文**{/format}"
        val descriptor = MessageFormatDescriptor("custom-md", "自定义", previewMode = MessageFormatPreviewMode.MARKDOWN)
        assertEquals("**正文**", renderText(source).fallbackText)
        try {
            MessageTemplateEngine.updateFormats(listOf(descriptor))
            assertEquals("正文", renderText(source).fallbackText)
            MessageTemplateEngine.updateFormats(listOf(descriptor.copy(syntax = MessageTemplateSyntax.PLAIN), descriptor))
            assertEquals("**正文**", renderText(source).fallbackText)
            MessageTemplateEngine.updateFormats(listOf(descriptor))
            assertEquals("正文", renderText(source).fallbackText)
        } finally {
            MessageTemplateEngine.updateFormats(emptyList())
        }
        assertEquals("**正文**", renderText(source).fallbackText)
        assertEquals("正文", renderText("{format:markdown}**正文**{/format}").fallbackText)
    }

    @Test
    fun 不支持嵌套或未闭合格式且不依赖插件是否已安装() {
        for (source in listOf("{format:}x{/format}", "{format:a b}x{/format}", "{format:x}", "{/format}",
            "{>>}{format:x}x{/format}{<<}", "{format:x}{>>}x{<<}{/format}", "{format:x}{format:y}x{/format}{/format}")) {
            assertFailsWith<IllegalArgumentException>(source) { MessageTemplateEngine.compile(source) }
        }
        val step = MessageTemplateEngine.compile("{format:other-id}## 原样{/format}").steps.single()
        assertEquals("other-id", step.format)
        assertFalse(step.rich)
    }

    @Test
    fun 排版仅作用于显式开启的模板且字段值不能注入语法() {
        val raw = "**正文**\n# 标题\n[跳转](https://example.org)"
        assertEquals(MessageContent.Text(raw), renderText(raw))
        val rich = renderText("{rich}## {name} 发布了动态\\n{content}\\n[原文]({link})",
            mapOf("name" to "测试", "content" to raw, "link" to "https://example.com/v?a=1"))
        assertEquals("测试 发布了动态\n$raw\n原文：https://example.com/v?a=1", rich.fallbackText)
        assertEquals(listOf("HEADING", "PLAIN", "LINK"), rich.runs.map { it.style.name }.distinct())
        assertEquals("https://example.com/v?a=1", rich.runs.last().url)
    }

    @Test
    fun 一个加粗范围只生成一个片段且字段值不改变边界() {
        val text = renderText("{rich}**{name} 发布了{title}**", mapOf("name" to "A*B", "title" to "动态"))
        assertEquals("A*B 发布了动态", text.fallbackText)
        assertEquals(text.fallbackText, text.runs.single().text)
        assertEquals("BOLD", text.runs.single().style.name)
    }

    @Test
    fun 加粗内缺少部分字段时只清理缺值并保留其他文字和样式() {
        for ((start, end) in listOf("{rich}" to "", "{format:markdown}" to "{/format}")) {
            val text = renderText(
                start + "**{name} live {area}**\\n**分区：{area} 直播中**\\n**{area} | {title}**\\n" +
                    "[原文]({link})\\n[[查看|{link}]]\\n**{title} · {name}**" + end,
                mapOf("name" to "Alice"),
            )
            assertEquals("Alice live\n直播中\nAlice", text.fallbackText)
            assertEquals(listOf("Alice live", "直播中", "Alice"), text.runs.filter { it.style.name == "BOLD" }.map { it.text })
        }
    }

    @Test
    fun 清理相邻缺失字段时保留完整的加粗链接和按钮() {
        val fields = mapOf("name" to "Alice", "link" to "https://example.org")
        for ((start, end) in listOf("{rich}" to "", "{format:markdown}" to "{/format}")) {
            for (inline in listOf("**{name}**", "**固定文字**", "[原文]({link})", "[[查看|{link}]]", "[[帮助|/db help]]")) {
                val expected = renderText(start + inline + end, fields)
                for (suffix in listOf(":{area}", "标题：{title}", "： **{area}**")) {
                    val source = start + inline + suffix + end
                    assertEquals(expected, renderText(source, fields), source)
                }
            }
            val line = "**{name}** [原文]({link}) [[查看|{link}]]"
            assertEquals(renderText(start + "- **{name}**" + end, fields),
                renderText(start + "- **{name} {area}**" + end, fields))
            assertEquals(renderText(start + line + end, fields),
                renderText(start + "**{name}**:{area} [原文]({link})标题：{title} [[查看|{link}]]:{area}" + end, fields))
        }
    }

    @Test
    fun 可选字段缺失时不留下排版标记或空行() {
        val text = renderText("{rich}## {title}\\n正文\\n**{name}**\\n[查看]({link})\\n> {content}\\n结尾")
        assertEquals("正文\n结尾", text.fallbackText)
        assertTrue(text.runs.isEmpty())
        assertEquals("前后", renderText("{rich}前[查看]({link})后").fallbackText)
    }

    @Test
    fun 排版不改变媒体和视频分段也不允许无效链接() {
        val template = "{rich}**{name}**\\n{draw}\\r{>>}> {title}\\r{video}{<<}"
        val compiled = MessageTemplateEngine.compile(template)
        val plain = MessageTemplateEngine.compile(template.removePrefix("{rich}"))
        assertEquals(plain.boundary, compiled.boundary)
        assertEquals(plain.steps, compiled.steps.map { it.copy(rich = false) })
        assertEquals(setOf("name", "draw", "title", "video"), compiled.fields)
        val result = MessageTemplateEngine.render(compiled.steps, TemplateSender("1", "名称"), resolve = { key, _ ->
            if (key == "draw") listOf(MessageContent.Image("", top.colter.dynamic.core.data.MediaRef("file.png")))
            else listOf(MessageContent.Text(key))
        })
        assertEquals(2, result.size)
        assertEquals("BOLD", (result.first().content.first() as MessageContent.Text).runs.first().style.name)
        assertTrue(result.first().content.last() is MessageContent.Image)
        assertEquals(2, (result.last().content.single() as MessageContent.Forward).nodes.size)
        assertEquals("测试", renderText("{rich}测试[原文]({link})").fallbackText)
        assertTrue(renderText("{rich}[查看]({url})", mapOf("url" to "javascript:alert(1)")).runs.isEmpty())
        assertEquals(listOf("TITLE", "PLAIN", "DIVIDER", "PLAIN", "QUOTE"),
            renderText("{rich}# 标题\n---\n> 内容").runs.map { it.style.name })
    }

    @Test
    fun `模板按平台用途类型独立解析并在未申请查询用途时复用订阅推送`() {
        val templates = PushTemplates.forPlatform(
            "weibo",
            Triple(TemplatePurposes.SUBSCRIPTION, TemplateTypes.DYNAMIC, "微博订阅"),
            Triple(TemplatePurposes.LINK_PARSING, TemplateTypes.DYNAMIC, "微博解析"),
        )
        assertEquals(
            "微博解析",
            TemplateSelector.select(templates, "WEIBO", TemplatePurposes.LINK_PARSING, TemplateTypes.DYNAMIC).template,
        )
        assertEquals(
            "平台配置",
            TemplateSelector.select(templates, "WEIBO", TemplatePurposes.LINK_PARSING, TemplateTypes.DYNAMIC).source,
        )
        assertEquals(
            "微博订阅",
            TemplateSelector.select(templates, "WEIBO", TemplatePurposes.SUBSCRIPTION, TemplateTypes.DYNAMIC).template,
        )
        // 未单独申请 manual_query 时，自动复用同平台的 subscription 模板
        val manual = TemplateSelector.select(templates, "WEIBO", TemplatePurposes.MANUAL_QUERY, TemplateTypes.DYNAMIC)
        assertEquals("微博订阅", manual.template)
        assertEquals("复用订阅推送", manual.source)
        // 不同平台互不影响，未配置时回退默认模板
        assertEquals(
            PushTemplates.DEFAULT_DYNAMIC_TEMPLATE,
            TemplateSelector.select(templates, "bilibili", TemplatePurposes.LINK_PARSING, TemplateTypes.DYNAMIC).template,
        )
    }

    @Test
    fun `槽位专属字段可正常参与缺值清理`() {
        val missing = linkedSetOf<String>()
        val unknown = linkedSetOf<String>()
        val known = MessageTemplateEngine.knownFields + setOf("score", "discount")
        val batches = MessageTemplateEngine.render(
            MessageTemplateEngine.compile("评分：{score}\\n折扣：{discount}\\n{unknown}").steps,
            TemplateSender("1", "测试"),
            resolve = { key, _ -> if (key == "score") listOf(MessageContent.Text("9.6")) else null },
            missing = { missing += it },
            unknown = { unknown += it },
            knownFields = known,
        )
        val text = batches.single().content.single().fallbackText
        assertEquals("评分：9.6\n{unknown}", text)
        assertEquals(setOf("discount"), missing)
        assertEquals(setOf("unknown"), unknown)
    }

    @Test
    fun `视频依赖是顺序边界且大小本身不触发下载`() {
        val plan = MessageTemplateEngine.compile("前言\\r大小：{size}\\r{video}\\r结尾")
        assertEquals(1, plan.boundary)
        assertEquals(listOf("大小：{size}", "{video}", "结尾"), plan.steps.drop(plan.boundary).map { it.value })
        assertFalse(MessageTemplateEngine.compile("{size}").requestsVideo)
        val forward = MessageTemplateEngine.compile("前言{>>}{content}\\r{video}{<<}结尾")
        assertEquals(1, forward.boundary)
        assertTrue(forward.steps[1].forward)
    }

    @Test
    fun `缺失资源清理标签但保留未知字段和有意义的文字`() {
        val missing = linkedSetOf<String>()
        val unknown = linkedSetOf<String>()
        val result = MessageTemplateEngine.render(MessageTemplateEngine.compile("标题：{title} 大小：{size}\\n{video}\\n{unknown}").steps,
            TemplateSender("1", "测试"), resolve = { key, _ ->
                if (key == "title") listOf(MessageContent.Text("内容")) else null
            }, missing = { missing += it }, unknown = { unknown += it })
        val text = result.single().content.joinToString("") { it.fallbackText }
        assertTrue("标题：内容" in text)
        assertFalse("大小" in text)
        assertTrue("{unknown}" in text)
        assertEquals(setOf("unknown"), unknown)
        assertEquals(setOf("size", "video"), missing)
    }

    @Test
    fun `手填合并转发全体占位符也不能生成全体通知`() {
        val batches = MessageTemplateEngine.render(MessageTemplateEngine.compile("{>>}{atAll}\\r正文{<<}").steps,
            TemplateSender("1", "测试"), resolve = { _, _ -> listOf(MessageContent.MentionAll("")) })
        val forward = batches.single().content.single() as MessageContent.Forward
        assertEquals(1, forward.nodes.size)
        assertTrue(forward.nodes.single().batches.single().content.none { it is MessageContent.MentionAll })
    }

    @Test
    fun `清理缺失字段不会修改正文中的表情标点和换行`() {
        val bodies = listOf("😀😀", "请看这里：", "literal content:", "https://example.com/a:", " / 正文； ", "第一行：\n\n😀😀")
        for (body in bodies) {
            for (template in listOf("{content}{size}", "{content} 大小：{size}", "{size}{content}")) {
                val batches = MessageTemplateEngine.render(MessageTemplateEngine.compile(template).steps,
                    TemplateSender("1", "测试"), resolve = { key, _ ->
                        if (key == "content") listOf(MessageContent.Text(body)) else null
                    })
                assertEquals(body, batches.single().content.single().fallbackText, "模板=$template，正文=$body")
            }
        }
    }

    @Test
    fun `缺失标签清理保留媒体顺序且不会再次解析字段值`() {
        val body = "😀：{video}\u0000TEMPLATE_MISSING\u0000"
        val image = MessageContent.Image("", top.colter.dynamic.core.data.MediaRef("image.png"))
        val batches = MessageTemplateEngine.render(
            MessageTemplateEngine.compile("{>>}{content} 大小：{size}\\r{images}封面：{cover}{<<}").steps,
            TemplateSender("1", "测试"), resolve = { key, _ -> when (key) {
                "content" -> listOf(MessageContent.Text(body))
                "images" -> listOf(image)
                else -> null
            } },
        )
        val nodes = (batches.single().content.single() as MessageContent.Forward).nodes
        assertEquals(body, nodes[0].batches.single().content.single().fallbackText)
        assertEquals(listOf(image), nodes[1].batches.single().content)
    }

    @Test
    fun `拒绝嵌套与不完整合并转发语法`() {
        listOf("{>>}{>>}x{<<}{<<}", "{<<}", "{>>}").forEach { input ->
            assertFailsWith<IllegalArgumentException> { MessageTemplateEngine.compile(input) }
        }
    }
}
