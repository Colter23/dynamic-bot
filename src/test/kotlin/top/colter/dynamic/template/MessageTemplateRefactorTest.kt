package top.colter.dynamic.template

import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import top.colter.dynamic.MainConfigForms
import top.colter.dynamic.MainConfigStore
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.PushTemplates
import top.colter.dynamic.WebAdminConfig
import top.colter.dynamic.admin.AdminTestPreviewRequest
import top.colter.dynamic.admin.AdminTestService
import top.colter.dynamic.config.YamlConfigService
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.PlatformId
import top.colter.dynamic.core.data.PublisherInfo
import top.colter.dynamic.core.data.PublisherKey
import top.colter.dynamic.core.data.SourceEventType
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.data.UpdateKey
import top.colter.dynamic.core.link.LinkResolution
import top.colter.dynamic.core.link.LinkResolver
import top.colter.dynamic.core.link.ParsedLink
import top.colter.dynamic.core.plugin.MessageTemplateFieldDescriptor
import top.colter.dynamic.core.plugin.MessageTemplateFieldGroup
import top.colter.dynamic.core.plugin.MessageTemplateProvider
import top.colter.dynamic.core.plugin.MessageTemplateSlotDescriptor
import top.colter.dynamic.core.plugin.PluginDescriptor
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes
import top.colter.dynamic.plugin.PluginHandle
import top.colter.dynamic.plugin.PluginInfo
import top.colter.dynamic.plugin.PluginState

class MessageTemplateRefactorTest {
    @Test
    fun `migrates templates independently of plugin startup and preserves subscription inheritance`() {
        val dir = createTempDirectory("dynamic-template-migration")
        val configFile = dir.resolve("main.yml")
        Files.writeString(
            configFile,
            """
            templates:
              dynamic: "{name} 旧全局动态"
              liveStarted: "{draw}\n{name}@直播\n{title}\n{link}"
              liveEnded: "{name} 直播结束啦!\n直播时长：{duration}"
              video: "{draw}"
              live: "{draw}"
              user: "{draw}"
              link: "{draw}"
              linkParsing:
                video: "{title} 旧全局视频"
              manualQuery:
                dynamic: ""
              platforms:
                - platformId: "BILIBILI"
                  base:
                    dynamic: "{name} B站订阅"
                  linkParsing:
                    video: ""
                  manualQuery:
                    dynamic: ""
            """.trimIndent(),
        )

        val store = MainConfigStore(YamlConfigService(dir))
        val migrated = store.loadOrCreate { "tok" }
        assertTrue(Files.exists(dir.resolve("main.yml.before-plugin-templates.bak")))
        assertEquals(
            "{name} B站订阅",
            migrated.templates.find("bilibili", TemplatePurposes.SUBSCRIPTION, TemplateTypes.DYNAMIC),
        )
        assertEquals(
            "{title} 旧全局视频",
            migrated.templates.defaults[TemplatePurposes.LINK_PARSING]?.get(TemplateTypes.VIDEO),
        )
        assertEquals(
            "{name} 旧全局动态",
            migrated.templates.defaults[TemplatePurposes.SUBSCRIPTION]?.get(TemplateTypes.DYNAMIC),
        )

        val after = store.loadOrCreate { "tok" }.templates
        assertEquals(migrated.templates, after)
        fun select(platform: String, purpose: String, type: String) = TemplateSelector.select(after, platform, purpose, type).template
        assertEquals("{name} 旧全局动态", select("weibo", TemplatePurposes.SUBSCRIPTION, TemplateTypes.DYNAMIC))
        assertEquals("{name} B站订阅", select("bilibili", TemplatePurposes.MANUAL_QUERY, TemplateTypes.DYNAMIC))
        assertEquals("{title} 旧全局视频", select("bilibili", TemplatePurposes.LINK_PARSING, TemplateTypes.VIDEO))
        assertNull(after.find("bilibili", TemplatePurposes.MANUAL_QUERY, TemplateTypes.DYNAMIC))
    }

    @Test
    fun `manual queries inherit the effective subscription unless overridden or declared`() {
        val sub = TemplatePurposes.SUBSCRIPTION
        val query = TemplatePurposes.MANUAL_QUERY
        val type = TemplateTypes.DYNAMIC
        val provider = TemplateCatalog.builtinSlot("bilibili", sub, type).copy(pluginDeclared = true, defaultTemplate = "插件动态")
        val inferred = TemplateCatalog.builtinSlot("bilibili", query, type)
        fun select(config: PushTemplates, manual: TemplateSlotDto = inferred) =
            TemplateSelector.select(config, "bilibili", query, type) { _, purpose, _ -> if (purpose == query) manual else provider }
        val common = PushTemplates(defaults = mapOf(sub to mapOf(type to "通用动态")))
        val platform = PushTemplates.of("bilibili", sub, type, "平台动态").copy(defaults = common.defaults)
        assertEquals("插件动态", select(PushTemplates()).template)
        assertEquals("通用动态", select(common).template)
        assertEquals("平台动态", select(platform).template)
        assertEquals("复用订阅推送", select(platform).source)
        val declared = inferred.copy(pluginDeclared = true, defaultTemplate = "独立查询")
        assertEquals("独立查询", select(platform, declared).template)
        assertEquals("通用查询", select(platform.copy(defaults = mapOf(query to mapOf(type to "通用查询"))), declared).template)
        assertEquals("平台查询", select(PushTemplates.of("bilibili", query, type, "平台查询"), declared).template)
        assertEquals(TemplateCatalog.fields.map { it.key }.toSet(), MessageTemplateFieldDescriptor.RESERVED)
    }

    @Test
    fun `catalog merges plugin declarations and keeps inactive settings outside the runtime index`() {
        val heiboxHandle = PluginHandle<MessageTemplateProvider>(
            info = PluginInfo(
                descriptor = PluginDescriptor(id = "heibox", name = "小黑盒社区", version = "0.3.0", mainClass = "test.Heibox"),
                capabilities = emptySet(),
                state = PluginState.ACTIVE,
                sourceJarPath = "heibox.jar",
            ),
            instance = object : MessageTemplateProvider {
                override val platformId = PlatformId.of("heibox")
                override val messageTemplates = listOf(
                    MessageTemplateSlotDescriptor(
                        purpose = TemplatePurposes.LINK_PARSING,
                        type = "game",
                        label = "游戏",
                        defaultTemplate = "{draw}",
                        fields = listOf("draw", "title", "link"),
                        extraFields = listOf(
                            MessageTemplateFieldDescriptor(
                                key = "score",
                                label = "评分",
                                group = MessageTemplateFieldGroup.STATS,
                                sampleValue = "9.6",
                            ),
                        ),
                    ),
                    MessageTemplateSlotDescriptor(
                        purpose = TemplatePurposes.SUBSCRIPTION,
                        type = "discount_alert",
                        label = "游戏折扣",
                        defaultTemplate = "{title} 折扣 {discount}",
                        fields = listOf("title"),
                        extraFields = listOf(
                            MessageTemplateFieldDescriptor("discount", "折扣", MessageTemplateFieldGroup.STATS, sampleValue = "-70%"),
                        ),
                    ),
                )
            },
        )

        val resolver = object : LinkResolver {
            override val platformId = PlatformId.of("heibox")
            override fun matchesLink(inputUrl: String) = false
            override suspend fun parseLink(inputUrl: String): ParsedLink? = null
            override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution = error("unused")
        }
        var revision = 0L
        var reads = 0
        val service = TemplateCatalogService(
            templateProviderHandles = {
                reads++
                if (revision == 0L) listOf(heiboxHandle) else emptyList()
            },
            linkResolverHandles = { listOf(PluginHandle(heiboxHandle.info, resolver)) },
            pluginRevision = { revision },
            configProvider = { MainDynamicConfig(templates = PushTemplates.of("heibox", "link_parsing", "game", "{score}")) },
        )
        val catalog = service.describe()
        assertEquals(listOf("subscription", "link_parsing"), catalog.purposes.map { it.id })
        assertNotNull(service.findSlot("heibox", TemplatePurposes.SUBSCRIPTION, "discount_alert"))
        assertFalse(catalog.purposes.any { it.id == TemplatePurposes.MANUAL_QUERY })
        val gameSlot = assertNotNull(service.findSlot("heibox", TemplatePurposes.LINK_PARSING, "game"))
        assertTrue(gameSlot.pluginDeclared)
        assertTrue("score" in gameSlot.fields)
        assertNotNull(service.findSlot("heibox", TemplatePurposes.LINK_PARSING, TemplateTypes.VIDEO))
        assertEquals(1, reads)
        revision++
        assertNull(service.findSlot("heibox", TemplatePurposes.LINK_PARSING, "game"))
        assertFalse(service.describe().slots.single { it.type == "game" }.loaded)
        assertEquals(2, reads)
    }

    @Test
    fun `real link dynamic with custom templateType renders extra fields and cleans missing ones`() = runBlocking {
        val heiboxPlatform = PlatformId.of("heibox")
        val gameSlot = TemplateSlotDto(
            platformId = "heibox",
            purpose = TemplatePurposes.LINK_PARSING,
            purposeLabel = "链接解析",
            type = "game",
            label = "游戏",
            defaultTemplate = "{draw}",
            pluginDeclared = true,
            fields = listOf("draw", "title", "link", "score", "discount"),
            extraFields = listOf(
                TemplateFieldDto("score", "评分", "stats", sampleValue = "9.6"),
                TemplateFieldDto("discount", "折扣", "stats", sampleValue = "-70%"),
            ),
        )
        val resolver = object : LinkResolver {
            override val platformId = heiboxPlatform
            override fun matchesLink(inputUrl: String) = "xiaoheihe.cn/app/topic/game/" in inputUrl
            override suspend fun parseLink(inputUrl: String) =
                ParsedLink(heiboxPlatform, "game", "pc:548430", inputUrl)
            override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
                val publisher = PublisherInfo(
                    key = PublisherKey.of("heibox", externalId = "game:pc:548430"),
                    name = "深岩银河",
                    avatar = MediaRef("", MediaKind.AVATAR),
                )
                val update = SourceUpdate(
                    key = UpdateKey.of(publisher.key, SourceEventType.DYNAMIC_CREATED, "pc:548430"),
                    publisher = publisher,
                    occurredAtEpochSeconds = 1_700_000_000L,
                    link = parsedLink.normalizedUrl,
                    payload = DynamicPayload(title = "深岩银河"),
                ).withTemplate(
                    templateType = "game",
                    templateFields = mapOf("score" to "9.6"),
                )
                return LinkResolution.Dynamic(parsedLink, update).withTemplate(
                    templateType = "game",
                    templateFields = update.templateFields,
                )
            }
        }
        val testService = AdminTestService(
            resolversProvider = { listOf(resolver) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates.forPlatform(
                        "heibox",
                        Triple(TemplatePurposes.LINK_PARSING, TemplateTypes.DYNAMIC, "错误命中帖子模板"),
                        Triple(TemplatePurposes.LINK_PARSING, "game", "{title}\\n评分：{score}\\n折扣：{discount}\\n{link}"),
                    ),
                )
            },
            storedPublisherResolver = { null },
            slotResolver = { pid, purp, typ ->
                gameSlot.takeIf { pid == "heibox" && purp == TemplatePurposes.LINK_PARSING && typ == "game" }
            },
        )

        val response = testService.preview(
            AdminTestPreviewRequest(
                mode = "REAL_LINK",
                link = "https://www.xiaoheihe.cn/app/topic/game/pc/548430",
            ),
        )
        assertEquals("heibox", response.templatePlatformId)
        assertEquals(TemplatePurposes.LINK_PARSING, response.templatePurpose)
        assertEquals("game", response.templateType)
        assertEquals("平台配置", response.templateSource)
        val text = (response.batches.single().content.single() as MessageContent.Text).fallbackText
        assertEquals("深岩银河\n评分：9.6\nhttps://www.xiaoheihe.cn/app/topic/game/pc/548430", text)
        assertTrue(response.warnings.any { "{discount}" in it && "清理" in it })
        assertFalse(response.warnings.any { "{discount}" in it && "未知" in it })
        MainConfigForms.validate(
            MainDynamicConfig(
                webAdmin = WebAdminConfig(token = "token"),
                templates = PushTemplates.of("heibox", TemplatePurposes.LINK_PARSING, "game", "{title} {score}"),
            ),
        )
    }
}
