package top.colter.dynamic

import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import top.colter.dynamic.draw.resolveDrawLayout
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import top.colter.dynamic.config.YamlConfigService
import top.colter.dynamic.core.config.ConfigNumberKind
import top.colter.dynamic.core.config.reload
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes
import top.colter.dynamic.data.KeywordMemoryConfig

class MainConfigStoreTest {
    @Test
    fun keywordMemoryPrefixesRoundTripAndRejectAmbiguousConfiguration() {
        val service = YamlConfigService(createTempDirectory("keyword-prefix-config"))
        val store = MainConfigStore(service)
        val initial = store.loadOrCreate { "token" }
        assertEquals(listOf("记忆"), initial.keywordMemory.prefixes)

        val accepted = KeywordMemoryConfig(listOf("记忆", "记住", "Save", "Save as"))
        store.save(initial.copy(keywordMemory = accepted))
        val restored = service.reload<MainDynamicConfig>(MainDynamicConfig.CONFIG_ID).keywordMemory
        assertEquals(accepted, restored)
        assertEquals("Plan", restored.keywordFrom("SAVE AS Plan"))
        assertEquals("本周直播表", restored.keywordFrom("记住本周直播表"))
        assertFailsWith<IllegalArgumentException> {
            store.save(initial.copy(keywordMemory = KeywordMemoryConfig(listOf("Save", " save "))))
        }
        assertFailsWith<IllegalArgumentException> {
            store.save(initial.copy(keywordMemory = KeywordMemoryConfig(listOf("/db remember"))))
        }
        assertEquals(accepted, store.current().keywordMemory)
    }

    @Test
    fun legacyTemplatesMigrateOnceAndPreserveExplicitOverrides() {
        val service = YamlConfigService(createTempDirectory("unified-template-migration"))
        val path = service.resolvePath(MainDynamicConfig.CONFIG_ID)
        val original = """
            templates:
              dynamic: '{name}'
              video: '新视频模板'
              manualQuery:
                dynamic: '手动查询'
            linkParsing:
              templates:
                message: '{>>}{draw}\r{video}{<<}'
        """.trimIndent()
        path.writeText(original)
        val first = MainConfigStore(service).loadOrCreate { "token" }
        assertEquals("{name}", first.templates.defaults[TemplatePurposes.SUBSCRIPTION]?.get(TemplateTypes.DYNAMIC))
        assertEquals("新视频模板", first.templates.defaults[TemplatePurposes.LINK_PARSING]?.get(TemplateTypes.VIDEO))
        assertEquals("{>>}{draw}\\r{video}{<<}", first.templates.defaults[TemplatePurposes.LINK_PARSING]?.get(TemplateTypes.DYNAMIC))
        assertEquals("手动查询", first.templates.defaults[TemplatePurposes.MANUAL_QUERY]?.get(TemplateTypes.DYNAMIC))
        val backup = path.resolveSibling("main.yml.before-unified-templates.bak")
        assertEquals(original, backup.readText())
        assertTrue(java.nio.file.Files.exists(path.resolveSibling("main.yml.before-plugin-templates.bak")))
        val rewritten = path.readText()
        val second = MainConfigStore(service).loadOrCreate { "ignored" }
        assertEquals(first, second)
        assertEquals(rewritten, path.readText())
        assertEquals(original, backup.readText())
    }

    @Test
    fun defaultLegacyLinkTemplateInheritsDynamicBase() {
        val service = YamlConfigService(createTempDirectory("unified-template-default"))
        service.resolvePath(MainDynamicConfig.CONFIG_ID).writeText("""
            templates:
              dynamic: '{content}'
            linkParsing:
              templates:
                message: '{draw}'
        """.trimIndent())
        val loaded = MainConfigStore(service).loadOrCreate { "token" }
        assertEquals("{content}", loaded.templates.defaults[TemplatePurposes.SUBSCRIPTION]?.get(TemplateTypes.DYNAMIC))
        assertEquals("{content}", loaded.templates.defaults[TemplatePurposes.LINK_PARSING]?.get(TemplateTypes.DYNAMIC))
        assertEquals(null, loaded.templates.defaults[TemplatePurposes.LINK_PARSING]?.get(TemplateTypes.VIDEO))
    }

    @Test
    fun drawPlatformLayoutsRoundTripAndValidateEntries() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-draw-platform-layouts"))
        val store = MainConfigStore(configService)
        val initial = store.loadOrCreate { "token" }

        val updated = initial.copy(
            draw = initial.draw.copy(
                layout = "default",
                platformLayouts = mapOf("Bilibili" to "folio", "heibox" to "starletter"),
            ),
        )
        store.save(updated)
        val reloaded = configService.reload<MainDynamicConfig>(MainDynamicConfig.CONFIG_ID)
        assertEquals("folio", reloaded.draw.resolveDrawLayout("bilibili").layout)
        assertEquals("folio", reloaded.draw.resolveDrawLayout("BILIBILI").layout)
        assertEquals("starletter", reloaded.draw.resolveDrawLayout("heibox").layout)
        assertEquals("default", reloaded.draw.resolveDrawLayout("unknown").layout)

        assertFailsWith<IllegalArgumentException> {
            store.save(
                updated.copy(
                    draw = updated.draw.copy(
                        platformLayouts = mapOf("bilibili" to "folio", "BILIBILI" to "relay"),
                    ),
                ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            store.save(
                updated.copy(
                    draw = updated.draw.copy(
                        platformLayouts = mapOf("bilibili" to "unknown-layout"),
                    ),
                ),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            store.save(
                updated.copy(
                    draw = updated.draw.copy(
                        platformLayouts = mapOf("   " to "folio"),
                    ),
                ),
            )
        }
    }

    @Test
    fun shouldPersistGeneratedAdminToken() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val store = MainConfigStore(configService)

        val created = store.loadOrCreate { "token-1" }
        val reloaded = configService.reload<MainDynamicConfig>(MainDynamicConfig.CONFIG_ID)
        val loadedAgain = MainConfigStore(configService).loadOrCreate { "token-2" }

        assertEquals("token-1", created.webAdmin.token)
        assertEquals("token-1", reloaded.webAdmin.token)
        assertEquals("token-1", loadedAgain.webAdmin.token)
    }

    @Test
    fun shouldUseInjectedDefaultConfigOnlyWhenCreatingMainConfig() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val store = MainConfigStore(configService)

        val created = store.loadOrCreate(
            adminTokenProvider = { "token" },
            secretProvider = { "secret" },
            defaultConfigProvider = {
                MainDynamicConfig(webAdmin = WebAdminConfig(host = "0.0.0.0"))
            },
        )
        val loadedAgain = MainConfigStore(configService).loadOrCreate(
            adminTokenProvider = { "new-token" },
            secretProvider = { "new-secret" },
            defaultConfigProvider = {
                MainDynamicConfig(webAdmin = WebAdminConfig(host = "127.0.0.1"))
            },
        )

        assertEquals("0.0.0.0", created.webAdmin.host)
        assertEquals("0.0.0.0", loadedAgain.webAdmin.host)
        assertEquals("token", loadedAgain.webAdmin.token)
    }

    @Test
    fun defaultConfigAndFormShouldExposeImportantFields() {
        val config = MainDynamicConfig()
        val paths = MainConfigForms.formSpec.fields.map { it.path }

        assertEquals(DrawOutputFormat.PNG, config.draw.outputFormat)
        assertEquals(1.0, config.draw.scale)
        assertTrue(config.templates.platforms.isEmpty())
        assertEquals(0.0, config.linkParsing.videoDownload.maxFileMegabytes)
        assertFalse(config.linkParsing.platformCardLinksEnabled)

        assertContainsAll(
            paths,
            listOf(
                "draw.outputFormat",
                "draw.scale",
                "draw.themeColors",
                "draw.autoTheme",
                "draw.font.typography.autoNormalize",
                "draw.font.typography.lineHeightScale",
                "draw.font.typography.letterSpacingEm",
                "linkParsing.platformCardLinksEnabled",
                "templates",
                "linkParsing.videoDownload.prompts.downloading",
                "linkParsing.videoDownload.prompts.failed",
                "mediaDelivery.defaultProfileId",
                "mediaDelivery.profiles",
                "messageRouting.defaultPolicy.strategy",
                "messageRouting.defaultPolicy.primaryAccountId",
                "network.proxy.enabled",
                "network.proxy.type",
                "network.proxy.host",
                "network.proxy.port",
            ),
        )
        assertContainsNone(
            paths,
            listOf(
                "draw.themeColor",
                "draw.backgroundStartColor",
                "draw.backgroundEndColor",
                "draw.width",
                "linkParsing.replyOnFailure",
                "linkParsing.progressReply.enabled",
                "linkParsing.videoDownload.enabled",
                "linkParsing.templates.video",
                "linkParsing.templates.live",
                "linkParsing.templates.user",
                "linkParsing.templates.fallback",
                "linkParsing.templates.videoFile",
                "linkParsing.videoDownload.prompts.durationUnknown",
                "linkParsing.videoDownload.prompts.durationTooLong",
                "linkParsing.videoDownload.prompts.noDownloader",
                "linkParsing.videoDownload.prompts.timeout",
                "linkParsing.videoDownload.prompts.fileTooLarge",
                "outboundMedia.enabled",
            ),
        )
    }

    @Test
    fun legacyDrawWidthShouldMigrateToScale() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val path = configService.resolvePath(MainDynamicConfig.CONFIG_ID)
        path.parent.toFile().mkdirs()
        path.writeText(
            """
            draw:
              width: 1500
            webAdmin:
              token: token
            """.trimIndent(),
        )

        val loaded = MainConfigStore(configService).loadOrCreate { "new-token" }
        val rewritten = path.readText()
        val rewrittenAgain = MainConfigStore(configService).loadOrCreate { "another-token" }
        val rewrittenAfterSecondLoad = path.readText()

        assertEquals(1.5, loaded.draw.scale)
        assertEquals(1.5, rewrittenAgain.draw.scale)
        assertTrue(rewritten.contains("scale: 1.5"))
        assertFalse(rewritten.contains("width:"))
        assertEquals(rewritten, rewrittenAfterSecondLoad)
    }

    @Test
    fun drawScaleShouldRejectTooLargeValues() {
        val error = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(draw = DrawSettings(scale = 1e40)),
            )
        }

        assertTrue(error.message!!.contains("绘图倍率不能大于"))
    }

    @Test
    fun drawFontChangesShouldApplyWithoutRestart() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val store = MainConfigStore(configService)
        val current = store.loadOrCreate(
            adminTokenProvider = { "token" },
            secretProvider = { "secret" },
        )

        val result = store.save(
            current.copy(
                draw = current.draw.copy(
                    font = current.draw.font.copy(text = "NotoColorEmoji.ttf"),
                ),
            ),
        )

        assertTrue(result.changed)
        assertFalse(result.restartRequired)
        assertEquals(emptyList(), result.restartTargets)
    }

    @Test
    fun pluginCatalogConfigShouldExposeHttpsUrlAndKeepInternalLimitsHidden() {
        val paths = MainConfigForms.formSpec.fields.map { it.path }

        assertContainsAll(paths, listOf("pluginCatalog.url", "pluginCatalog.downloadTimeoutSeconds"))
        assertContainsNone(paths, listOf("pluginCatalog.cacheSeconds", "pluginCatalog.maxDownloadMegabytes"))

        val error = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(
                    pluginCatalog = PluginCatalogConfig(url = "http://example.com/catalog.json"),
                ),
            )
        }

        assertTrue(error.message!!.contains("https"))
    }

    @Test
    fun networkProxyConfigShouldStayLightweightAndValidateOnlyWhenEnabled() {
        val paths = MainConfigForms.formSpec.fields.map { it.path }

        assertContainsAll(
            paths,
            listOf(
                "network.proxy.enabled",
                "network.proxy.type",
                "network.proxy.host",
                "network.proxy.port",
            ),
        )

        MainConfigForms.validate(
            MainDynamicConfig(
                webAdmin = WebAdminConfig(token = "token"),
                network = NetworkConfig(
                    proxy = NetworkProxyConfig(enabled = false, host = "", port = 7890),
                ),
            ),
        )

        val missingHost = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(
                    webAdmin = WebAdminConfig(token = "token"),
                    network = NetworkConfig(
                        proxy = NetworkProxyConfig(enabled = true, host = "", port = 7890),
                    ),
                ),
            )
        }
        assertTrue(missingHost.message!!.contains("代理主机"))

        val invalidPort = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(
                    webAdmin = WebAdminConfig(token = "token"),
                    network = NetworkConfig(
                        proxy = NetworkProxyConfig(enabled = true, host = "127.0.0.1", port = 0),
                    ),
                ),
            )
        }
        assertTrue(invalidPort.message!!.contains("代理端口"))
    }

    @Test
    fun hiddenImageCacheAndDeliveryConfigShouldStillValidate() {
        val paths = MainConfigForms.formSpec.fields.map { it.path }

        assertContainsAll(paths, listOf("delivery.historyRetentionDays", "delivery.cleanupCron"))
        assertContainsNone(paths, listOf("imageCache.memoryMaxMegabytes", "imageCache.memoryMaxEntries"))

        val error = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(
                    imageCache = ImageCacheConfig(memoryMaxMegabytes = -1.0),
                ),
            )
        }

        assertTrue(error.message!!.contains("图片内存缓存"))
    }

    @Test
    fun autoMediaDeliveryProfileShouldIgnoreLocalFileMappings() {
        MainConfigForms.validate(
            MainDynamicConfig(
                webAdmin = WebAdminConfig(token = "token"),
                mediaDelivery = MediaDeliveryConfig(
                    profiles = listOf(
                        MediaDeliveryProfile(
                            type = MediaDeliveryType.AUTO,
                            localFile = MediaDeliveryLocalFileConfig(
                                pathMappings = listOf(MediaDeliveryPathMapping(enabled = true)),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    fun webAdminConfigShouldHideLogBufferCapacityButStillValidate() {
        val paths = MainConfigForms.formSpec.fields.map { it.path }

        assertFalse("webAdmin.logBufferCapacity" in paths)

        val error = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(
                    webAdmin = WebAdminConfig(token = "token", logBufferCapacity = 10),
                ),
            )
        }

        assertTrue(error.message!!.contains("日志缓冲容量"))
    }

    @Test
    fun validateShouldRejectInvalidThemeColorsWithChineseMessage() {
        val error = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(MainDynamicConfig(draw = DrawSettings(themeColors = "#FE65A6;;#BFFAFF")))
        }

        assertTrue(error.message!!.contains("主题色"))
    }

    @Test
    fun mainConfigFormShouldKeepPresentationBasics() {
        val fields = MainConfigForms.formSpec.fields
        val paths = fields.map { it.path }
        val sections = fields.map { it.section }.toSet()
        val byPath = fields.associateBy { it.path }

        assertContainsAll(sections, listOf("基础设置", "推送内容", "链接解析", "发送与媒体", "系统维护"))
        assertFalse(fields.any { it.section.isBlank() })
        assertFalse(fields.any { it.label.contains("*") })

        assertEquals("基础设置", byPath.getValue("command.prefix").section)
        assertFalse(byPath.getValue("command.prefix").advanced)
        assertEquals("推送内容", byPath.getValue("draw.outputFormat").section)
        assertFalse(byPath.getValue("draw.outputFormat").advanced)
        assertEquals("推送内容", byPath.getValue("draw.font.typography.autoNormalize").section)
        assertTrue(byPath.getValue("draw.font.typography.autoNormalize").advanced)
        assertEquals("推送内容", byPath.getValue("templates").section)
        assertEquals("MESSAGE_TEMPLATES", byPath.getValue("templates").component)
        assertEquals("链接解析", byPath.getValue("linkParsing.platformCardLinksEnabled").section)
        assertFalse(byPath.getValue("linkParsing.platformCardLinksEnabled").advanced)
        assertEquals("发送与媒体", byPath.getValue("mediaDelivery.profiles").section)
        assertFalse(byPath.getValue("mediaDelivery.profiles").advanced)
        assertEquals("MEDIA_DELIVERY_PROFILES", byPath.getValue("mediaDelivery.profiles").component)
        assertEquals("HIDDEN", byPath.getValue("mediaDelivery.defaultProfileId").component)
        assertFalse(byPath.getValue("messageRouting.defaultPolicy.strategy").advanced)
        assertFalse(byPath.getValue("messageRouting.defaultPolicy.primaryAccountId").advanced)
        assertEquals("系统维护", byPath.getValue("network.proxy.enabled").section)
        assertTrue(byPath.getValue("network.proxy.enabled").advanced)
        // 插件启动钩子超时归入"系统维护"的高级配置，不再单独占一个"插件目录"分组
        assertEquals("系统维护", byPath.getValue("plugin.hookTimeoutSeconds").section)
        assertTrue(byPath.getValue("plugin.hookTimeoutSeconds").advanced)
        assertContainsNone(sections.toList(), listOf("插件目录"))

        assertContainsNone(
            paths,
            listOf(
                "webAdmin.logBufferCapacity",
                "pluginCatalog.cacheSeconds",
                "pluginCatalog.maxDownloadMegabytes",
            ),
        )
    }

    private fun assertContainsAll(actual: Collection<String>, expected: Collection<String>) {
        expected.forEach { value ->
            assertTrue(value in actual, "缺少配置字段：$value")
        }
    }

    @Test
    fun pluginHookTimeoutShouldDefaultTo60SecondsAndBeExposed() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val store = MainConfigStore(configService)
        val current = store.loadOrCreate(
            adminTokenProvider = { "token" },
            secretProvider = { "secret" },
        )

        assertEquals(60, current.plugin.hookTimeoutSeconds)
        val hookTimeoutField = MainConfigForms.formSpec.fields.single { it.path == "plugin.hookTimeoutSeconds" }
        assertEquals(ConfigNumberKind.INTEGER, hookTimeoutField.numberKind)
        assertEquals(1, hookTimeoutField.min)
        assertEquals(3_600, hookTimeoutField.max)
        assertTrue(hookTimeoutField.restartRequired)
        assertEquals("主程序", hookTimeoutField.restartTarget)

        val invalid = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(plugin = PluginConfig(hookTimeoutSeconds = 0)),
            )
        }
        assertTrue(invalid.message!!.contains("插件启动钩子超时"))

        val tooLarge = assertFailsWith<IllegalArgumentException> {
            MainConfigForms.validate(
                MainDynamicConfig(plugin = PluginConfig(hookTimeoutSeconds = 3601)),
            )
        }
        assertTrue(tooLarge.message!!.contains("插件启动钩子超时"))
    }

    @Test
    fun pluginChangeShouldRequireRestart() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val store = MainConfigStore(configService)
        val current = store.loadOrCreate(
            adminTokenProvider = { "token" },
            secretProvider = { "secret" },
        )

        val result = store.save(
            current.copy(plugin = current.plugin.copy(hookTimeoutSeconds = 120)),
        )

        assertTrue(result.changed)
        assertTrue(result.restartRequired)
        assertEquals(listOf("主程序"), result.restartTargets)
    }

    @Test
    fun currentShouldFallBackToInjectedDefaultConfigProvider() {
        val configService = YamlConfigService(createTempDirectory("dynamic-bot-main-config"))
        val store = MainConfigStore(
            configService = configService,
            defaultConfigProvider = {
                MainDynamicConfig(webAdmin = WebAdminConfig(host = "0.0.0.0"))
            },
        )

        // current() 在未显式 loadOrCreate 时，也应使用注入的 provider 创建默认配置
        val current = store.current()

        assertEquals("0.0.0.0", current.webAdmin.host)
        assertEquals(60, current.plugin.hookTimeoutSeconds)
    }

    @Test
    fun pluginHookTimeoutShouldAcceptBoundaryValues() {
        MainConfigForms.validate(
            MainDynamicConfig(
                webAdmin = WebAdminConfig(token = "token"),
                plugin = PluginConfig(hookTimeoutSeconds = 1),
            ),
        )
        MainConfigForms.validate(
            MainDynamicConfig(
                webAdmin = WebAdminConfig(token = "token"),
                plugin = PluginConfig(hookTimeoutSeconds = 3600),
            ),
        )
    }

    private fun assertContainsNone(actual: Collection<String>, removed: Collection<String>) {
        removed.forEach { value ->
            assertFalse(value in actual, "不应再展示配置字段：$value")
        }
    }
}
