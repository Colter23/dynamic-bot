package top.colter.dynamic.admin

import java.nio.file.Files
import java.util.Base64
import kotlin.io.path.createTempDirectory
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import io.ktor.client.request.get
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import top.colter.dynamic.LinkParseTriggerMode
import top.colter.dynamic.LinkParsingConfig
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.PluginCatalogConfig
import top.colter.dynamic.SubscriptionConfig
import top.colter.dynamic.command.CommandRegistry
import top.colter.dynamic.core.command.CommandExecutionResult
import top.colter.dynamic.core.command.CommandHandler
import top.colter.dynamic.core.command.CommandInvocation
import top.colter.dynamic.core.command.CommandSpec
import top.colter.dynamic.core.data.CommandRole
import top.colter.dynamic.core.data.DeliveryStatus
import top.colter.dynamic.core.data.DynamicBlockKind
import top.colter.dynamic.core.data.DynamicFilterAction
import top.colter.dynamic.core.data.EntityState
import top.colter.dynamic.core.data.FilterCondition
import top.colter.dynamic.core.data.IncomingMessage
import top.colter.dynamic.core.data.IncomingMessageRecordPolicy
import top.colter.dynamic.core.data.IncomingMessageSegment
import top.colter.dynamic.core.data.IncomingProcessingResult
import top.colter.dynamic.core.data.IncomingProcessingStage
import top.colter.dynamic.core.data.Message
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MessageImportance
import top.colter.dynamic.core.data.MessageRecordPolicy
import top.colter.dynamic.core.data.MessageRecordPolicyType
import top.colter.dynamic.core.data.MessageVisibility
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.OutboundMessageKind
import top.colter.dynamic.core.data.PlatformCapability
import top.colter.dynamic.core.data.PlatformDescriptor
import top.colter.dynamic.core.data.PlatformId
import top.colter.dynamic.core.data.PublisherInfo
import top.colter.dynamic.core.data.PublisherKey
import top.colter.dynamic.core.data.PublisherKind
import top.colter.dynamic.core.data.SubscriptionEventKind
import top.colter.dynamic.core.data.SubscriptionPolicy
import top.colter.dynamic.core.data.SubscriberState
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.data.TextMatchMode
import top.colter.dynamic.core.event.SubscriptionChangedEvent
import top.colter.dynamic.core.event.SubscriptionChangeType
import top.colter.dynamic.core.link.LinkResolution
import top.colter.dynamic.core.link.LinkResolver
import top.colter.dynamic.core.link.ParsedLink
import top.colter.dynamic.core.plugin.PluginDescriptor
import top.colter.dynamic.core.plugin.FollowActionResult
import top.colter.dynamic.core.plugin.FollowActionStatus
import top.colter.dynamic.core.plugin.FollowState
import top.colter.dynamic.core.plugin.MessageButtonLimits
import top.colter.dynamic.core.plugin.MessageFormatDescriptor
import top.colter.dynamic.core.plugin.MessageFormatProvider
import top.colter.dynamic.core.plugin.MessageSinkPlugin
import top.colter.dynamic.core.plugin.MessageTargetCandidate
import top.colter.dynamic.core.plugin.PlatformDrawAssetDescriptor
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.core.plugin.PlatformDrawAssetKind
import top.colter.dynamic.core.plugin.PluginAdminApiProvider
import top.colter.dynamic.core.plugin.PluginAdminApiRequest
import top.colter.dynamic.core.plugin.PluginAdminApiResponse
import top.colter.dynamic.core.plugin.PluginAdminPageDescriptor
import top.colter.dynamic.core.plugin.PluginAdminPageProvider
import top.colter.dynamic.core.plugin.PublisherFollowPlugin
import top.colter.dynamic.core.plugin.PublisherLookupPlugin
import top.colter.dynamic.core.plugin.IncomingMessageIntent
import top.colter.dynamic.core.task.TaskDefinition
import top.colter.dynamic.core.task.TaskSchedule
import top.colter.dynamic.core.task.TaskSnapshot
import top.colter.dynamic.core.task.TaskStatus
import top.colter.dynamic.draw.DrawLayoutSource
import top.colter.dynamic.draw.DrawThemeFactory
import top.colter.dynamic.draw.resource.PlatformDrawAssetRegistry
import top.colter.dynamic.draw.PublisherThemeInitializer
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.event.Listener
import top.colter.dynamic.initTestDatabase
import top.colter.dynamic.media.KeywordResponseMediaService
import top.colter.dynamic.plugin.PluginCapability
import top.colter.dynamic.plugin.PluginHandle
import top.colter.dynamic.plugin.PluginInfo
import top.colter.dynamic.plugin.PluginState
import top.colter.dynamic.plugin.PluginTaskInfo
import top.colter.dynamic.plugin.PluginManager
import top.colter.dynamic.repository.DynamicFilterRuleRepository
import top.colter.dynamic.repository.IncomingAuditWriteRequest
import top.colter.dynamic.repository.IncomingMessageAuditRepository
import top.colter.dynamic.repository.IncomingProcessingWriteRequest
import top.colter.dynamic.repository.LinkParseTargetConfigRepository
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.PersistenceManager
import top.colter.dynamic.repository.PublisherDrawThemeRepository
import top.colter.dynamic.repository.PublisherRepository
import top.colter.dynamic.repository.SubscriberRepository
import top.colter.dynamic.repository.SubscriptionRepository
import top.colter.dynamic.testPublisherInfo
import top.colter.dynamic.table.MessageDeliveryTable
import java.io.File
import kotlin.time.Duration.Companion.seconds
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import top.colter.dynamic.task.DefaultTaskScheduler

class AdminServerTest {
    @Test
    fun templateFormatsShouldExposeSharedButtonLimitsAcrossProviders() {
        class Sink(override val transportId: String, limits: MessageButtonLimits?) : MessageSinkPlugin, MessageFormatProvider {
            override val supportedTargetPlatforms = emptySet<PlatformId>()
            override val providedMessageFormats = listOf(MessageFormatDescriptor("markdown", "Markdown", buttonLimits = limits))
            val info = PluginInfo(PluginDescriptor(transportId, transportId, "1.0.0", "Sink"),
                setOf(PluginCapability.MESSAGE_SINK), PluginState.ACTIVE, "$transportId.jar")
        }
        val sinks = listOf(Sink("a", null), Sink("b", MessageButtonLimits(20, 10, 4)), Sink("c", MessageButtonLimits(25, 8, 5)))
        val service = AdminService(
            pluginProvider = { emptyList() },
            publisherLookupResolver = { null }, publisherFollowResolver = { null }, configProvider = { MainDynamicConfig() },
            messageSinkProvider = { sinks.map { PluginHandle<MessageSinkPlugin>(it.info, it) } },
            messageFormatProvider = { sinks.map { PluginHandle<MessageFormatProvider>(it.info, it) } },
        )
        val format = service.templateFormats().single()
        assertEquals(MessageButtonLimits(20, 8, 4), format.buttonLimits)
        assertEquals(listOf("a", "b", "c"), format.supportedSinkIds)
    }

    @Test
    fun adminStaticRoutesShouldServeShellAssetsAndPageFragments() = testApplication {
        application {
            adminModule(staticRouteContext())
        }

        val shell = client.get("/admin")
        val css = client.get("/admin/assets/admin.css")
        val contentCss = client.get("/admin/assets/atelier-content.css")
        val js = client.get("/admin/assets/shell.js")
        val page = client.get("/admin/pages/dashboard.html")
        val messagesPage = client.get("/admin/pages/messages.html")
        val keywordsPage = client.get("/admin/pages/keywords.html")
        val tasksPage = client.get("/admin/pages/tasks.html")
        val illegal = client.get("/admin/pages/%2e%2e/x")

        assertEquals(HttpStatusCode.OK, shell.status)
        assertTrue(shell.bodyAsText().contains("/admin/assets/shell.js"))
        assertEquals(HttpStatusCode.OK, css.status)
        assertTrue(css.bodyAsText().contains(":root"))
        assertEquals(HttpStatusCode.OK, contentCss.status)
        assertTrue(contentCss.bodyAsText().contains("bulk-row-check"))
        assertEquals(HttpStatusCode.OK, js.status)
        assertTrue(js.bodyAsText().contains("/admin/pages/dashboard.js"))
        assertTrue(js.bodyAsText().contains("/admin/pages/tasks.js"))
        val configs = client.get("/admin/pages/configs.js?_retry=1")
        assertEquals(HttpStatusCode.OK, configs.status)
        assertEquals(ContentType.Text.JavaScript, configs.contentType()?.withoutParameters())
        assertTrue(configs.bodyAsText().contains("export async function mount"))
        val preview = client.get("/admin/assets/layouts/relay-video.webp")
        assertEquals(HttpStatusCode.OK, preview.status)
        assertEquals(ContentType("image", "webp"), preview.contentType()?.withoutParameters())
        assertEquals("WEBP", preview.bodyAsBytes().decodeToString(8, 12))
        assertEquals(HttpStatusCode.OK, page.status)
        assertTrue(page.bodyAsText().contains("data-page-root"))
        assertEquals(HttpStatusCode.OK, messagesPage.status)
        assertTrue(messagesPage.bodyAsText().contains("data-page=\"messages\""))
        assertEquals(HttpStatusCode.OK, keywordsPage.status)
        assertTrue(keywordsPage.bodyAsText().contains("data-page=\"keywords\""))
        assertEquals(HttpStatusCode.OK, tasksPage.status)
        assertTrue(tasksPage.bodyAsText().contains("data-page=\"tasks\""))
        assertTrue(illegal.status.value in 400..404)
    }

    @Test
    fun adminApiShouldKeepBearerTokenAuthorization() = testApplication {
        application {
            adminModule(staticRouteContext())
        }

        val unauthorized = client.get("/api/plugins")
        val authorized = client.get("/api/plugins") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
        assertEquals(HttpStatusCode.OK, authorized.status)
    }

    @Test
    fun keywordApiAcceptsWeeklyMemoryAndRejectsConflictingAliases() = testApplication {
        initTestDatabase("admin-keyword-rules")
        application { adminModule(staticRouteContext()) }

        val saved = client.post("/api/keyword-responses") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{
                "keyword":"本周直播表","aliases":["直播表","Schedule"],"requireBotMention":true,
                "platformId":"example","targetKind":"CHANNEL",
                "memory":{"expiry":{"type":"WEEKLY","dayOfWeek":1,"time":"08:30","zoneId":"Asia/Shanghai"}}
            }""".trimIndent())
        }
        assertEquals(HttpStatusCode.OK, saved.status, saved.bodyAsText())
        val listing = client.get("/api/keyword-responses") { header(HttpHeaders.Authorization, "Bearer test-token") }
        assertEquals(HttpStatusCode.OK, listing.status)
        val definition = Json.parseToJsonElement(listing.bodyAsText()).jsonObject.getValue("definitions").jsonArray.single().jsonObject.getValue("definition").jsonObject
        assertEquals("example", definition.getValue("platformId").jsonPrimitive.content)
        assertEquals("true", definition.getValue("requireBotMention").jsonPrimitive.content)
        assertEquals(listOf("直播表", "Schedule"), definition.getValue("aliases").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("WEEKLY", definition.getValue("memory").jsonObject.getValue("expiry").jsonObject.getValue("type").jsonPrimitive.content)

        val duplicate = client.post("/api/keyword-responses") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"keyword":"other","aliases":["SCHEDULE"],"platformId":"example","targetKind":"CHANNEL","memory":{}}""")
        }
        assertEquals(HttpStatusCode.BadRequest, duplicate.status)
        val commandAlias = client.post("/api/keyword-responses") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"keyword":"other","aliases":["/db help"],"memory":{}}""")
        }
        assertEquals(HttpStatusCode.BadRequest, commandAlias.status)
    }

    @Test
    fun keywordApiProtectsAndManagesUploadedImages() = testApplication {
        initTestDatabase("admin-keyword-api")
        val library = createTempDirectory("admin-keyword-media")
        val config = MainDynamicConfig()
        val media = KeywordResponseMediaService({ config }, library)
        application { adminModule(staticRouteContext(keywordMedia = media)) }
        val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aX1sAAAAASUVORK5CYII=")
        val fakeImage = byteArrayOf(0, 1, 2)

        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/keyword-responses").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/keyword-response-media") { setBody(png) }.status)
        val invalid = client.post("/api/keyword-response-media") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Image.PNG)
            setBody(fakeImage)
        }
        assertEquals(HttpStatusCode.BadRequest, invalid.status)

        val upload = client.post("/api/keyword-response-media") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Image.PNG)
            setBody(png)
        }
        assertEquals(HttpStatusCode.OK, upload.status)
        val uri = Json.parseToJsonElement(upload.bodyAsText()).jsonObject.getValue("uri").jsonPrimitive.content
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/media/image") { parameter("uri", uri) }.status)
        val preview = client.get("/api/media/image") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            parameter("uri", uri)
        }
        assertEquals(HttpStatusCode.OK, preview.status)
        assertEquals("image/png", preview.headers[HttpHeaders.ContentType])
        assertTrue(png.contentEquals(preview.bodyAsBytes()))

        val save = client.post("/api/keyword-responses") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"keyword":"schedule","defaultBatches":[{"content":[{"type":"IMAGE","fallbackText":"","image":{"uri":"$uri","kind":"IMAGE"}}]}]}""")
        }
        assertEquals(HttpStatusCode.OK, save.status, save.bodyAsText())
        val id = Json.parseToJsonElement(save.bodyAsText()).jsonObject.getValue("id").jsonPrimitive.content
        assertEquals(HttpStatusCode.Unauthorized, client.delete("/api/keyword-responses/$id").status)
        assertEquals(HttpStatusCode.OK, client.delete("/api/keyword-responses/$id") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }.status)
        Files.list(library).use { paths ->
            assertFalse(paths.anyMatch { Files.isRegularFile(it) })
        }
        assertEquals(HttpStatusCode.NotFound, client.get("/api/media/image") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            parameter("uri", uri)
        }.status)
    }

    @Test
    fun adminShouldServePluginAdminPagesResourcesAndApi() = testApplication {
        val plugin = FakeAdminPagePlugin()
        val manager = PluginManager(pluginDirPath = createTempDirectory("admin-plugin-pages").toString())
        manager.registerPluginForTest(
            descriptor = PluginDescriptor(
                id = "translate-plugin",
                name = "Translate Plugin",
                version = "1.0.0",
                mainClass = plugin::class.java.name,
            ),
            instance = plugin,
            state = PluginState.ACTIVE,
            classLoader = plugin::class.java.classLoader,
        )
        application {
            adminModule(staticRouteContext(pluginManager = manager))
        }

        val pages = client.get("/api/plugin-admin-pages") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        val html = client.get("/admin/plugins/translate-plugin/pages/rules/test-plugin-page.html?v=1.0.0-test")
        val js = client.get("/admin/plugins/translate-plugin/pages/rules/test-plugin-page.js?v=1.0.0-test")
        val api = client.post("/api/plugins/translate-plugin/admin/rules") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"name":"demo"}""")
        }

        assertEquals(HttpStatusCode.OK, pages.status)
        assertTrue(pages.bodyAsText().contains("\"pluginId\":\"translate-plugin\""))
        assertTrue(pages.bodyAsText().contains("\"pageId\":\"rules\""))
        assertEquals(HttpStatusCode.OK, html.status)
        assertTrue(html.bodyAsText().contains("test-plugin-page"))
        assertEquals(ContentType.Text.Html, html.contentType()?.withoutParameters())
        assertEquals(HttpStatusCode.OK, js.status)
        assertTrue(js.bodyAsText().contains("export function mount"))
        assertEquals(HttpStatusCode.OK, api.status)
        assertTrue(api.bodyAsText().contains("\"path\":\"rules\""))
        assertTrue(api.bodyAsText().contains("\"method\":\"POST\""))

        manager.shutdown()
    }

    @Test
    fun adminApiShouldServeRegisteredCommands() = testApplication {
        val registry = CommandRegistry().apply {
            register(
                FakeCommandHandler(
                    CommandSpec(
                        path = listOf("link", "set"),
                        aliases = listOf(listOf("link", "config")),
                        description = "设置链接解析触发方式",
                        usage = "link set <off|mention|always>",
                        requiredRole = CommandRole.MANAGER,
                    )
                ),
                "main",
            )
        }
        val service = AdminService(
            pluginProvider = { emptyList() },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = { MainDynamicConfig() },
            commandRegistry = registry,
        )
        application {
            adminModule(
                AdminServerContext(
                    token = "test-token",
                    service = service,
                    loginService = AdminLoginService(loginProviderResolver = { null }),
                )
            )
        }

        val response = client.get("/api/commands") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("\"pathText\":\"link set\""))
        assertTrue(body.contains("\"aliases\":[[\"link\",\"config\"]]"))
        assertTrue(body.contains("\"requiredRole\":\"MANAGER\""))
    }

    @Test
    fun adminApiShouldServeAndOperateMainTasks() = testApplication {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scheduler = DefaultTaskScheduler(scope)
        scheduler.start(
            TaskDefinition(
                id = "main-demo",
                name = "测试主任务",
                description = "用于后台任务 API 测试",
                schedule = TaskSchedule.FixedDelay(1.seconds),
                action = {},
            )
        )
        try {
            val service = AdminService(
                pluginProvider = { emptyList() },
                publisherLookupResolver = { null },
                publisherFollowResolver = { null },
                configProvider = { MainDynamicConfig() },
                mainTaskScheduler = scheduler,
            )
            application {
                adminModule(
                    AdminServerContext(
                        token = "test-token",
                        service = service,
                        loginService = AdminLoginService(loginProviderResolver = { null }),
                    )
                )
            }

            val list = client.get("/api/tasks") {
                header(HttpHeaders.Authorization, "Bearer test-token")
            }
            val stopped = client.post("/api/tasks/stop?ownerType=MAIN&ownerId=main&taskId=main-demo") {
                header(HttpHeaders.Authorization, "Bearer test-token")
            }
            val restarted = client.post("/api/tasks/start?ownerType=MAIN&ownerId=main&taskId=main-demo") {
                header(HttpHeaders.Authorization, "Bearer test-token")
            }

            assertEquals(HttpStatusCode.OK, list.status)
            assertTrue(list.bodyAsText().contains("\"id\":\"main-demo\""))
            assertTrue(list.bodyAsText().contains("\"name\":\"测试主任务\""))
            assertTrue(list.bodyAsText().contains("\"description\":\"用于后台任务 API 测试\""))
            assertTrue(list.bodyAsText().contains("\"scheduleType\":\"FIXED_DELAY\""))
            assertEquals(HttpStatusCode.OK, stopped.status)
            assertTrue(stopped.bodyAsText().contains("\"status\":\"CANCELLED\""))
            assertEquals(HttpStatusCode.OK, restarted.status)
            assertTrue(restarted.bodyAsText().contains("\"status\":\"RUNNING\""))
        } finally {
            runBlocking { scheduler.shutdown() }
            scope.cancel()
        }
    }

    @Test
    fun adminServiceShouldServeAndOperatePluginTasks() = runBlocking {
        var snapshot = TaskSnapshot(
            id = "plugin-poll",
            name = "插件轮询",
            description = "测试插件任务描述",
            status = TaskStatus.CANCELLED,
            schedule = TaskSchedule.Once,
            retryBackoffMillis = 5000,
            nextRunAtMillis = null,
            lastRunAtMillis = 100,
            lastSuccessAtMillis = 100,
            runCount = 1,
            lastErrorSummary = null,
        )
        val pluginTask = {
            PluginTaskInfo(
                pluginId = "bilibili",
                pluginName = "Bilibili",
                pluginVersion = "0.0.1",
                pluginState = PluginState.ACTIVE,
                task = snapshot,
            )
        }
        val service = AdminService(
            pluginProvider = { emptyList() },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = { MainDynamicConfig() },
            pluginTaskProvider = { listOf(pluginTask()) },
            pluginTaskResolver = { pluginId, taskId ->
                pluginTask().takeIf { pluginId == it.pluginId && taskId == it.task.id }
            },
            pluginTaskStarter = { _, _ ->
                snapshot = snapshot.copy(status = TaskStatus.RUNNING)
                true
            },
            pluginTaskStopper = { _, _ ->
                snapshot = snapshot.copy(status = TaskStatus.CANCELLED)
                true
            },
            pluginTaskRestarter = { _, _ ->
                snapshot = snapshot.copy(status = TaskStatus.RUNNING, runCount = snapshot.runCount + 1)
                true
            },
        )

        val listed = service.tasks().tasks.single()
        val started = service.startTask("PLUGIN", "bilibili", "plugin-poll")
        val restarted = service.restartTask("PLUGIN", "bilibili", "plugin-poll")

        assertEquals("PLUGIN", listed.ownerType)
        assertEquals("Bilibili", listed.ownerName)
        assertEquals("插件轮询", listed.name)
        assertEquals("测试插件任务描述", listed.description)
        assertEquals("ONCE", listed.scheduleType)
        assertEquals("RUNNING", started.status)
        assertTrue(started.changed)
        assertEquals("RUNNING", restarted.status)
        assertTrue(restarted.changed)
        assertEquals(2L, service.tasks().tasks.single().runCount)
    }

    @Test
    fun adminApiShouldServePluginCatalog() = testApplication {
        val catalog = """
            {
              "schemaVersion": 2,
              "plugins": [
                {
                  "id": "demo-plugin",
                  "name": "Demo Plugin",
                  "release": {
                    "provider": "GITHUB_RELEASE",
                    "repository": "Colter23/demo-plugin",
                    "assetPattern": "demo-plugin-*-all.jar"
                  },
                  "capabilities": ["MESSAGE_SINK"]
                }
              ]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val catalogService = PluginCatalogService(
            configProvider = { PluginCatalogConfig(url = "https://example.com/catalog.json") },
            pluginProvider = { emptyList() },
            pluginInstaller = { _, id, version, _, _ ->
                top.colter.dynamic.plugin.PluginInstallResult(
                    pluginId = id,
                    success = true,
                    changed = true,
                    newVersion = version,
                    message = "ok",
                )
            },
            downloader = StaticCatalogDownloader(catalog, sha256 = "a".repeat(64)),
        )
        application {
            adminModule(staticRouteContext(pluginCatalogService = catalogService))
        }

        val response = client.get("/api/plugin-catalog") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsText().contains("demo-plugin"))
        assertTrue(response.bodyAsText().contains("NOT_INSTALLED"))
    }

    @Test
    fun adminApiShouldReturnUnifiedJsonForUnexpectedErrors() = testApplication {
        val info = PluginInfo(
            descriptor = PluginDescriptor(
                id = "demo-plugin",
                name = "Demo",
                version = "1.0.0",
                mainClass = "Demo",
            ),
            capabilities = setOf(PluginCapability.MESSAGE_SINK),
            state = PluginState.LOADED,
            sourceJarPath = "plugins/demo.jar",
        )
        val service = AdminService(
            pluginProvider = { listOf(info) },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = { MainDynamicConfig() },
            pluginStarter = { throw RuntimeException("boom") },
        )
        application {
            adminModule(
                AdminServerContext(
                    token = "test-token",
                    service = service,
                    loginService = AdminLoginService(loginProviderResolver = { null }),
                )
            )
        }

        val response = client.post("/api/plugins/demo-plugin/start") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.InternalServerError, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("后台接口处理失败"))
        assertFalse(body.contains("boom"))
    }


    @Test
    fun adminApiShouldServePlatformLogoFromRegisteredDrawAssets() = testApplication {
        val registry = PlatformDrawAssetRegistry().apply {
            registerPluginAssets(
                pluginId = "bilibili-plugin",
                descriptors = listOf(
                    PlatformDrawAssetDescriptor(
                        platformId = "bilibili",
                        key = PlatformDrawAssetKeys.PRIMARY_LOGO,
                        kind = PlatformDrawAssetKind.LOGO,
                        resourcePath = "image/banner.jpg",
                        mimeType = "image/jpeg",
                    ),
                ),
                classLoader = javaClass.classLoader,
            )
        }
        application {
            adminModule(staticRouteContext(drawAssetRegistry = registry))
        }

        val response = client.get("/api/platforms/bilibili/logo") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsBytes().isNotEmpty())
    }

    @Test
    fun createSubscriptionShouldPersistPublisherSubscriberAndPolicy() = runBlocking {
        initDb("admin-create-subscription")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)
        val policy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC, SubscriptionEventKind.LIVE_STARTED),
            mentionAllEvents = setOf(SubscriptionEventKind.LIVE_STARTED),
        )

        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
                policy = policy,
            ),
        )

        assertTrue(response.publisherCreated)
        assertTrue(response.subscriberCreated)
        assertTrue(response.subscriptionCreated)
        assertTrue(response.autoFollowed)
        assertEquals(policy, response.subscription.policy)
        assertEquals("GROUP", response.subscription.subscriber?.targetKind)
        assertEquals("100", response.subscription.subscriber?.name)
        assertEquals("bilibili", response.subscription.publisher?.platformId)
        assertNotNull(SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100")))
        assertEquals(0, plugin.queryFollowStateCalls)
        assertEquals(1, plugin.followPublisherCalls)
    }

    @Test
    fun createSubscriptionShouldValidateLinkParseModesBeforeAnyMutation() = runBlocking {
        initDb("admin-create-subscription-link-parse-modes")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)
        val address = TargetAddress.of("qq", TargetKind.GROUP, "100")
        val request = CreateSubscriptionRequest(
            subscriberPlatform = "qq",
            targetKind = "GROUP",
            subscriberTargetId = "100",
            subscriberLinkParseTriggerMode = "MENTION_ONLY",
            subscriberLinkParsePlatformModes = mapOf("bilibili" to "ALWAYS"),
            publisherPlatform = "bilibili",
            publisherExternalId = "123",
        )

        assertFailsWith<IllegalArgumentException> {
            service.createSubscription(request.copy(subscriberLinkParsePlatformModes = mapOf("bilibili" to "INVALID")))
        }
        assertFailsWith<IllegalArgumentException> {
            service.createSubscription(request.copy(subscriberLinkParseTriggerMode = "INVALID"))
        }
        assertTrue(PublisherRepository.findAll().isEmpty())
        assertNull(SubscriberRepository.findByAddress(address))
        assertTrue(LinkParseTargetConfigRepository.findAll().isEmpty())
        assertTrue(SubscriptionRepository.findAll().isEmpty())
        assertEquals(0, plugin.fetchPublisherInfoCalls)
        assertEquals(0, plugin.followPublisherCalls)

        service.createSubscription(request)
        val config = assertNotNull(LinkParseTargetConfigRepository.findByAddress(address))
        assertEquals(LinkParseTriggerMode.MENTION_ONLY, config.triggerMode)
        assertEquals(mapOf("bilibili" to LinkParseTriggerMode.ALWAYS), config.platformTriggerModes)
    }

    @Test
    fun createSubscriptionShouldCreatePlaceholderPublisherWhenLookupIsSkipped() = runBlocking {
        initDb("admin-create-subscription-placeholder-publisher")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin = plugin)

        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
                publisherLookupMode = "PLACEHOLDER",
            ),
        )
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123"))

        assertEquals(0, plugin.fetchPublisherInfoCalls)
        assertTrue(response.publisherCreated)
        assertEquals("123", response.subscription.publisher?.name)
        assertEquals("", publisher?.avatar?.uri)
        assertEquals(listOf("未查询平台资料，已使用发布者 ID 创建占位发布者：bilibili:123"), response.warnings)
    }

    @Test
    fun createSubscriptionShouldRefreshPlaceholderPublisherWhenLookupIsVerified() = runBlocking {
        initDb("admin-create-subscription-refresh-placeholder-publisher")
        PublisherRepository.upsertInfo(
            testPublisherInfo(
                key = PublisherKey.of("bilibili", PublisherKind.USER, "123"),
                name = "123",
                avatar = MediaRef("", MediaKind.AVATAR),
            )
        )
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin = plugin)

        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
                publisherLookupMode = "VERIFY",
            ),
        )
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123"))

        assertEquals(1, plugin.fetchPublisherInfoCalls)
        assertFalse(response.publisherCreated)
        assertTrue(response.publisherUpdated)
        assertEquals("demo-up", response.subscription.publisher?.name)
        assertEquals("https://example.com/face.png", publisher?.avatar?.uri)
        assertEquals("https://example.com/header.png", publisher?.banner?.uri)
        assertTrue(response.warnings.isEmpty())
    }

    @Test
    fun updateSubscriptionShouldBroadcastUpdatedEvent() = runBlocking {
        initDb("admin-update-subscription-event")
        val eventBus = EventBus()
        val service = service(FakePublisherFollowPlugin(), eventBus = eventBus)
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )
        val received = CompletableDeferred<SubscriptionChangedEvent>()
        eventBus.subscribe(
            object : Listener<SubscriptionChangedEvent> {
                override suspend fun onMessage(event: SubscriptionChangedEvent) {
                    if (event.changeType == SubscriptionChangeType.UPDATED) {
                        received.complete(event)
                    }
                }
            }
        )
        val policy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.LIVE_STARTED, SubscriptionEventKind.LIVE_ENDED),
        )

        service.updateSubscription(created.subscription.id, UpdateSubscriptionRequest(policy, EntityState.DISABLED.name))

        val event = withTimeout(3_000) { received.await() }
        assertEquals(SubscriptionChangeType.UPDATED, event.changeType)
        assertEquals(created.subscription.id, event.subscription.id)
        assertEquals(policy, event.subscription.policy)
        assertEquals(EntityState.DISABLED, event.subscription.state)
        assertEquals(EntityState.DISABLED, SubscriptionRepository.findById(created.subscription.id)?.state)
        eventBus.shutdown()
    }

    @Test
    fun updateSubscriptionStateWithoutPolicyShouldPreserveExistingPolicy() = runBlocking {
        initDb("admin-update-subscription-state-only")
        val service = service(FakePublisherFollowPlugin())
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )
        val policy = SubscriptionPolicy(enabledEvents = setOf(SubscriptionEventKind.DYNAMIC))
        SubscriptionRepository.updatePolicy(created.subscription.id, policy)

        val updated = service.updateSubscription(
            created.subscription.id,
            UpdateSubscriptionRequest(state = EntityState.DISABLED.name),
        )

        assertEquals(policy, updated.policy)
        assertEquals(EntityState.DISABLED.name, updated.state)
        assertEquals(policy, SubscriptionRepository.findById(created.subscription.id)?.policy)
    }

    @Test
    fun batchPublisherStateShouldBroadcastOncePerPublisher() = runBlocking {
        initDb("admin-batch-publisher-state-events")
        val eventBus = EventBus()
        val received = java.util.concurrent.CopyOnWriteArrayList<SubscriptionChangedEvent>()
        val twoPublishersUpdated = CompletableDeferred<Unit>()
        val service = service(FakePublisherFollowPlugin(), eventBus = eventBus)
        eventBus.subscribe(object : Listener<SubscriptionChangedEvent> {
            override suspend fun onMessage(event: SubscriptionChangedEvent) {
                if (event.changeType == SubscriptionChangeType.UPDATED) {
                    received += event
                    if (received.map { it.publisher.id }.distinct().size >= 2) twoPublishersUpdated.complete(Unit)
                }
            }
        })
        service.createSubscription(CreateSubscriptionRequest(
            subscriberPlatform = "qq", targetKind = "GROUP", subscriberTargetId = "100",
            publisherPlatform = "bilibili", publisherExternalId = "123",
        ))
        service.createSubscription(CreateSubscriptionRequest(
            subscriberPlatform = "qq", targetKind = "GROUP", subscriberTargetId = "101",
            publisherPlatform = "bilibili", publisherExternalId = "123",
        ))
        service.createSubscription(CreateSubscriptionRequest(
            subscriberPlatform = "qq", targetKind = "GROUP", subscriberTargetId = "102",
            publisherPlatform = "bilibili", publisherExternalId = "124",
        ))
        val response = service.batchPublishers(
            BatchAdminActionRequest(PublisherRepository.findAll().map { it.id }, "SET_STATE", "DISABLED"),
        )
        withTimeout(3_000) { twoPublishersUpdated.await() }

        assertEquals(2, response.succeeded)
        assertEquals(2, received.map { it.publisher.id }.distinct().size)
        assertTrue(received.all { it.changeType == SubscriptionChangeType.UPDATED })
        eventBus.shutdown()
    }

    @Test
    fun batchSubscriberAndSubscriptionMutationsKeepStateAndFollowWarningsIndependent() = runBlocking {
        initDb("admin-batch-state-and-delete")
        val followPlugin = FakePublisherFollowPlugin().apply {
            unfollowStatus = FollowActionStatus.FAILED
        }
        val service = service(
            plugin = followPlugin,
            config = MainDynamicConfig(subscription = SubscriptionConfig(unfollowWhenNoSubscribers = true)),
        )
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq", targetKind = "GROUP", subscriberTargetId = "100",
                publisherPlatform = "bilibili", publisherExternalId = "123",
            ),
        )
        val subscriber = SubscriberRepository.findById(created.subscription.subscriber!!.id)!!
        SubscriberRepository.replace(subscriber.copy(name = "原目标名"))

        val stateResponse = service.batchSubscribers(
            BatchAdminActionRequest(listOf(subscriber.id), "SET_STATE", SubscriberState.BLOCKED.name),
        )
        assertEquals(1, stateResponse.succeeded)
        assertTrue(stateResponse.warnings.isEmpty())
        assertEquals("原目标名", SubscriberRepository.findById(subscriber.id)?.name)
        assertEquals(SubscriberState.BLOCKED, top.colter.dynamic.repository.SubscriberStateCache.stateOf(subscriber.address))

        val deleteResponse = service.batchSubscriptions(
            BatchSubscriptionRequest(listOf(created.subscription.id), "DELETE"),
        )
        assertEquals(1, deleteResponse.succeeded)
        assertTrue(deleteResponse.failures.isEmpty())
        assertEquals(1, deleteResponse.warnings.size)
        assertTrue(deleteResponse.warnings.single().contains("自动取消关注未完成"))
        assertTrue(SubscriptionRepository.findAll().isEmpty())
        assertEquals(1, followPlugin.unfollowPublisherCalls)
    }

    @Test
    fun createPublisherShouldInitializeDrawTheme() = runBlocking {
        initDb("admin-create-publisher-theme")
        var initializedPublisherId: Int? = null
        var previousSubscriptionCount: Long? = null
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            publisherThemeInitializer = PublisherThemeInitializer { publisher, count ->
                initializedPublisherId = publisher.id
                previousSubscriptionCount = count
            },
        )

        val response = service.createPublisher(
            CreatePublisherRequest(
                platformId = "bilibili",
                externalId = "123",
            ),
        )
        val publisher = response.publisher

        assertEquals(publisher.id, initializedPublisherId)
        assertEquals(0L, previousSubscriptionCount)
    }

    @Test
    fun createPublisherShouldRefreshFullProfileAfterSearchCandidate() = runBlocking {
        initDb("admin-create-publisher-after-search")
        val plugin = FakePublisherFollowPlugin().apply {
            searchResultsByQuery["demo"] = listOf(
                PublisherInfo(
                    key = PublisherKey.of(platformId = "bilibili", externalId = "123"),
                    name = "search-only-name",
                    avatar = MediaRef("https://example.com/search-face.png", MediaKind.AVATAR),
                ),
            )
        }
        val service = service(plugin)

        val candidate = service.searchPublishers("bilibili", "demo").single()
        val response = service.createPublisher(
            CreatePublisherRequest(
                platformId = candidate.platformId,
                externalId = candidate.externalId,
            ),
        )
        val publisher = response.publisher

        assertEquals("demo-up", publisher.name)
        assertEquals("https://example.com/header.png", publisher.bannerUri)
        assertEquals(1, plugin.searchPublisherInfoCalls)
        assertEquals(1, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun createPublisherShouldNotAutoFollowByDefault() = runBlocking {
        initDb("admin-create-publisher-follow-default-off")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)

        val response = service.createPublisher(
            CreatePublisherRequest(
                platformId = "bilibili",
                externalId = "123",
            ),
        )

        assertFalse(response.autoFollowed)
        assertEquals(emptyList<String>(), response.warnings)
        assertEquals(0, plugin.followPublisherCalls)
    }

    @Test
    fun createPublisherShouldAutoFollowWhenRequested() = runBlocking {
        initDb("admin-create-publisher-follow-enabled")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)

        val response = service.createPublisher(
            CreatePublisherRequest(
                platformId = "bilibili",
                externalId = "123",
                autoFollow = true,
            ),
        )

        assertTrue(response.autoFollowed)
        assertEquals(emptyList<String>(), response.warnings)
        assertEquals(1, plugin.followPublisherCalls)
    }

    @Test
    fun createPublisherShouldReturnWarningWhenAutoFollowThrows() = runBlocking {
        initDb("admin-create-publisher-follow-warning")
        val plugin = FakePublisherFollowPlugin().apply {
            followPublisherError = IllegalStateException("登录已失效")
        }
        val service = service(plugin)

        val response = service.createPublisher(
            CreatePublisherRequest(
                platformId = "bilibili",
                externalId = "123",
                autoFollow = true,
            ),
        )

        assertFalse(response.autoFollowed)
        assertEquals(1, plugin.followPublisherCalls)
        assertTrue(response.warnings.single().contains("登录已失效"))
        assertNotNull(PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123")))
    }

    @Test
    fun searchPublishersShouldReturnLocalPublisherWithoutPlatformLookup() = runBlocking {
        initDb("admin-search-publisher-local-first")
        PublisherRepository.upsertInfo(
            testPublisherInfo(
                key = PublisherKey.of("bilibili", PublisherKind.USER, "123"),
                name = "本地发布者",
                avatar = MediaRef("https://example.com/local.png", MediaKind.AVATAR),
            )
        )
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)

        val result = service.searchPublishers("bilibili", "123")

        assertEquals(1, result.size)
        assertEquals("本地发布者", result.single().name)
        assertEquals(0, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun searchPublishersShouldRefreshPlaceholderPublisher() = runBlocking {
        initDb("admin-search-publisher-placeholder-refresh")
        PublisherRepository.upsertInfo(
            testPublisherInfo(
                key = PublisherKey.of("bilibili", PublisherKind.USER, "123"),
                name = "123",
                avatar = MediaRef("", MediaKind.AVATAR),
            )
        )
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)

        val result = service.searchPublishers("bilibili", "123")

        assertEquals(1, result.size)
        assertEquals("demo-up", result.single().name)
        assertEquals("https://example.com/face.png", result.single().avatarUri)
        assertEquals(1, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun searchPublishersShouldKeepNumericQueryExact() = runBlocking {
        initDb("admin-search-publisher-numeric-exact")
        PublisherRepository.upsertInfo(
            testPublisherInfo(
                key = PublisherKey.of("bilibili", PublisherKind.USER, "1234"),
                name = "本地 1234",
                avatar = MediaRef("https://example.com/1234.png", MediaKind.AVATAR),
            )
        )
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)

        val result = service.searchPublishers("bilibili", "123")

        assertEquals(1, result.size)
        assertEquals("123", result.single().externalId)
        assertEquals("demo-up", result.single().name)
        assertEquals(1, plugin.fetchPublisherInfoCalls)
        assertEquals(0, plugin.searchPublisherInfoCalls)
    }

    @Test
    fun searchPublishersShouldSearchKeywordThroughPlugin() = runBlocking {
        initDb("admin-search-publisher-keyword")
        val plugin = FakePublisherFollowPlugin().apply {
            searchResultsByQuery["demo"] = listOf(
                PublisherInfo(
                    key = PublisherKey.of(platformId = "bilibili", externalId = "456"),
                    name = "demo-up-1",
                    avatar = MediaRef("https://example.com/456.png", MediaKind.AVATAR),
                ),
                PublisherInfo(
                    key = PublisherKey.of(platformId = "bilibili", externalId = "789"),
                    name = "demo-up-2",
                    avatar = MediaRef("https://example.com/789.png", MediaKind.AVATAR),
                ),
            )
        }
        val service = service(plugin)

        val result = service.searchPublishers("bilibili", "demo")
        val cachedResult = service.searchPublishers("bilibili", "demo")

        assertEquals(listOf("456", "789"), result.map { it.externalId })
        assertEquals(listOf("demo-up-1", "demo-up-2"), result.map { it.name })
        assertEquals(result, cachedResult)
        assertEquals(1, plugin.searchPublisherInfoCalls)
        assertEquals(0, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun searchPublishersShouldNotFallbackKeywordToFetchWithoutSearchSupport() = runBlocking {
        initDb("admin-search-publisher-no-keyword-fallback")
        val plugin = FakePublisherLookupPlugin()
        val service = service(plugin)

        val result = service.searchPublishers("bilibili", "demo")

        assertTrue(result.isEmpty())
        assertEquals(0, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun searchPublishersShouldFetchNumericQueryWithoutSearchSupport() = runBlocking {
        initDb("admin-search-publisher-numeric-default")
        val plugin = FakePublisherLookupPlugin()
        val service = service(plugin)

        val result = service.searchPublishers("bilibili", "123")

        assertEquals(1, result.size)
        assertEquals("123", result.single().externalId)
        assertEquals("demo-up", result.single().name)
        assertEquals(1, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun createSubscriptionShouldReusePublisherSearchCandidate() = runBlocking {
        initDb("admin-create-subscription-from-search-candidate")
        val plugin = FakePublisherFollowPlugin().apply {
            searchResultsByQuery["demo"] = listOf(
                PublisherInfo(
                    key = PublisherKey.of(platformId = "bilibili", externalId = "456"),
                    name = "demo-up-from-search",
                    avatar = MediaRef("https://example.com/search.png", MediaKind.AVATAR),
                ),
            )
        }
        val service = service(
            plugin = plugin,
            config = MainDynamicConfig(
                subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
            ),
        )

        val candidates = service.searchPublishers("bilibili", "demo")
        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = candidates.single().externalId,
                publisherLookupMode = "VERIFY",
            ),
        )

        assertEquals("456", response.subscription.publisher?.externalId)
        assertEquals("demo-up-from-search", response.subscription.publisher?.name)
        assertEquals(1, plugin.searchPublisherInfoCalls)
        assertEquals(0, plugin.fetchPublisherInfoCalls)
    }

    @Test
    fun createSubscriptionShouldRespectAutoFollowConfig() = runBlocking {
        initDb("admin-create-subscription-auto-follow-disabled")
        val plugin = FakePublisherFollowPlugin()
        val service = service(
            plugin = plugin,
            config = MainDynamicConfig(
                subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
            ),
        )

        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )

        assertFalse(response.autoFollowed)
        assertFalse(plugin.followed)
    }

    @Test
    fun createSubscriptionShouldWarnButSucceedWithoutFollowPlugin() = runBlocking {
        initDb("admin-create-subscription-no-follow-plugin")
        val service = service(
            plugin = FakePublisherLookupPlugin(),
            followPlugin = null,
        )

        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )

        assertTrue(response.subscriptionCreated)
        assertFalse(response.autoFollowed)
        assertEquals(listOf("未找到发布者关注插件，已跳过自动关注：bilibili"), response.warnings)
        assertNotNull(SubscriptionRepository.findById(response.subscription.id))
    }

    @Test
    fun createSubscriptionShouldDeriveSubscriberNameFromMessageTargetCandidate() = runBlocking {
        initDb("admin-create-subscription-target-name")
        val avatar = MediaRef("https://example.com/onebot-group.png", MediaKind.AVATAR)
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            sink = FakeMessageSinkPlugin(
                listOf(MessageTargetCandidate(TargetAddress.of("qq", TargetKind.GROUP, "100"), "测试群", avatar)),
            ),
        )

        val response = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )

        assertEquals("测试群", response.subscription.subscriber?.name)
        assertEquals(avatar.uri, response.subscription.subscriber?.avatarUri)
        assertEquals(avatar, SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100"))?.avatar)
    }

    @Test
    fun createSubscriptionShouldRejectMentionAllForNonGroupTargets() = runBlocking {
        initDb("admin-create-subscription-mention")
        val service = service(FakePublisherFollowPlugin())
        val policy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
            mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
        )

        assertFailsWith<IllegalArgumentException> {
            service.createSubscription(
                CreateSubscriptionRequest(
                    subscriberPlatform = "qq",
                    targetKind = "USER",
                    subscriberTargetId = "100",
                    publisherPlatform = "bilibili",
                    publisherExternalId = "123",
                    policy = policy,
                ),
            )
        }
    }

    @Test
    fun createSubscriptionShouldRejectLiveEventsWhenPublisherPlatformDoesNotSupportLive() = runBlocking {
        initDb("admin-create-subscription-live-unsupported")
        val service = service(FakePublisherLookupPlugin())
        val policy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC, SubscriptionEventKind.LIVE_STARTED),
        )

        val error = assertFailsWith<IllegalArgumentException> {
            service.createSubscription(
                CreateSubscriptionRequest(
                    subscriberPlatform = "qq",
                    targetKind = "GROUP",
                    subscriberTargetId = "100",
                    publisherPlatform = "bilibili",
                    publisherExternalId = "123",
                    policy = policy,
                ),
            )
        }

        assertTrue(error.message.orEmpty().contains("不支持开播订阅"))
        assertNull(SubscriptionRepository.findBySubscriberAndPublisher(1, 1))
    }

    @Test
    fun updateSubscriptionShouldRejectLiveEventsWhenPublisherPlatformDoesNotSupportLive() = runBlocking {
        initDb("admin-update-subscription-live-unsupported")
        val service = service(FakePublisherLookupPlugin())
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )
        val policy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.LIVE_STARTED, SubscriptionEventKind.LIVE_ENDED),
        )

        val error = assertFailsWith<IllegalArgumentException> {
            service.updateSubscription(created.subscription.id, UpdateSubscriptionRequest(policy))
        }

        assertTrue(error.message.orEmpty().contains("不支持开播、下播订阅"))
    }

    @Test
    fun updateSubscriptionShouldPreserveExistingLiveEventsWhenPublisherPlatformCapabilityIsUnknown() {
        initDb("admin-update-subscription-live-unknown")
        val publisher = PublisherRepository.upsertInfo(testPublisherInfo()).value
        val subscriber = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "100"), "group")
        val livePolicy = SubscriptionPolicy(enabledEvents = setOf(SubscriptionEventKind.LIVE_STARTED))
        SubscriptionRepository.subscribe(subscriber.id, publisher.id, livePolicy)
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(subscriber.id, publisher.id)!!
        val service = AdminService(
            pluginProvider = { emptyList() },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = { MainDynamicConfig() },
        )

        val updated = service.updateSubscription(
            subscription.id,
            UpdateSubscriptionRequest(
                livePolicy.copy(enabledEvents = setOf(SubscriptionEventKind.DYNAMIC, SubscriptionEventKind.LIVE_STARTED)),
            ),
        )

        assertEquals(setOf(SubscriptionEventKind.DYNAMIC, SubscriptionEventKind.LIVE_STARTED), updated.policy.enabledEvents)
    }

    @Test
    fun updatePublisherAndCreateFilterRuleShouldUseNewDataModel() {
        initDb("admin-update-filter")
        val publisher = PublisherRepository.upsertInfo(testPublisherInfo(name = "demo-up")).value
        val subscriber = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "100"), "group")
        SubscriptionRepository.subscribe(subscriber.id, publisher.id)
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(subscriber.id, publisher.id)!!
        val service = service(FakePublisherFollowPlugin())

        val updated = service.updatePublisher(
            publisher.id,
            UpdatePublisherRequest(name = "new-up", headerUri = "https://example.com/banner.png"),
        )
        val rule = service.createFilterRule(
            subscription.id,
            CreateFilterRuleRequest(
                condition = FilterCondition.HasElement(DynamicBlockKind.POLL),
            ),
        )

        assertEquals("new-up", updated.name)
        assertEquals("https://example.com/banner.png", updated.bannerUri)
        assertEquals(DynamicFilterAction.BLOCK, rule.action)
        assertEquals(FilterCondition.HasElement(DynamicBlockKind.POLL), rule.condition)
        assertEquals(1, DynamicFilterRuleRepository.findBySubscriptionId(subscription.id).size)
    }

    @Test
    fun subscriptionsShouldIncludeFilterRulesAndEntityCounts() {
        initDb("admin-subscription-ops")
        val publisher = PublisherRepository.upsertInfo(testPublisherInfo(name = "demo-up")).value
        val subscriber = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "100"), "group")
        SubscriptionRepository.subscribe(subscriber.id, publisher.id)
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(subscriber.id, publisher.id)!!
        DynamicFilterRuleRepository.addRule(
            subscription.id,
            FilterCondition.HasElement(DynamicBlockKind.VIDEO),
        )
        val service = service(FakePublisherFollowPlugin())

        val dto = service.subscriptions().single()
        val publisherDto = service.publishers().single()
        val subscriberDto = service.subscribers().single()

        assertEquals(1, dto.filterRuleCount)
        assertEquals(DynamicFilterAction.BLOCK, dto.filterRules.single().action)
        assertEquals(FilterCondition.HasElement(DynamicBlockKind.VIDEO), dto.filterRules.single().condition)
        assertEquals(1, publisherDto.subscriptionCount)
        assertEquals(1, subscriberDto.subscriptionCount)
    }

    @Test
    fun exportSubscriptionsShouldIncludePolicyAddressAndFilterRules() = runBlocking {
        initDb("admin-subscription-export")
        val service = service(FakePublisherFollowPlugin())
        val policy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC, SubscriptionEventKind.LIVE_STARTED),
            mentionAllEvents = setOf(SubscriptionEventKind.LIVE_STARTED),
        )
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                subscriberScopeId = "scope",
                subscriberThreadId = "thread",
                subscriberAccountId = "account",
                subscriberLinkParseTriggerMode = "ALWAYS",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
                policy = policy,
            ),
        )
        DynamicFilterRuleRepository.addRule(
            subscriptionId = created.subscription.id,
            condition = FilterCondition.HasElement(DynamicBlockKind.VIDEO),
            action = DynamicFilterAction.ALLOW,
        )

        val document = service.exportSubscriptions(SubscriptionExportRequest(listOf(created.subscription.id)))
        val item = document.subscriptions.single()

        assertEquals(2, document.schemaVersion)
        assertEquals("bilibili", item.publisher.platformId)
        assertEquals("USER", item.publisher.kind)
        assertEquals("123", item.publisher.externalId)
        assertEquals("qq", item.target.platformId)
        assertEquals("GROUP", item.target.targetKind)
        assertEquals("scope", item.target.scopeId)
        assertEquals("thread", item.target.threadId)
        assertEquals("account", item.target.accountId)
        assertEquals(policy, item.policy)
        assertEquals("ALWAYS", item.linkParseTriggerMode)
        assertEquals(DynamicFilterAction.ALLOW, item.filterRules.single().action)
        assertEquals(FilterCondition.HasElement(DynamicBlockKind.VIDEO), item.filterRules.single().condition)
    }

    @Test
    fun importSubscriptionsShouldCreateSubscriptionAndFilterRules() = runBlocking {
        initDb("admin-subscription-import-create")
        val avatar = MediaRef("https://example.com/group.png", MediaKind.AVATAR)
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            sink = FakeMessageSinkPlugin(
                listOf(MessageTargetCandidate(TargetAddress.of("qq", TargetKind.GROUP, "100"), "测试群", avatar)),
            ),
        )
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "GROUP", "100"),
                    policy = SubscriptionPolicy(
                        enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
                        mentionAllEvents = emptySet(),
                    ),
                    filterRules = listOf(
                        SubscriptionExportFilterRule(
                            action = DynamicFilterAction.ALLOW,
                            condition = FilterCondition.TextMatch("广告"),
                        ),
                    ),
                    linkParseTriggerMode = "ALWAYS",
                ),
            ),
        )

        val result = service.importSubscriptions(document)
        val subscription = SubscriptionRepository.findAll().single()
        val subscriber = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100"))

        assertEquals(1, result.created)
        assertEquals(0, result.failed)
        assertEquals("CREATED", result.items.single().status)
        assertEquals("测试群", subscriber?.name)
        assertEquals(avatar, subscriber?.avatar)
        assertEquals(LinkParseTriggerMode.ALWAYS, LinkParseTargetConfigRepository.findByAddress(subscriber!!.address)?.triggerMode)
        val rule = DynamicFilterRuleRepository.findBySubscriptionId(subscription.id).single()
        assertEquals(DynamicFilterAction.ALLOW, rule.action)
        assertEquals(FilterCondition.TextMatch("广告"), rule.condition)
    }

    @Test
    fun importSubscriptionsShouldSkipPublisherLookupWhenItemUsesPlaceholderMode() = runBlocking {
        initDb("admin-subscription-import-placeholder-publisher")
        val plugin = FakePublisherFollowPlugin()
        val service = service(
            plugin = plugin,
            config = MainDynamicConfig(
                subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
            ),
        )
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "GROUP", "100"),
                    publisherLookupMode = "PLACEHOLDER",
                ),
            ),
        )

        val result = service.importSubscriptions(document)
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123"))

        assertEquals(1, result.created)
        assertEquals(0, result.failed)
        assertEquals(0, plugin.fetchPublisherInfoCalls)
        assertEquals("123", publisher?.name)
        assertEquals(listOf("未查询平台资料，已使用发布者 ID 创建占位发布者：bilibili:123"), result.items.single().warnings)
    }

    @Test
    fun importLegacyDynamicSubscriptionsShouldMapBilibiliUidAndQqContacts() = runBlocking {
        initDb("admin-subscription-import-legacy-yaml")
        val plugin = FakePublisherFollowPlugin()
        val service = service(
            plugin = plugin,
            config = MainDynamicConfig(
                subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
            ),
        )
        val content = """
            dataVersion: 1
            dynamic:
              0:
                name: ALL
                contacts:
                  - '-1'
              91352:
                name: 心羽萝妮Official
                color: '#66CCFF'
                contacts:
                  - '-465134752'
                  - 3375582524
              1340190821:
                name: 崩坏星穹铁道
                contacts: []
            filter:
              '-465134752':
                91352:
                  typeSelect:
                    mode: BLACK_LIST
                    list:
                      - VIDEO
                      - FORWARD
                  regularSelect:
                    mode: WHITE_LIST
                    list:
                      - 萝妮
              '-1':
                0:
                  typeSelect:
                    mode: WHITE_LIST
                    list:
                      - DYNAMIC
            atAll:
              '-465134752':
                91352:
                  - DYNAMIC
        """.trimIndent()

        val result = service.importLegacyDynamicSubscriptions(LegacyDynamicSubscriptionImportRequest(content))
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "91352"))
        val globalPublisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "1340190821"))
        val group = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "465134752"))
        val globalGroup = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "1"))
        val user = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.USER, "3375582524"))

        assertEquals(4, result.total)
        assertEquals(4, result.created)
        assertEquals(0, result.failed)
        assertEquals(0, plugin.fetchPublisherInfoCalls)
        assertEquals(0, plugin.followPublisherCalls)
        assertEquals("心羽萝妮Official", publisher?.name)
        assertEquals("崩坏星穹铁道", globalPublisher?.name)
        assertNotNull(group)
        assertNotNull(globalGroup)
        assertNotNull(user)
        assertEquals(4, SubscriptionRepository.findAll().size)
        assertNotNull(publisher)
        assertNotNull(PublisherDrawThemeRepository.findByPublisherId(publisher.id))
        val directSubscription = SubscriptionRepository.findBySubscriberAndPublisher(group.id, publisher.id)
        assertNotNull(directSubscription)
        assertEquals(
            SubscriptionPolicy(
                enabledEvents = setOf(
                    SubscriptionEventKind.DYNAMIC,
                    SubscriptionEventKind.LIVE_STARTED,
                    SubscriptionEventKind.LIVE_ENDED,
                ),
                mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
            ),
            directSubscription.policy,
        )
        assertEquals(
            setOf(
                DynamicFilterAction.BLOCK to FilterCondition.HasElement(DynamicBlockKind.VIDEO),
                DynamicFilterAction.BLOCK to FilterCondition.HasElement(DynamicBlockKind.REPOST),
                DynamicFilterAction.ALLOW to FilterCondition.TextMatch(
                    "萝妮",
                    TextMatchMode.REGEX,
                    ignoreCase = false,
                ),
            ),
            DynamicFilterRuleRepository.findBySubscriptionId(directSubscription.id)
                .map { it.action to it.condition }
                .toSet(),
        )
        val globalSubscription = SubscriptionRepository.findBySubscriberAndPublisher(globalGroup.id, publisher.id)
        assertNotNull(globalSubscription)
        assertEquals(
            SubscriptionPolicy(enabledEvents = setOf(SubscriptionEventKind.DYNAMIC)),
            globalSubscription.policy,
        )
        assertTrue(DynamicFilterRuleRepository.findBySubscriptionId(globalSubscription.id).isEmpty())
        val userSubscription = SubscriptionRepository.findBySubscriberAndPublisher(user.id, publisher.id)
        assertNotNull(userSubscription)
        assertEquals(
            SubscriptionPolicy(
                enabledEvents = setOf(
                    SubscriptionEventKind.DYNAMIC,
                    SubscriptionEventKind.LIVE_STARTED,
                    SubscriptionEventKind.LIVE_ENDED,
                ),
            ),
            userSubscription.policy,
        )
        assertFalse(result.warnings.any { it.contains("旧版普通动态过滤无法精确迁移") })
    }

    @Test
    fun importLegacyDynamicSubscriptionsShouldDisableLiveEventsWhenLiveIsBlacklisted() = runBlocking {
        initDb("admin-subscription-import-legacy-live-filter")
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            config = MainDynamicConfig(
                subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
            ),
        )
        val content = """
            dynamic:
              91352:
                name: 心羽萝妮Official
                contacts:
                  - '-465134752'
            filter:
              '-465134752':
                91352:
                  typeSelect:
                    mode: BLACK_LIST
                    list:
                      - LIVE
            atAll:
              '-465134752':
                91352:
                  - LIVE
        """.trimIndent()

        val result = service.importLegacyDynamicSubscriptions(LegacyDynamicSubscriptionImportRequest(content))
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "91352"))
        val group = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "465134752"))
        assertNotNull(publisher)
        assertNotNull(group)
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(group.id, publisher.id)

        assertEquals(1, result.created)
        assertNotNull(subscription)
        assertEquals(
            SubscriptionPolicy(enabledEvents = setOf(SubscriptionEventKind.DYNAMIC)),
            subscription.policy,
        )
        assertTrue(DynamicFilterRuleRepository.findBySubscriptionId(subscription.id).isEmpty())
    }

    @Test
    fun importLegacyDynamicSubscriptionsShouldDisableDynamicWhenOnlyLiveIsWhitelisted() = runBlocking {
        initDb("admin-subscription-import-legacy-live-whitelist")
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            config = MainDynamicConfig(
                subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
            ),
        )
        val content = """
            dynamic:
              91352:
                name: 心羽萝妮Official
                contacts:
                  - '-465134752'
            filter:
              '-465134752':
                91352:
                  typeSelect:
                    mode: WHITE_LIST
                    list:
                      - LIVE
        """.trimIndent()

        val result = service.importLegacyDynamicSubscriptions(LegacyDynamicSubscriptionImportRequest(content))
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "91352"))
        val group = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "465134752"))
        assertNotNull(publisher)
        assertNotNull(group)
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(group.id, publisher.id)

        assertEquals(1, result.created)
        assertNotNull(subscription)
        assertEquals(
            SubscriptionPolicy(
                enabledEvents = setOf(SubscriptionEventKind.LIVE_STARTED, SubscriptionEventKind.LIVE_ENDED),
            ),
            subscription.policy,
        )
        assertTrue(DynamicFilterRuleRepository.findBySubscriptionId(subscription.id).isEmpty())
    }

    @Test
    fun importLegacyDynamicSubscriptionsShouldAllowDefaultLiveWhenBilibiliPluginUnavailable() = runBlocking {
        initDb("admin-subscription-import-legacy-no-plugin")
        val service = AdminService(
            pluginProvider = { emptyList() },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = {
                MainDynamicConfig(
                    subscription = SubscriptionConfig(autoFollowPublisherOnSubscribe = false),
                )
            },
            publisherThemeInitializer = PublisherThemeInitializer { _, _ -> },
        )
        val content = """
            dynamic:
              91352:
                name: 心羽萝妮Official
                contacts:
                  - '-465134752'
        """.trimIndent()

        val result = service.importLegacyDynamicSubscriptions(LegacyDynamicSubscriptionImportRequest(content))
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "91352"))
        val group = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "465134752"))
        assertNotNull(publisher)
        assertNotNull(group)
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(group.id, publisher.id)

        assertEquals(1, result.created)
        assertEquals(0, result.failed)
        assertNotNull(subscription)
        assertEquals(
            SubscriptionPolicy(
                enabledEvents = setOf(
                    SubscriptionEventKind.DYNAMIC,
                    SubscriptionEventKind.LIVE_STARTED,
                    SubscriptionEventKind.LIVE_ENDED,
                ),
            ),
            subscription.policy,
        )
    }

    @Test
    fun importSubscriptionsShouldMapLegacyOnebotTargetPlatformToQq() = runBlocking {
        initDb("admin-subscription-import-onebot-target")
        val service = service(FakePublisherFollowPlugin())
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("onebot", "GROUP", "100"),
                ),
            ),
        )

        val result = service.importSubscriptions(document)

        assertEquals(1, result.created)
        assertEquals(0, result.failed)
        assertNotNull(SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100")))
        assertNull(SubscriberRepository.findByAddress(TargetAddress.of("onebot", TargetKind.GROUP, "100")))
    }

    @Test
    fun importSubscriptionsShouldReuseRecentlyLoadedPublisherAndTargetCandidates() = runBlocking {
        initDb("admin-subscription-import-candidate-cache")
        val plugin = FakePublisherFollowPlugin()
        val sink = FakeMessageSinkPlugin(
            listOf(
                MessageTargetCandidate(
                    TargetAddress.of("qq", TargetKind.GROUP, "100"),
                    "缓存群",
                    MediaRef("https://example.com/group.png", MediaKind.AVATAR),
                )
            )
        )
        val service = service(plugin = plugin, sink = sink)

        assertEquals(1, service.searchPublishers("bilibili", "123").size)
        assertEquals(1, service.subscriberTargets("qq", "GROUP").size)
        assertEquals(1, plugin.fetchPublisherInfoCalls)
        assertEquals(1, sink.listMessageTargetsCalls)
        assertEquals(0, sink.resolveMessageTargetCalls)

        val result = service.importSubscriptions(
            SubscriptionExportDocument(
                exportedAtEpochSeconds = 1,
                subscriptions = listOf(
                    SubscriptionExportItem(
                        publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                        target = SubscriptionExportTarget("qq", "GROUP", "100"),
                    ),
                ),
            )
        )
        val subscriber = SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100"))
        val publisher = PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123"))

        assertEquals(1, result.created)
        assertEquals(0, result.updated)
        assertEquals(0, result.failed)
        assertEquals(1, plugin.fetchPublisherInfoCalls)
        assertEquals(1, sink.listMessageTargetsCalls)
        assertEquals(0, sink.resolveMessageTargetCalls)
        assertEquals("demo-up", publisher?.name)
        assertEquals(EntityState.ACTIVE, publisher?.state)
        assertEquals("https://example.com/face.png", publisher?.avatar?.uri)
        assertEquals("缓存群", subscriber?.name)
    }

    @Test
    fun importSubscriptionsShouldUpdatePolicyAndReplaceFilterRules() = runBlocking {
        initDb("admin-subscription-import-update")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )
        DynamicFilterRuleRepository.addRule(
            created.subscription.id,
            FilterCondition.HasElement(DynamicBlockKind.VIDEO),
        )
        val nextPolicy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC, SubscriptionEventKind.LIVE_STARTED),
        )
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "GROUP", "100"),
                    policy = nextPolicy,
                    filterRules = listOf(SubscriptionExportFilterRule(condition = FilterCondition.TextMatch("抽奖"))),
                ),
            ),
        )

        val result = service.importSubscriptions(document)
        val updated = SubscriptionRepository.findById(created.subscription.id)!!
        val rules = DynamicFilterRuleRepository.findBySubscriptionId(created.subscription.id)

        assertEquals(0, result.created)
        assertEquals(1, result.updated)
        assertEquals(nextPolicy, updated.policy)
        assertEquals(listOf(FilterCondition.TextMatch("抽奖")), rules.map { it.condition })
        assertEquals(1, plugin.followPublisherCalls)
    }

    @Test
    fun importSubscriptionsShouldBatchAutoFollowCreatedPublishers() = runBlocking {
        initDb("admin-subscription-import-batch-follow")
        val plugin = FakePublisherFollowPlugin()
        val service = service(plugin)
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "GROUP", "100"),
                ),
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "456"),
                    target = SubscriptionExportTarget("qq", "GROUP", "200"),
                ),
            ),
        )

        val result = service.importSubscriptions(document)

        assertEquals(2, result.created)
        assertEquals(0, result.failed)
        assertEquals(0, plugin.followPublisherCalls)
        assertEquals(listOf(listOf("123", "456")), plugin.followPublisherBatches)
    }

    @Test
    fun importSubscriptionsShouldKeepBatchRunningWhenSingleItemFails() = runBlocking {
        initDb("admin-subscription-import-partial")
        val service = service(FakePublisherFollowPlugin())
        val mentionAllPolicy = SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
            mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
        )
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "USER", "100"),
                    policy = mentionAllPolicy,
                ),
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "456"),
                    target = SubscriptionExportTarget("qq", "GROUP", "200"),
                    policy = SubscriptionPolicy.default(),
                ),
            ),
        )

        val result = service.importSubscriptions(document)

        assertEquals(1, result.created)
        assertEquals(1, result.failed)
        assertEquals(listOf("FAILED", "CREATED"), result.items.map { it.status })
        assertEquals(1, SubscriptionRepository.findAll().size)
        assertNull(PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123")))
        assertNull(SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.USER, "100")))
    }

    @Test
    fun importSubscriptionsShouldNotClearExistingFiltersWhenReplacementIsInvalid() = runBlocking {
        initDb("admin-subscription-import-invalid-filter")
        val service = service(FakePublisherFollowPlugin())
        val created = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberPlatform = "qq",
                targetKind = "GROUP",
                subscriberTargetId = "100",
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )
        DynamicFilterRuleRepository.addRule(
            created.subscription.id,
            FilterCondition.TextMatch("保留"),
        )
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "GROUP", "100"),
                    filterRules = listOf(
                        SubscriptionExportFilterRule(
                            condition = FilterCondition.TextMatch("(", TextMatchMode.REGEX, ignoreCase = false),
                        ),
                    ),
                ),
            ),
        )

        val result = service.importSubscriptions(document)

        assertEquals(0, result.updated)
        assertEquals(1, result.failed)
        assertEquals(
            listOf(FilterCondition.TextMatch("保留")),
            DynamicFilterRuleRepository.findBySubscriptionId(created.subscription.id).map { it.condition },
        )
    }

    @Test
    fun importSubscriptionsShouldNotWriteEntitiesWhenPreValidationFails() = runBlocking {
        initDb("admin-subscription-import-pre-validation")
        val service = service(FakePublisherFollowPlugin())
        val document = SubscriptionExportDocument(
            exportedAtEpochSeconds = 1,
            subscriptions = listOf(
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher("bilibili", "USER", "123"),
                    target = SubscriptionExportTarget("qq", "USER", "100"),
                    policy = SubscriptionPolicy(
                        enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
                        mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
                    ),
                    linkParseTriggerMode = "ALWAYS",
                ),
            ),
        )

        val result = service.importSubscriptions(document)

        assertEquals(0, result.created)
        assertEquals(1, result.failed)
        assertTrue(result.items.single().message.contains("@全体"))
        assertNull(PublisherRepository.findByKey(PublisherKey.of("bilibili", PublisherKind.USER, "123")))
        val targetAddress = TargetAddress.of("qq", TargetKind.USER, "100")
        assertNull(SubscriberRepository.findByAddress(targetAddress))
        assertNull(LinkParseTargetConfigRepository.findByAddress(targetAddress))
    }

    @Test
    fun subscriptionImportExportRoutesShouldKeepAuthorization() = testApplication {
        initDb("admin-subscription-import-export-auth")
        application {
            adminModule(staticRouteContext())
        }

        val unauthorized = client.post("/api/subscriptions/export") {
            contentType(ContentType.Application.Json)
            setBody("""{"subscriptionIds":[]}""")
        }
        val exportResponse = client.post("/api/subscriptions/export") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"subscriptionIds":[]}""")
        }
        val importResponse = client.post("/api/subscriptions/import") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"schemaVersion":2,"exportedAtEpochSeconds":1,"subscriptions":[]}""")
        }
        val legacyImportResponse = client.post("/api/subscriptions/import/legacy-dynamic-yaml") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"content":"dynamic:\n  123:\n    contacts:\n      - '-100'\n"}""")
        }

        assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
        assertEquals(HttpStatusCode.OK, exportResponse.status)
        assertTrue(exportResponse.bodyAsText().contains("\"schemaVersion\":2"))
        assertEquals(HttpStatusCode.OK, importResponse.status)
        assertTrue(importResponse.bodyAsText().contains("\"total\":0"))
        assertEquals(HttpStatusCode.OK, legacyImportResponse.status)
        assertTrue(legacyImportResponse.bodyAsText().contains("\"total\":1"))
    }

    @Test
    fun subscribersShouldIncludeLinkParseConfigAndFallback() {
        initDb("admin-subscriber-link-parse-list")
        val custom = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "100"), "custom")
        val fallback = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "200"), "fallback")
        LinkParseTargetConfigRepository.upsert(custom.address, LinkParseTriggerMode.DISABLED, updatedBy = "test")
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            config = MainDynamicConfig(
                linkParsing = LinkParsingConfig(fallbackTriggerMode = LinkParseTriggerMode.ALWAYS),
            ),
        )

        val subscribers = service.subscribers().associateBy { it.externalId }

        assertEquals("DISABLED", subscribers.getValue("100").linkParseTriggerMode)
        assertEquals("DISABLED", subscribers.getValue("100").effectiveLinkParseTriggerMode)
        assertEquals("CUSTOM", subscribers.getValue("100").linkParseConfigSource)
        assertNull(subscribers.getValue("200").linkParseTriggerMode)
        assertEquals("ALWAYS", subscribers.getValue("200").effectiveLinkParseTriggerMode)
        assertEquals("FALLBACK", subscribers.getValue("200").linkParseConfigSource)
        assertEquals(fallback.id, SubscriberRepository.findByAddress(fallback.address)?.id)
    }

    @Test
    fun subscriberTargetsShouldIncludeCandidateAvatar() = runBlocking {
        initDb("admin-subscriber-target-avatar")
        val avatar = MediaRef("https://example.com/group-avatar.png", MediaKind.AVATAR)
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            sink = FakeMessageSinkPlugin(
                listOf(MessageTargetCandidate(TargetAddress.of("qq", TargetKind.GROUP, "100"), "测试群", avatar)),
            ),
        )

        val target = service.subscriberTargets(platformId = "qq", type = "GROUP").single()

        assertEquals("测试群", target.name)
        assertEquals(avatar.uri, target.avatarUri)
    }

    @Test
    fun createSubscriberShouldPersistTargetAndLinkParseMode() = runBlocking {
        initDb("admin-create-subscriber-link-parse")
        val avatar = MediaRef("https://example.com/group-avatar.png", MediaKind.AVATAR)
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            sink = FakeMessageSinkPlugin(
                listOf(MessageTargetCandidate(TargetAddress.of("qq", TargetKind.GROUP, "100"), "测试群", avatar)),
            ),
        )

        val created = service.createSubscriber(
            CreateSubscriberRequest(
                platformId = "qq",
                targetKind = "GROUP",
                externalId = "100",
                accountId = "bot-1",
                linkParseTriggerMode = "ALWAYS",
            ),
        )

        assertEquals("测试群", created.name)
        assertEquals("bot-1", created.accountId)
        assertEquals(avatar.uri, created.avatarUri)
        assertEquals("ALWAYS", created.linkParseTriggerMode)
        assertEquals("CUSTOM", created.linkParseConfigSource)
        assertEquals(LinkParseTriggerMode.ALWAYS, LinkParseTargetConfigRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100"))?.triggerMode)
        assertEquals(avatar, SubscriberRepository.findByAddress(TargetAddress.of("qq", TargetKind.GROUP, "100"))?.avatar)
    }

    @Test
    fun createSubscriberShouldReuseRecentlyLoadedTargetCandidate() = runBlocking {
        initDb("admin-create-subscriber-target-cache")
        val avatar = MediaRef("https://example.com/group-avatar.png", MediaKind.AVATAR)
        val sink = FakeMessageSinkPlugin(
            listOf(MessageTargetCandidate(TargetAddress.of("qq", TargetKind.GROUP, "100"), "缓存群", avatar)),
        )
        val service = service(plugin = FakePublisherFollowPlugin(), sink = sink)

        assertEquals(1, service.subscriberTargets(platformId = "qq", type = "GROUP").size)

        val created = service.createSubscriber(
            CreateSubscriberRequest(
                platformId = "qq",
                targetKind = "GROUP",
                externalId = "100",
            ),
        )

        assertEquals("缓存群", created.name)
        assertEquals(avatar.uri, created.avatarUri)
        assertEquals(1, sink.listMessageTargetsCalls)
        assertEquals(0, sink.resolveMessageTargetCalls)
    }

    @Test
    fun updateAndDeleteSubscriberShouldManageLinkParseConfig() {
        initDb("admin-update-subscriber-link-parse")
        val subscriber = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "100"), "group")
        val service = service(FakePublisherFollowPlugin())

        val updated = service.updateSubscriber(
            subscriber.id,
            UpdateSubscriberRequest(linkParseTriggerMode = "MENTION_ONLY"),
        )

        assertEquals("MENTION_ONLY", updated.linkParseTriggerMode)
        assertEquals(LinkParseTriggerMode.MENTION_ONLY, LinkParseTargetConfigRepository.findByAddress(subscriber.address)?.triggerMode)

        val cleared = service.updateSubscriber(
            subscriber.id,
            UpdateSubscriberRequest(clearLinkParseTrigger = true),
        )

        assertNull(cleared.linkParseTriggerMode)
        assertNull(LinkParseTargetConfigRepository.findByAddress(subscriber.address))

        service.updateSubscriber(subscriber.id, UpdateSubscriberRequest(linkParseTriggerMode = "ALWAYS"))
        service.deleteSubscriber(subscriber.id)
        assertNull(LinkParseTargetConfigRepository.findByAddress(subscriber.address))
    }

    @Test
    fun linkParseResolversEndpointShouldListLoadedResolverPlugins() = testApplication {
        initDb("admin-link-parse-resolvers")
        val service = AdminService(
            pluginProvider = { emptyList() },
            linkResolverProvider = {
                listOf(
                    PluginHandle(
                        PluginInfo(
                            descriptor = PluginDescriptor("heibox-publisher", "小黑盒社区", "0.1.1", "Heibox"),
                            capabilities = setOf(PluginCapability.LINK_RESOLVER),
                            state = PluginState.LOADED,
                            sourceJarPath = "plugins/heibox.jar",
                        ),
                        FakeAdminLinkResolver("heibox"),
                    ),
                    PluginHandle(
                        PluginInfo(
                            descriptor = PluginDescriptor("bilibili-publisher", "Bilibili 动态源插件", "0.0.8", "Bili"),
                            capabilities = setOf(PluginCapability.LINK_RESOLVER),
                            state = PluginState.ACTIVE,
                            sourceJarPath = "plugins/bilibili.jar",
                        ),
                        FakeAdminLinkResolver("bilibili"),
                    ),
                )
            },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = { MainDynamicConfig() },
        )
        application {
            adminModule(
                AdminServerContext(
                    token = "test-token",
                    service = service,
                    loginService = AdminLoginService(loginProviderResolver = { null }),
                ),
            )
        }

        val response = client.get("/api/link-parse-resolvers") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("\"platformId\":\"bilibili\""))
        assertTrue(body.contains("\"pluginName\":\"Bilibili 动态源插件\""))
        assertTrue(body.contains("\"platformId\":\"heibox\""))
        assertTrue(body.contains("\"pluginState\":\"LOADED\""))
        assertTrue(body.indexOf("\"bilibili\"") < body.indexOf("\"heibox\""))
    }

    @Test
    fun updateSubscriberShouldManagePlatformLinkParseModesWithoutClearingOnFallback() = runBlocking {
        initDb("admin-update-subscriber-platform-link-parse")
        val subscriber = SubscriberRepository.ensure(TargetAddress.of("qq", TargetKind.GROUP, "100"), "group")
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            config = MainDynamicConfig(
                linkParsing = LinkParsingConfig(fallbackTriggerMode = LinkParseTriggerMode.DISABLED),
            ),
        )

        val updated = service.updateSubscriber(
            subscriber.id,
            UpdateSubscriberRequest(
                linkParseTriggerMode = "MENTION_ONLY",
                linkParsePlatformModes = mapOf(
                    "Bilibili" to "ALWAYS",
                    "heibox" to "MENTION_ONLY",
                    "weibo" to "INHERIT",
                ),
            ),
        )

        assertEquals("MENTION_ONLY", updated.linkParseTriggerMode)
        assertEquals("CUSTOM", updated.linkParseConfigSource)
        assertEquals(mapOf("bilibili" to "ALWAYS", "heibox" to "MENTION_ONLY"), updated.linkParsePlatformModes)

        // 仅清除默认覆盖时，必须保留按插件覆盖
        val clearedDefault = service.updateSubscriber(
            subscriber.id,
            UpdateSubscriberRequest(clearLinkParseTrigger = true),
        )
        assertNull(clearedDefault.linkParseTriggerMode)
        assertEquals("FALLBACK", clearedDefault.linkParseConfigSource)
        assertEquals("DISABLED", clearedDefault.effectiveLinkParseTriggerMode)
        assertEquals(mapOf("bilibili" to "ALWAYS", "heibox" to "MENTION_ONLY"), clearedDefault.linkParsePlatformModes)

        // 批量设置默认链接解析为 INHERIT 时，同样保留已有按插件覆盖
        service.batchSubscribers(
            BatchAdminActionRequest(
                ids = listOf(subscriber.id),
                action = "SET_LINK_PARSE",
                linkParseTriggerMode = "INHERIT",
            ),
        )
        assertEquals(
            mapOf("bilibili" to LinkParseTriggerMode.ALWAYS, "heibox" to LinkParseTriggerMode.MENTION_ONLY),
            LinkParseTargetConfigRepository.findByAddress(subscriber.address)?.platformTriggerModes,
        )

        // 非法模式校验必须在写库前失败，不影响现有数据
        assertFailsWith<IllegalArgumentException> {
            service.updateSubscriber(
                subscriber.id,
                UpdateSubscriberRequest(
                    name = "不应写入",
                    linkParsePlatformModes = mapOf("bilibili" to "INVALID_MODE"),
                ),
            )
        }
        assertEquals("group", SubscriberRepository.findById(subscriber.id)?.name)
        assertEquals(
            mapOf("bilibili" to LinkParseTriggerMode.ALWAYS, "heibox" to LinkParseTriggerMode.MENTION_ONLY),
            LinkParseTargetConfigRepository.findByAddress(subscriber.address)?.platformTriggerModes,
        )

        // 传入空 map 清空所有插件覆盖后，整条配置随之清空
        val clearedAll = service.updateSubscriber(
            subscriber.id,
            UpdateSubscriberRequest(linkParsePlatformModes = emptyMap()),
        )
        assertTrue(clearedAll.linkParsePlatformModes.isEmpty())
        assertNull(LinkParseTargetConfigRepository.findByAddress(subscriber.address))

        // 删除消息目标时级联清理按插件覆盖
        service.updateSubscriber(
            subscriber.id,
            UpdateSubscriberRequest(linkParsePlatformModes = mapOf("bilibili" to "ALWAYS")),
        )
        service.deleteSubscriber(subscriber.id)
        assertNull(LinkParseTargetConfigRepository.findByAddress(subscriber.address))
    }

    @Test
    fun createSubscriberAndSubscriptionExportImportShouldPreservePlatformLinkParseModes() = runBlocking {
        initDb("admin-platform-link-parse-export-import")
        val service = service(FakePublisherFollowPlugin())
        val createdSubscriber = service.createSubscriber(
            CreateSubscriberRequest(
                platformId = "qq",
                targetKind = "GROUP",
                externalId = "300",
                linkParsePlatformModes = mapOf(
                    "bilibili" to "ALWAYS",
                    "heibox" to "MENTION_ONLY",
                ),
            ),
        )

        assertNull(createdSubscriber.linkParseTriggerMode)
        assertEquals("FALLBACK", createdSubscriber.linkParseConfigSource)
        assertEquals(mapOf("bilibili" to "ALWAYS", "heibox" to "MENTION_ONLY"), createdSubscriber.linkParsePlatformModes)

        val createdSub = service.createSubscription(
            CreateSubscriptionRequest(
                subscriberId = createdSubscriber.id,
                publisherPlatform = "bilibili",
                publisherExternalId = "123",
            ),
        )
        val exported = service.exportSubscriptions(SubscriptionExportRequest(listOf(createdSub.subscription.id)))
        assertEquals(
            mapOf("bilibili" to "ALWAYS", "heibox" to "MENTION_ONLY"),
            exported.subscriptions.single().linkParsePlatformModes,
        )

        initDb("admin-platform-link-parse-import-target")
        val imported = service.importSubscriptions(exported)
        assertEquals(1, imported.created)
        val importedSubscriber = service.subscribers().single()
        assertEquals(
            mapOf("bilibili" to "ALWAYS", "heibox" to "MENTION_ONLY"),
            importedSubscriber.linkParsePlatformModes,
        )
    }

    @Test
    fun updatePublisherShouldSetClearAndListDrawTheme() {
        initDb("admin-publisher-theme")
        val publisher = PublisherRepository.upsertInfo(testPublisherInfo(name = "demo-up")).value
        val service = service(FakePublisherFollowPlugin())

        val themed = service.updatePublisher(
            publisher.id,
            UpdatePublisherRequest(themeColors = "#FE65A6;#BFFAFF"),
        )
        val listed = service.publishers().single()

        val storedTheme = assertNotNull(PublisherDrawThemeRepository.findByPublisherId(publisher.id))
        val themedTheme = assertNotNull(themed.drawTheme)
        val listedTheme = assertNotNull(listed.drawTheme)
        assertEquals(
            storedTheme.palette.backgroundColors,
            themedTheme.backgroundColors,
        )
        assertEquals(
            storedTheme.palette.backgroundColors,
            listedTheme.backgroundColors,
        )

        val cleared = service.updatePublisher(
            publisher.id,
            UpdatePublisherRequest(clearTheme = true),
        )

        assertNull(cleared.drawTheme)
        assertNull(PublisherDrawThemeRepository.findByPublisherId(publisher.id))
    }

    @Test
    fun drawLayoutsEndpointShouldReturnGlobalPluginAndAvailableLayouts() = testApplication {
        initDb("admin-draw-layouts-endpoint")
        val service = AdminService(
            pluginProvider = { emptyList() },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = {
                MainDynamicConfig(
                    draw = top.colter.dynamic.DrawSettings(
                        layout = "default",
                        platformLayouts = mapOf("Bilibili" to "folio", "heibox" to "relay"),
                    ),
                )
            },
        )
        application {
            adminModule(
                AdminServerContext(
                    token = "test-token",
                    service = service,
                    loginService = AdminLoginService(loginProviderResolver = { null }),
                ),
            )
        }

        val response = client.get("/api/draw-layouts") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        val body = response.bodyAsText()
        assertTrue(body.contains("\"currentLayout\":\"default\""))
        assertTrue(body.contains("\"bilibili\":\"folio\""))
        assertTrue(body.contains("\"heibox\":\"relay\""))
        assertTrue(body.contains("\"id\":\"starletter\""))
    }

    @Test
    fun publisherDrawLayoutShouldPersistSurviveThemeClearAndProfileRefreshAndExportImport() = runBlocking {
        initDb("admin-publisher-draw-layout")
        val publisher = PublisherRepository.upsertInfo(
            testPublisherInfo(
                name = "old-name",
                avatar = MediaRef("https://example.com/old-face.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/old-header.png", MediaKind.COVER),
            ),
        ).value
        val service = service(FakePublisherFollowPlugin())

        val updated = service.updatePublisher(
            publisher.id,
            UpdatePublisherRequest(drawLayout = "starletter", themeColors = "#FE65A6;#BFFAFF"),
        )
        assertEquals("starletter", updated.drawLayout)
        assertEquals("starletter", service.publishers().single().drawLayout)

        assertFailsWith<IllegalArgumentException> {
            service.updatePublisher(
                publisher.id,
                UpdatePublisherRequest(name = "不应写入", drawLayout = "unknown-layout"),
            )
        }
        assertEquals("old-name", PublisherRepository.findById(publisher.id)?.name)
        assertEquals("starletter", top.colter.dynamic.repository.PublisherDrawLayoutRepository.findByPublisherId(publisher.id)?.layout)

        // 清除主题色不能误删发布者布局
        val themeCleared = service.updatePublisher(publisher.id, UpdatePublisherRequest(clearTheme = true))
        assertNull(themeCleared.drawTheme)
        assertEquals("starletter", themeCleared.drawLayout)

        // 刷新发布者资料必须保留发布者布局
        val refreshed = service.refreshPublisherProfile(publisher.id)
        assertEquals("starletter", refreshed.drawLayout)

        // 订阅导出/导入往返保留发布者布局
        val subscriber = service.createSubscriber(
            CreateSubscriberRequest(platformId = "qq", targetKind = "GROUP", externalId = "501"),
        )
        val createdSub = service.createSubscription(
            CreateSubscriptionRequest(subscriberId = subscriber.id, publisherId = publisher.id),
        )
        val exported = service.exportSubscriptions(SubscriptionExportRequest(listOf(createdSub.subscription.id)))
        assertEquals("starletter", exported.subscriptions.single().publisher.drawLayout)

        initDb("admin-publisher-draw-layout-import-target")
        val imported = service.importSubscriptions(exported)
        assertEquals(1, imported.created)
        assertEquals("starletter", service.publishers().single().drawLayout)

        // 清除发布者布局与删除级联清理
        val importedPub = service.publishers().single()
        val clearedLayout = service.updatePublisher(importedPub.id, UpdatePublisherRequest(clearDrawLayout = true))
        assertNull(clearedLayout.drawLayout)
        assertNull(top.colter.dynamic.repository.PublisherDrawLayoutRepository.findByPublisherId(importedPub.id))

        service.updatePublisher(importedPub.id, UpdatePublisherRequest(drawLayout = "folio"))
        service.deletePublisher(importedPub.id)
        assertNull(top.colter.dynamic.repository.PublisherDrawLayoutRepository.findByPublisherId(importedPub.id))
    }

    @Test
    fun subscriptionChangesAndImportsKeepExistingPublisherStyle() = runBlocking {
        initDb("admin-subscription-style-scope")
        val service = service(FakePublisherFollowPlugin(), config = MainDynamicConfig(
            draw = top.colter.dynamic.DrawSettings(platformLayouts = mapOf("bilibili" to "folio")),
        ))
        val publisher = PublisherRepository.upsertInfo(testPublisherInfo()).value
        val updated = service.updatePublisher(publisher.id, UpdatePublisherRequest(drawLayout = "default", themeColors = "#123456"))
        assertEquals("default", updated.effectiveDrawLayout?.layout)
        assertEquals(DrawLayoutSource.PUBLISHER, updated.effectiveDrawLayout?.source)
        assertEquals("folio", updated.inheritedDrawLayout?.layout)
        val other = service.createSubscriber(CreateSubscriberRequest(platformId = "qq", targetKind = "GROUP", externalId = "888"))
        val request = CreateSubscriptionRequest(publisherId = publisher.id, subscriberId = other.id, publisherThemeColors = "#ABCDEF")
        assertFailsWith<NoSuchElementException> { service.createSubscription(request.copy(subscriberId = -1)) }
        service.createSubscription(request)
        assertEquals(updated.drawTheme, service.publishers().single().drawTheme)
        val item = SubscriptionExportItem(
            publisher = SubscriptionExportPublisher("bilibili", "USER", publisher.externalId, drawLayout = "relay", themeColors = "#987654"),
            target = SubscriptionExportTarget("qq", "GROUP", "999"),
        )
        val legacy = item.copy(publisher = item.publisher.copy(drawLayout = null, themeColors = null), target = item.target.copy(externalId = "777"))
        val result = service.importSubscriptions(SubscriptionExportDocument(exportedAtEpochSeconds = 1, subscriptions = listOf(item, legacy)))
        assertEquals(2, result.created)
        val after = service.publishers().single()
        assertEquals("default", after.drawLayout)
        assertEquals(updated.drawTheme, after.drawTheme)
        val cleared = service.updatePublisher(publisher.id, UpdatePublisherRequest(clearDrawLayout = true))
        assertEquals(DrawLayoutSource.PLATFORM, cleared.effectiveDrawLayout?.source)
        assertEquals("folio", cleared.effectiveDrawLayout?.layout)
    }

    @Test
    fun importedPublisherStyleUsesSuccessfulRowsAndResolvesConflictsPerField() = runBlocking {
        val base = SubscriptionExportItem(
            publisher = SubscriptionExportPublisher("bilibili", "USER", "123", drawLayout = "starletter", themeColors = "#abcdef"),
            target = SubscriptionExportTarget("qq", "GROUP", "100"),
        )
        val second = base.copy(publisher = base.publisher.copy(drawLayout = "relay", themeColors = "#ABCDEF"), target = base.target.copy(externalId = "101"))
        val invalid = base.copy(publisher = base.publisher.copy(themeColors = "#223344"), target = base.target.copy(externalId = "102"),
            policy = SubscriptionPolicy(enabledEvents = emptySet()))
        for ((index, rows) in listOf(listOf(base, second, invalid), listOf(invalid, second, base)).withIndex()) {
            initDb("admin-import-style-conflict-$index")
            val service = service(FakePublisherFollowPlugin())
            val result = service.importSubscriptions(SubscriptionExportDocument(exportedAtEpochSeconds = 1, subscriptions = rows))
            assertEquals(2, result.created)
            assertEquals(1, result.failed)
            assertTrue(result.warnings.any { "布局冲突" in it })
            val publisher = service.publishers().single()
            assertNull(publisher.drawLayout)
            assertEquals(DrawLayoutSource.GLOBAL, publisher.effectiveDrawLayout?.source)
            val expected = DrawThemeFactory.fromColors(listOf("#ABCDEF")).toPalette()
            assertEquals(expected.backgroundColors, publisher.drawTheme?.backgroundColors)
        }
    }

    @Test
    fun refreshPublisherProfileShouldOverwriteProfileAndRegenerateTheme() = runBlocking {
        initDb("admin-refresh-publisher-profile")
        val publisher = PublisherRepository.upsertInfo(
            testPublisherInfo(
                name = "旧名称",
                avatarBadgeKey = "old-badge",
                avatar = MediaRef("https://example.com/old-face.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/old-header.png", MediaKind.COVER),
                pendant = MediaRef("https://example.com/old-pendant.png", MediaKind.AVATAR),
            )
        ).value
        var initializedPublisherId: Int? = null
        val regeneratedPalette = DrawThemeFactory.fromColors(listOf("#112233", "#445566")).toPalette()
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            publisherThemeInitializer = PublisherThemeInitializer { refreshedPublisher, _ ->
                initializedPublisherId = refreshedPublisher.id
                assertNull(PublisherDrawThemeRepository.findByPublisherId(refreshedPublisher.id))
                PublisherDrawThemeRepository.upsert(
                    refreshedPublisher.id,
                    regeneratedPalette,
                )
            },
        )
        service.updatePublisher(publisher.id, UpdatePublisherRequest(themeColors = "#FE65A6;#BFFAFF"))

        val refreshed = service.refreshPublisherProfile(publisher.id)
        val stored = PublisherRepository.findById(publisher.id)
        val theme = assertNotNull(PublisherDrawThemeRepository.findByPublisherId(publisher.id))

        assertEquals(publisher.id, initializedPublisherId)
        assertEquals("demo-up", refreshed.name)
        assertEquals("https://example.com/face.png", refreshed.avatarUri)
        assertEquals("https://example.com/header.png", refreshed.bannerUri)
        assertNull(stored?.avatarBadgeKey)
        assertNull(stored?.pendant)
        assertEquals(regeneratedPalette.backgroundColors, theme.palette.backgroundColors)
        assertEquals(regeneratedPalette.backgroundColors, refreshed.drawTheme?.backgroundColors)
    }

    @Test
    fun refreshPublisherProfileShouldRestoreExistingThemeWhenRegenerationProducesNoTheme() = runBlocking {
        initDb("admin-refresh-publisher-profile-restore-theme")
        val publisher = PublisherRepository.upsertInfo(
            testPublisherInfo(
                name = "old-name",
                avatar = MediaRef("https://example.com/old-face.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/old-header.png", MediaKind.COVER),
            )
        ).value
        val service = service(plugin = FakePublisherFollowPlugin())
        service.updatePublisher(publisher.id, UpdatePublisherRequest(themeColors = "#FE65A6;#BFFAFF"))
        val previousTheme = assertNotNull(PublisherDrawThemeRepository.findByPublisherId(publisher.id))

        val refreshed = service.refreshPublisherProfile(publisher.id)
        val restoredTheme = assertNotNull(PublisherDrawThemeRepository.findByPublisherId(publisher.id))

        assertEquals("demo-up", refreshed.name)
        assertEquals("https://example.com/face.png", refreshed.avatarUri)
        assertEquals("https://example.com/header.png", refreshed.bannerUri)
        assertEquals(previousTheme.palette.backgroundColors, restoredTheme.palette.backgroundColors)
        assertEquals(previousTheme.palette.backgroundColors, refreshed.drawTheme?.backgroundColors)
    }

    @Test
    fun refreshSubscriberProfileShouldOverwriteNameAndAvatar() = runBlocking {
        initDb("admin-refresh-subscriber-profile")
        val oldAvatar = MediaRef("https://example.com/old-group.png", MediaKind.AVATAR)
        val newAvatar = MediaRef("https://example.com/new-group.png", MediaKind.AVATAR)
        val subscriber = SubscriberRepository.upsert(
            address = TargetAddress.of("qq", TargetKind.GROUP, "100"),
            name = "旧群名",
            avatar = oldAvatar,
        ).value
        LinkParseTargetConfigRepository.upsert(subscriber.address, LinkParseTriggerMode.ALWAYS, updatedBy = "test")
        val service = service(
            plugin = FakePublisherFollowPlugin(),
            sink = FakeMessageSinkPlugin(
                listOf(MessageTargetCandidate(subscriber.address, "新群名", newAvatar)),
            ),
        )

        val refreshed = service.refreshSubscriberProfile(subscriber.id)
        val stored = SubscriberRepository.findById(subscriber.id)

        assertEquals("新群名", refreshed.name)
        assertEquals(newAvatar.uri, refreshed.avatarUri)
        assertEquals("ALWAYS", refreshed.linkParseTriggerMode)
        assertEquals("新群名", stored?.name)
        assertEquals(newAvatar, stored?.avatar)
    }

    @Test
    fun deliveriesShouldReturnRecentRowsAndDashboardCounts() = runBlocking {
        initDb("admin-delivery-dashboard")
        val service = service(FakePublisherFollowPlugin())
        val message = Message(
            id = "message-admin",
            time = 1L,
            targets = listOf(
                TargetAddress.of(
                    platformId = "qq",
                    kind = TargetKind.GROUP,
                    externalId = "100",
                    scopeId = "scope-1",
                    threadId = "thread-1",
                    accountId = "bot-1",
                )
            ),
            batches = listOf(MessageBatch(listOf(MessageContent.Text("hello")))),
        )
        MessageDeliveryRepository.enqueue(message)
        val delivery = MessageDeliveryRepository.findByMessageId(message.id).single()
        MessageDeliveryRepository.markFailed(delivery.id, "network")

        val deliveries = service.deliveries(status = "FAILED", limit = 10)
        val filtered = service.deliveries(
            platformId = "qq",
            targetKind = "GROUP",
            query = "network",
            limit = 10,
        )
        val missed = service.deliveries(query = "missing", limit = 10)
        val dashboard = service.dashboard()

        assertEquals("FAILED", deliveries.single().status)
        assertEquals(deliveries.single().id, filtered.single().id)
        assertTrue(missed.isEmpty())
        assertTrue(dashboard.deliveryStatusCounts.any { it.state == DeliveryStatus.FAILED.name && it.count == 1L })
        assertEquals(1L, dashboard.deliveryHealth.recentFailedCount)
        assertEquals(0L, dashboard.deliveryHealth.historicalFailedCount)
        assertEquals(1L, dashboard.deliveryHealth.needsAttentionCount)
        assertEquals(delivery.id, dashboard.recentDeliveries.single().id)

        val detail = service.delivery(delivery.id)
        assertEquals(delivery.id, detail.delivery.id)
        assertEquals("scope-1", detail.delivery.targetScopeId)
        assertEquals("thread-1", detail.delivery.targetThreadId)
        assertEquals("bot-1", detail.delivery.targetAccountId)
        assertEquals("hello", detail.delivery.messagePreview)
        assertEquals("message-admin", assertNotNull(detail.message).jsonObject["id"]?.jsonPrimitive?.content)
    }

    @Test
    fun dashboardShouldSeparateHistoricalDeliveryFailuresFromCurrentHealth() = runBlocking {
        initDb("admin-dashboard-delivery-health")
        val service = service(FakePublisherFollowPlugin())
        val target = TargetAddress.of(
            platformId = "qq",
            kind = TargetKind.GROUP,
            externalId = "100",
        )
        val oldMessage = Message(
            id = "message-old-failure",
            time = 1L,
            targets = listOf(target),
            batches = listOf(MessageBatch(listOf(MessageContent.Text("old")))),
        )
        MessageDeliveryRepository.enqueue(oldMessage)
        val oldDelivery = MessageDeliveryRepository.findByMessageId(oldMessage.id).single()
        MessageDeliveryRepository.markFailed(oldDelivery.id, "old network")
        transaction {
            MessageDeliveryTable.update({ MessageDeliveryTable.id eq oldDelivery.id }) {
                it[updatedAt] = Instant.fromEpochSeconds(1)
            }
        }

        val pendingMessage = Message(
            id = "message-current-pending",
            time = 2L,
            targets = listOf(TargetAddress.of("qq", TargetKind.USER, "200")),
            batches = listOf(MessageBatch(listOf(MessageContent.Text("pending")))),
        )
        MessageDeliveryRepository.enqueue(pendingMessage)

        val dashboard = service.dashboard()

        assertTrue(dashboard.deliveryStatusCounts.any { it.state == DeliveryStatus.FAILED.name && it.count == 1L })
        assertEquals(1L, dashboard.deliveryHealth.historicalFailedCount)
        assertEquals(0L, dashboard.deliveryHealth.recentFailedCount)
        assertEquals(0L, dashboard.deliveryHealth.needsAttentionCount)
        assertTrue(dashboard.recentDeliveries.isEmpty())
    }

    @Test
    fun incomingMessagesApiShouldReturnAuditRowsAndDetail() = testApplication {
        initDb("admin-incoming-api")
        val traceId = "trace-admin"
        val target = TargetAddress.of("qq", TargetKind.GROUP, "100")
        IncomingMessageAuditRepository.recordMessage(
            IncomingAuditWriteRequest(
                sourcePlugin = "onebot",
                message = IncomingMessage(
                    platformId = PlatformId.of("qq"),
                    target = target,
                    senderId = "sender-1",
                    botAccountId = "bot-1",
                    messageId = "platform-message-1",
                    timestamp = 90,
                    text = "/status",
                    segments = listOf(IncomingMessageSegment.Text("/status")),
                    rawFormat = "json",
                    rawPayload = """{"message":"/status"}""",
                ),
                traceId = traceId,
                replyToMessageId = "reply-1",
                intent = IncomingMessageIntent.Command,
                recordPolicy = IncomingMessageRecordPolicy.Audit,
                receivedAtEpochSeconds = 100,
                dedupeKey = "dedupe-$traceId",
                sourceEventId = "event-$traceId",
            )
        )
        IncomingMessageAuditRepository.recordProcessing(
            IncomingProcessingWriteRequest(
                traceId = traceId,
                stage = IncomingProcessingStage.COMMAND_EXECUTE,
                handlerId = "status",
                result = IncomingProcessingResult.SUCCEEDED,
                commandPath = "status",
                role = "USER",
                durationMs = 12,
            )
        )
        val outbound = Message(
            id = "message-incoming-related",
            time = 101,
            correlationId = traceId,
            replyToMessageId = "platform-message-1",
            targets = listOf(target),
            batches = listOf(MessageBatch(listOf(MessageContent.Text("ok")))),
        )
        MessageDeliveryRepository.enqueue(outbound)
        val delivery = MessageDeliveryRepository.findByMessageId(outbound.id).single()
        MessageDeliveryRepository.markSent(delivery.id, sinkMessageId = "sink-1")

        application {
            adminModule(staticRouteContext())
        }

        val listResponse = client.get("/api/incoming-messages?includeTrace=true&traceId=$traceId&limit=10") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        val detailResponse = client.get("/api/incoming-messages/$traceId") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }

        assertEquals(HttpStatusCode.OK, listResponse.status)
        val listBody = listResponse.bodyAsText()
        assertTrue(listBody.contains("\"traceId\":\"$traceId\""))
        assertTrue(listBody.contains("\"recordPolicy\":\"AUDIT\""))
        assertTrue(listBody.contains("\"lastProcessingResult\":\"SUCCEEDED\""))

        assertEquals(HttpStatusCode.OK, detailResponse.status)
        val detailBody = detailResponse.bodyAsText()
        assertTrue(detailBody.contains("\"traceId\":\"$traceId\""))
        assertTrue(detailBody.contains("\"stage\":\"COMMAND_EXECUTE\""))
        assertTrue(detailBody.contains("\"messageId\":\"message-incoming-related\""))
        assertTrue(detailBody.contains("\"correlationId\":\"$traceId\""))
    }

    @Test
    fun deliveriesShouldHideInternalTransientRecordsByDefault() = runBlocking {
        initDb("admin-delivery-internal-filter")
        val service = service(FakePublisherFollowPlugin())
        val target = TargetAddress.of("qq", TargetKind.GROUP, "100")
        val durable = Message(
            id = "message-admin-durable",
            time = 1L,
            targets = listOf(target),
            batches = listOf(MessageBatch(listOf(MessageContent.Text("hello")))),
        )
        val transient = durable.copy(
            id = "message-admin-transient",
            kind = OutboundMessageKind.PROGRESS,
            importance = MessageImportance.LOW,
            visibility = MessageVisibility.INTERNAL,
            recordPolicy = MessageRecordPolicy.Transient(),
        )

        MessageDeliveryRepository.enqueue(durable)
        MessageDeliveryRepository.createMessageOnly(transient)
        MessageDeliveryRepository.createDeliveryRecord(transient, target, DeliveryStatus.SENT, attempts = 1)

        val defaultRows = service.deliveries(limit = 10)
        val internalRows = service.deliveries(limit = 10, includeInternal = true)

        assertEquals(listOf("message-admin-durable"), defaultRows.map { it.messageId })
        assertEquals(listOf("message-admin-transient", "message-admin-durable"), internalRows.map { it.messageId })
        val transientRow = internalRows.first()
        assertEquals("PROGRESS", transientRow.messageKind)
        assertEquals("LOW", transientRow.messageImportance)
        assertEquals("INTERNAL", transientRow.messageVisibility)
        assertEquals("TRANSIENT", transientRow.messageRecordPolicy)
    }

    @Test
    fun deliveriesShouldFilterByOutboundMetadataAndSendResult() = runBlocking {
        initDb("admin-delivery-advanced-filter")
        val service = service(FakePublisherFollowPlugin())
        val groupTarget = TargetAddress.of("qq", TargetKind.GROUP, "100", accountId = "target-account")
        val userTarget = TargetAddress.of("qq", TargetKind.USER, "200")
        val durable = Message(
            id = "message-filter-durable",
            time = 10L,
            sourcePlugin = "test-source",
            renderVariant = "card",
            replyToMessageId = "reply-1",
            correlationId = "corr-1",
            targets = listOf(groupTarget),
            batches = listOf(MessageBatch(listOf(MessageContent.Text("durable")))),
        )
        val transient = durable.copy(
            id = "message-filter-transient",
            time = 11L,
            kind = OutboundMessageKind.PROGRESS,
            importance = MessageImportance.LOW,
            visibility = MessageVisibility.INTERNAL,
            recordPolicy = MessageRecordPolicy.Transient(retentionSeconds = 60),
            targets = listOf(userTarget),
        )

        MessageDeliveryRepository.enqueue(durable)
        val durableDelivery = MessageDeliveryRepository.findByMessageId(durable.id).single()
        MessageDeliveryRepository.markSent(
            deliveryId = durableDelivery.id,
            sinkMessageId = "sink-1",
            sinkRouteId = "route-a",
            sinkAccountId = "account-a",
        )
        MessageDeliveryRepository.createMessageOnly(transient)
        MessageDeliveryRepository.createDeliveryRecord(
            message = transient,
            target = userTarget,
            status = DeliveryStatus.FAILED,
            attempts = 1,
            lastError = "progress failed",
        )

        val progressRows = service.deliveries(
            messageKind = OutboundMessageKind.PROGRESS.name,
            messageImportance = MessageImportance.LOW.name,
            messageVisibility = MessageVisibility.INTERNAL.name,
            messageRecordPolicy = MessageRecordPolicyType.TRANSIENT.name,
            targetId = "200",
            result = "HAS_ERROR",
            limit = 10,
        )
        val transientRows = service.deliveries(messageRecordPolicy = MessageRecordPolicyType.TRANSIENT.name, limit = 10)
        val receiptRows = service.deliveries(
            sinkRouteId = "route-a",
            sinkAccountId = "account-a",
            result = "HAS_RECEIPT",
            query = "corr-1",
            limit = 10,
        )
        val previewRows = service.deliveries(query = "durable", limit = 10)
        val internalPreviewRows = service.deliveries(query = "durable", limit = 10, includeInternal = true)
        val noReceiptRows = service.deliveries(result = "NO_RECEIPT", limit = 10, includeInternal = true)

        assertEquals(listOf("message-filter-transient"), progressRows.map { it.messageId })
        assertEquals(listOf("message-filter-transient"), transientRows.map { it.messageId })
        assertEquals(listOf("message-filter-durable"), receiptRows.map { it.messageId })
        assertEquals(listOf("message-filter-durable"), previewRows.map { it.messageId })
        assertEquals(listOf("message-filter-transient", "message-filter-durable"), internalPreviewRows.map { it.messageId })
        assertEquals(listOf("message-filter-transient"), noReceiptRows.map { it.messageId })
        val durableRow = receiptRows.single()
        assertEquals("test-source", durableRow.sourcePlugin)
        assertEquals("reply-1", durableRow.replyToMessageId)
        assertEquals("corr-1", durableRow.correlationId)
        assertEquals("route-a", durableRow.sinkRouteId)
        assertEquals("account-a", durableRow.sinkAccountId)
        assertEquals("durable", durableRow.messagePreview)
        assertTrue(progressRows.single().transientExpiresAtEpochSeconds != null)
    }

    @Test
    fun logsShouldFilterBySinceAndLevel() {
        AdminLogBuffer.clearForTest()
        AdminLogBuffer.append(
            AdminLogRecord(
                seq = AdminLogBuffer.nextSequence(),
                timestampEpochMillis = 100,
                level = "INFO",
                loggerName = "test.info",
                threadName = "test",
                message = "ready",
            )
        )
        AdminLogBuffer.append(
            AdminLogRecord(
                seq = AdminLogBuffer.nextSequence(),
                timestampEpochMillis = 150,
                level = "WARN",
                loggerName = "test.warn",
                threadName = "test",
                message = "careful",
            )
        )
        AdminLogBuffer.append(
            AdminLogRecord(
                seq = AdminLogBuffer.nextSequence(),
                timestampEpochMillis = 200,
                level = "ERROR",
                loggerName = "test.error",
                threadName = "test",
                message = "boom",
            )
        )
        val service = service(FakePublisherFollowPlugin())

        val errors = service.logs(level = "ERROR", limit = 10)
        val warningsAndErrors = service.logs(level = "ERROR,WARN", limit = 10)
        val afterFirst = service.logs(since = 1, limit = 10)

        assertEquals(listOf("boom"), errors.entries.map { it.message })
        assertEquals(listOf("careful", "boom"), warningsAndErrors.entries.map { it.message })
        assertEquals(listOf("careful", "boom"), afterFirst.entries.map { it.message })
    }

    @Test
    fun logsShouldTrimCapacityCoerceLimitAndMatchThrowableKeyword() {
        AdminLogBuffer.clearForTest(capacity = 3)
        try {
            repeat(5) { index ->
                AdminLogBuffer.append(
                    AdminLogRecord(
                        seq = AdminLogBuffer.nextSequence(),
                        timestampEpochMillis = index.toLong(),
                        level = "INFO",
                        loggerName = "test.capacity",
                        threadName = "test",
                        message = "message-$index",
                        throwable = if (index == 4) "needle throwable stack" else null,
                    )
                )
            }
            val service = service(FakePublisherFollowPlugin())

            val all = service.logs(limit = 100)
            val coercedLimit = service.logs(limit = 0)
            val keyword = service.logs(query = "needle", limit = 10)

            assertEquals(3, all.capacity)
            assertEquals(3, all.retainedCount)
            assertEquals(listOf("message-2", "message-3", "message-4"), all.entries.map { it.message })
            assertEquals(listOf("message-4"), coercedLimit.entries.map { it.message })
            assertEquals(listOf("message-4"), keyword.entries.map { it.message })
        } finally {
            AdminLogBuffer.clearForTest()
        }
    }

    @Test
    fun logsShouldTruncateLongMessageAndThrowableBeforeBuffering() {
        AdminLogBuffer.clearForTest()
        try {
            AdminLogBuffer.append(
                AdminLogRecord(
                    seq = AdminLogBuffer.nextSequence(),
                    timestampEpochMillis = 100,
                    level = "ERROR",
                    loggerName = "test.truncate",
                    threadName = "test",
                    message = "m".repeat(AdminLogBuffer.MAX_MESSAGE_CHARS + 200),
                    throwable = "t".repeat(AdminLogBuffer.MAX_THROWABLE_CHARS + 200),
                )
            )
            val entry = service(FakePublisherFollowPlugin()).logs(limit = 10).entries.single()

            assertTrue(entry.message.length <= AdminLogBuffer.MAX_MESSAGE_CHARS)
            assertTrue(entry.message.contains("已截断"))
            assertTrue(entry.throwable!!.length <= AdminLogBuffer.MAX_THROWABLE_CHARS)
            assertTrue(entry.throwable.contains("已截断"))
        } finally {
            AdminLogBuffer.clearForTest()
        }
    }

    @Test
    fun logsShouldSanitizeControlCharactersAndPreserveEmojiSurrogatePairs() {
        AdminLogBuffer.clearForTest()
        try {
            AdminLogBuffer.append(
                AdminLogRecord(
                    seq = AdminLogBuffer.nextSequence(),
                    timestampEpochMillis = 100,
                    level = "WARN",
                    loggerName = "test.sanitize",
                    threadName = "test",
                    message = "target=qq-official\u001FGROUP\u001F43\u001F\u001F,platform=bilibili target=onebot\u001FGROUP\u001F100\u001F\u001F，platform=bilibili scope=discord\u001FCHANNEL\u001F200\u001Fg1\u001Ft1\u0000\nline\t2",
                    throwable = "err\u0007\u001Fdetail\u001F",
                )
            )
            val entry = service(FakePublisherFollowPlugin()).logs(query = "qq-official:GROUP:43", limit = 10).entries.single()
            assertEquals(
                "target=qq-official:GROUP:43,platform=bilibili target=onebot:GROUP:100，platform=bilibili scope=discord:CHANNEL:200:g1:t1\nline\t2",
                entry.message,
            )
            assertEquals("err:detail", entry.throwable)

            val suffixLen = "\n... 已截断，完整内容请查看控制台日志".length
            val prefixLen = AdminLogBuffer.MAX_MESSAGE_CHARS - suffixLen - 1
            val emojiMessage = "a".repeat(prefixLen) + "😀" + "b".repeat(100)
            AdminLogBuffer.append(
                AdminLogRecord(
                    seq = AdminLogBuffer.nextSequence(),
                    timestampEpochMillis = 101,
                    level = "INFO",
                    loggerName = "test.surrogate",
                    threadName = "test",
                    message = emojiMessage,
                )
            )
            val truncated = service(FakePublisherFollowPlugin()).logs(logger = "test.surrogate", limit = 10).entries.single().message
            assertTrue(truncated.length <= AdminLogBuffer.MAX_MESSAGE_CHARS)
            assertTrue(truncated.contains("已截断"))
            val beforeSuffix = truncated.substringBefore("\n... 已截断")
            assertFalse(beforeSuffix.last().isHighSurrogate())
        } finally {
            AdminLogBuffer.clearForTest()
        }
    }

    @Test
    fun dashboardShouldShowOnlyRecentWarningsAndErrorsFromFullLogBuffer() = runBlocking {
        initDb("admin-dashboard-log-buffer")
        AdminLogBuffer.clearForTest(capacity = 100)
        try {
            AdminLogBuffer.append(
                AdminLogRecord(
                    seq = AdminLogBuffer.nextSequence(),
                    timestampEpochMillis = 100,
                    level = "ERROR",
                    loggerName = "test.dashboard",
                    threadName = "test",
                    message = "early boom",
                )
            )
            val recentTimestamp = System.currentTimeMillis()
            AdminLogBuffer.append(
                AdminLogRecord(
                    seq = AdminLogBuffer.nextSequence(),
                    timestampEpochMillis = recentTimestamp,
                    level = "WARN",
                    loggerName = "test.dashboard",
                    threadName = "test",
                    message = "recent warning",
                )
            )
            repeat(50) { index ->
                AdminLogBuffer.append(
                    AdminLogRecord(
                        seq = AdminLogBuffer.nextSequence(),
                        timestampEpochMillis = 200 + index.toLong(),
                        level = "INFO",
                        loggerName = "test.dashboard",
                        threadName = "test",
                        message = "info-$index",
                    )
                )
            }

            val dashboard = service(FakePublisherFollowPlugin()).dashboard()

            assertEquals(listOf("recent warning"), dashboard.recentLogs.map { it.message })
        } finally {
            AdminLogBuffer.clearForTest()
        }
    }

    @Test
    fun pluginLifecycleShouldStartAndStopLoadedPlugins() {
        var info = PluginInfo(
            descriptor = PluginDescriptor(
                id = "demo-plugin",
                name = "Demo",
                version = "1.0.0",
                mainClass = "Demo",
            ),
            capabilities = setOf(PluginCapability.MESSAGE_SINK),
            state = PluginState.LOADED,
            sourceJarPath = "plugins/demo.jar",
        )
        val service = AdminService(
            pluginProvider = { listOf(info) },
            publisherLookupResolver = { null },
            publisherFollowResolver = { null },
            configProvider = { MainDynamicConfig() },
            pluginStarter = { info = info.copy(state = PluginState.ACTIVE) },
            pluginStopper = { info = info.copy(state = PluginState.LOADED) },
        )

        assertTrue(service.startPlugin("demo-plugin").changed)
        assertEquals("ACTIVE", service.plugins().single().state)
        assertTrue(service.stopPlugin("demo-plugin").changed)
        assertEquals("LOADED", service.plugins().single().state)
    }

    private fun initDb(suffix: String) {
        val tempDir = createTempDirectory("dynamic-bot-admin-$suffix").toFile()
        PersistenceManager.init(tempDir.resolve("test.db").path)
    }

    private fun service(
        plugin: PublisherLookupPlugin,
        sink: MessageSinkPlugin? = null,
        config: MainDynamicConfig = MainDynamicConfig(),
        followPlugin: PublisherFollowPlugin? = plugin as? PublisherFollowPlugin,
        publisherThemeInitializer: PublisherThemeInitializer = PublisherThemeInitializer { _, _ -> },
        eventBus: EventBus = EventBus(),
    ): AdminService {
        return AdminService(
            pluginProvider = { emptyList() },
            messageSinkProvider = {
                sink?.let {
                    listOf(
                        PluginHandle(
                            PluginInfo(
                                descriptor = PluginDescriptor("onebot", "OneBot", "1.0.0", "OneBot"),
                                capabilities = setOf(PluginCapability.MESSAGE_SINK),
                                state = PluginState.ACTIVE,
                                sourceJarPath = "plugins/onebot.jar",
                            ),
                            it,
                        )
                    )
                }.orEmpty()
            },
            publisherLookupResolver = { platformId -> plugin.takeIf { platformId == plugin.platformId.value } },
            publisherFollowResolver = { platformId -> followPlugin?.takeIf { platformId == it.platformId.value } },
            configProvider = { config },
            publisherThemeInitializer = publisherThemeInitializer,
            eventBus = eventBus,
        )
    }

    private fun staticRouteContext(
        drawAssetRegistry: PlatformDrawAssetRegistry = PlatformDrawAssetRegistry(),
        pluginCatalogService: PluginCatalogService? = null,
        pluginManager: PluginManager? = null,
        keywordMedia: KeywordResponseMediaService = KeywordResponseMediaService({ MainDynamicConfig() }),
    ): AdminServerContext {
        return AdminServerContext(
            token = "test-token",
            service = AdminService(
                pluginProvider = { emptyList() },
                publisherLookupResolver = { null },
                publisherFollowResolver = { null },
                pluginAdminPageProvider = { pluginManager?.getPluginAdminPages().orEmpty() },
                configProvider = { MainDynamicConfig() },
                pluginCatalogService = pluginCatalogService,
                keywordResponseMediaService = keywordMedia,
            ),
            loginService = AdminLoginService(
                loginProviderResolver = { null },
            ),
            drawAssetRegistry = drawAssetRegistry,
            pluginManager = pluginManager,
        )
    }

    private class FakeAdminLinkResolver(platform: String) : LinkResolver {
        override val platformId: PlatformId = PlatformId.of(platform)
        override fun matchesLink(inputUrl: String): Boolean = false
        override suspend fun parseLink(inputUrl: String): ParsedLink? = null
        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution =
            LinkResolution.Failed(parsedLink, "unused")
    }

    private class FakeAdminPagePlugin : MessageSinkPlugin, PluginAdminPageProvider, PluginAdminApiProvider {
        override val transportId: String = "fake-admin"
        override val supportedTargetPlatforms: Set<PlatformId> = setOf(PlatformId.of("qq"))
        override val adminPages: List<PluginAdminPageDescriptor> = listOf(
            PluginAdminPageDescriptor(
                id = "rules",
                title = "翻译规则",
                subtitle = "管理翻译插件规则",
                navGroup = "插件功能",
                navIcon = "译",
                resourceRoot = "admin",
                entryHtml = "test-plugin-page.html",
                entryScript = "test-plugin-page.js",
            )
        )

        override suspend fun handleAdminApi(request: PluginAdminApiRequest): PluginAdminApiResponse {
            return PluginAdminApiResponse.ok(
                JsonObject(
                    mapOf(
                        "method" to JsonPrimitive(request.method),
                        "path" to JsonPrimitive(request.path),
                    )
                )
            )
        }
    }

    private class FakePublisherFollowPlugin : PublisherFollowPlugin {
        override val platformId: PlatformId = PlatformId.of("bilibili")
        override val platformDescriptor: PlatformDescriptor = PlatformDescriptor.of(
            id = "bilibili",
            displayName = "Bilibili",
            capabilities = setOf(PlatformCapability.PUBLISHER_SOURCE, PlatformCapability.LIVE_SOURCE),
        )
        var followed: Boolean = false
        var fetchPublisherInfoCalls: Int = 0
        var searchPublisherInfoCalls: Int = 0
        var queryFollowStateCalls: Int = 0
        var followPublisherCalls: Int = 0
        var followPublisherError: Exception? = null
        var unfollowPublisherCalls: Int = 0
        var unfollowStatus: FollowActionStatus = FollowActionStatus.DONE
        val followPublisherBatches: MutableList<List<String>> = mutableListOf()
        val searchResultsByQuery: MutableMap<String, List<PublisherInfo>> = linkedMapOf()

        override suspend fun fetchPublisherInfo(userId: String): PublisherInfo? {
            fetchPublisherInfoCalls += 1
            return PublisherInfo(
                key = PublisherKey.of(platformId = platformId.value, externalId = userId),
                name = "demo-up",
                avatar = MediaRef("https://example.com/face.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/header.png", MediaKind.COVER),
            )
        }

        override suspend fun searchPublisherInfo(query: String, limit: Int): List<PublisherInfo> {
            searchPublisherInfoCalls += 1
            return searchResultsByQuery[query]
                ?.take(limit)
                ?: fetchPublisherInfo(query)?.let(::listOf).orEmpty()
        }

        override suspend fun queryFollowState(userId: String): FollowState {
            queryFollowStateCalls += 1
            return FollowState.NOT_FOLLOWING
        }

        override suspend fun followPublisher(userId: String): FollowActionResult {
            followPublisherCalls += 1
            followPublisherError?.let { throw it }
            followed = true
            return FollowActionResult(FollowActionStatus.DONE)
        }

        override suspend fun followPublishers(userIds: Collection<String>): Map<String, FollowActionResult> {
            val ids = userIds.toList()
            followPublisherBatches += ids
            followed = true
            return ids.associateWith { FollowActionResult(FollowActionStatus.DONE) }
        }

        override suspend fun unfollowPublisher(userId: String): FollowActionResult {
            unfollowPublisherCalls += 1
            return FollowActionResult(unfollowStatus, if (unfollowStatus == FollowActionStatus.FAILED) "测试失败" else null)
        }
    }

    private class FakePublisherLookupPlugin : PublisherLookupPlugin {
        override val platformId: PlatformId = PlatformId.of("bilibili")
        var fetchPublisherInfoCalls: Int = 0

        override suspend fun fetchPublisherInfo(userId: String): PublisherInfo {
            fetchPublisherInfoCalls += 1
            return PublisherInfo(
                key = PublisherKey.of(platformId = platformId.value, externalId = userId),
                name = "demo-up",
                avatar = MediaRef("https://example.com/face.png", MediaKind.AVATAR),
            )
        }
    }

    private class FakeMessageSinkPlugin(
        private val targets: List<MessageTargetCandidate>,
    ) : MessageSinkPlugin {
        override val transportId: String = "onebot"
        override val supportedTargetPlatforms: Set<PlatformId> = setOf(PlatformId.of("qq"))
        override val supportedTargetKinds: Set<TargetKind> = setOf(TargetKind.GROUP, TargetKind.USER)
        var listMessageTargetsCalls: Int = 0
        var resolveMessageTargetCalls: Int = 0

        override suspend fun listMessageTargets(kind: TargetKind?): List<MessageTargetCandidate> {
            listMessageTargetsCalls += 1
            return targets.filter { kind == null || it.address.kind == kind }
        }

        override suspend fun resolveMessageTarget(address: TargetAddress): MessageTargetCandidate? {
            resolveMessageTargetCalls += 1
            if (!supportsTarget(address)) return null
            return targets.firstOrNull { it.address.stableValue() == address.stableValue() }
        }
    }

    private class FakeCommandHandler(
        override val spec: CommandSpec,
    ) : CommandHandler {
        override suspend fun handle(invocation: CommandInvocation): CommandExecutionResult {
            return CommandExecutionResult.success("ok")
        }
    }

    private class StaticCatalogDownloader(
        private val catalogBytes: ByteArray,
        private val sha256: String = "a".repeat(64),
    ) : PluginCatalogDownloader {
        override fun downloadToByteArray(url: String, timeoutSeconds: Double, maxBytes: Long): ByteArray {
            if (url.endsWith("/plugin.yml")) {
                return "id: demo-plugin\nname: Demo Plugin\nversion: 1.0.0\nmainClass: Demo\napiVersion: ${top.colter.dynamic.core.plugin.CORE_PLUGIN_API_VERSION}"
                    .toByteArray(Charsets.UTF_8)
            }
            if (!url.contains("api.github.com/repos/")) return catalogBytes
            return """
                {
                  "tag_name": "v1.0.0",
                  "html_url": "https://github.com/Colter23/demo-plugin/releases/tag/v1.0.0",
                  "assets": [
                    {
                      "name": "demo-plugin-1.0.0-all.jar",
                      "browser_download_url": "https://github.com/Colter23/demo-plugin/releases/download/v1.0.0/demo-plugin-1.0.0-all.jar",
                      "size": 128,
                      "digest": "sha256:$sha256"
                    },
                    {
                      "name": "plugin.yml",
                      "browser_download_url": "https://github.com/Colter23/demo-plugin/releases/download/v1.0.0/plugin.yml",
                      "size": 128
                    }
                  ]
                }
            """.trimIndent().toByteArray(Charsets.UTF_8)
        }

        override fun downloadToFile(
            url: String,
            destination: File,
            timeoutSeconds: Double,
            maxBytes: Long,
        ): PluginCatalogDownloadResult {
            destination.parentFile?.mkdirs()
            destination.writeBytes(ByteArray(0))
            return PluginCatalogDownloadResult(bytesRead = 0, sha256 = "")
        }
    }
}
