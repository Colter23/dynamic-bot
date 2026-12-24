package top.colter.dynamic.link

import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.createTempDirectory
import kotlin.io.path.createDirectories
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import top.colter.dynamic.LinkParseProgressReplyConfig
import top.colter.dynamic.LinkParseTriggerMode
import top.colter.dynamic.PushTemplates
import top.colter.dynamic.TemplateOverrides
import top.colter.dynamic.LinkParsingConfig
import top.colter.dynamic.LinkVideoDownloadConfig
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.command.CommandListener
import top.colter.dynamic.command.CommandRegistry
import top.colter.dynamic.core.data.CommandContext
import top.colter.dynamic.core.data.CommandStatus
import top.colter.dynamic.core.data.DeliveryStatus
import top.colter.dynamic.core.data.DynamicMetric
import top.colter.dynamic.core.data.IncomingMessage
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.PlatformId
import top.colter.dynamic.core.data.PublisherInfo
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.event.PublisherPersistenceMode
import top.colter.dynamic.core.event.SourceUpdatePublishRequest
import top.colter.dynamic.core.event.SourceUpdatePublishResult
import top.colter.dynamic.core.event.SourceUpdatePublisher
import top.colter.dynamic.core.link.LinkKinds
import top.colter.dynamic.core.link.LinkPreview
import top.colter.dynamic.core.link.LinkResolution
import top.colter.dynamic.core.link.LinkResolver
import top.colter.dynamic.core.link.LinkVideoDownloadRequest
import top.colter.dynamic.core.link.LinkVideoDownloadResult
import top.colter.dynamic.core.link.LinkVideoResource
import top.colter.dynamic.core.link.LinkVideoDownloader
import top.colter.dynamic.core.link.ParsedLink
import top.colter.dynamic.core.plugin.PublisherLookupPlugin
import top.colter.dynamic.core.plugin.MessageSendRequest
import top.colter.dynamic.core.plugin.MessageSendResult
import top.colter.dynamic.draw.LinkPreviewRenderer
import top.colter.dynamic.event.CommandEvent
import top.colter.dynamic.event.CommandResultEvent
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.event.IncomingTextMessageEvent
import top.colter.dynamic.event.Listener
import top.colter.dynamic.incoming.IncomingBotAccountSelector
import top.colter.dynamic.repository.LinkParseTargetConfigRepository
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.PersistenceManager
import top.colter.dynamic.repository.PublisherRepository
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testPublisherInfo
import top.colter.dynamic.testPublisherKey
import top.colter.dynamic.util.truncateForDisplay

class LinkParseServiceTest {
    @Test
    fun `parse command should resolve multiple links and publish read-only dynamic requests`() = runBlocking {
        initDb("parse-command-multiple")
        val eventBus = EventBus()
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val listener = CommandListener(
            publisherLookupResolver = { null },
            config = MainDynamicConfig(
                command = top.colter.dynamic.CommandConfig(requirePermissionRule = false),
                linkParsing = LinkParsingConfig(maxLinksPerMessage = 5),
            ),
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            commandRegistry = CommandRegistry(),
            eventBus = eventBus,
        )

        val result = dispatchCommand(
            eventBus,
            listener,
            commandEvent("/db 解析 https://t.bilibili.com/1 https://t.bilibili.com/2"),
        )
        val first = withTimeout(3_000) { sourceUpdates.receive() }
        val second = withTimeout(3_000) { sourceUpdates.receive() }

        assertEquals(CommandStatus.SUCCESS, result.status)
        assertTrue(renderMessage(result).contains("成功 2 个"))
        assertEquals(listOf("1", "2"), resolver.resolvedIds)
        assertEquals(listOf("1", "2"), listOf(first.update.key.externalId, second.update.key.externalId))
        assertEquals(PublisherPersistenceMode.READ_ONLY, first.publisherPersistenceMode)
        assertEquals(LINK_PARSE_EVENT_LABEL, first.deliveryTag)
    }

    @Test
    fun `link parse service should enrich missing publisher info without writing publisher database`() = runBlocking {
        initDb("publisher-enrich")
        val publisherKey = testPublisherKey(platformId = "bilibili", externalId = "123")
        val resolver = FakeLinkResolver(
            publisher = testPublisherInfo(
                key = publisherKey,
                name = "",
                avatar = MediaRef("", MediaKind.AVATAR),
            ),
        )
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val service = linkService(
            resolversProvider = { listOf(resolver) },
            snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            publisherLookupResolver = {
                FakePublisherLookupPlugin(
                    testPublisherInfo(
                        key = testPublisherKey(platformId = "bilibili", externalId = "123"),
                        name = "补全用户",
                        avatar = MediaRef("https://example.com/avatar.png", MediaKind.AVATAR),
                        banner = MediaRef("https://example.com/banner.png", MediaKind.COVER),
                    )
                )
            },
        )

        val result = service.parseAndDispatch(
            text = "https://t.bilibili.com/1",
            context = commandEvent("").context,
            maxLinks = 1,
        )
        val request = withTimeout(3_000) { sourceUpdates.receive() }

        assertEquals(1, result.forwarded.size)
        assertEquals("补全用户", request.update.publisher.name)
        assertEquals("https://example.com/avatar.png", request.update.publisher.avatar.uri)
        assertEquals("https://example.com/banner.png", request.update.publisher.banner?.uri)
        assertNull(PublisherRepository.findByKey(publisherKey))
    }

    @Test
    fun `link parse service should continue remote lookup when stored dynamic publisher is incomplete`() = runBlocking {
        initDb("publisher-enrich-stored-incomplete")
        val publisherKey = testPublisherKey(platformId = "bilibili", externalId = "123")
        PublisherRepository.upsertInfo(
            testPublisherInfo(
                key = publisherKey,
                name = "本地用户",
                avatar = MediaRef("https://example.com/local-avatar.png", MediaKind.AVATAR),
                banner = null,
            ),
        )
        val resolver = FakeLinkResolver(
            publisher = testPublisherInfo(
                key = publisherKey,
                name = "",
                avatar = MediaRef("", MediaKind.AVATAR),
                banner = null,
            ),
        )
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val lookup = FakePublisherLookupPlugin(
            testPublisherInfo(
                key = publisherKey,
                name = "远程用户",
                avatar = MediaRef("https://example.com/remote-avatar.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/remote-banner.png", MediaKind.COVER),
            )
        )
        val service = linkService(
            resolversProvider = { listOf(resolver) },
            snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            publisherLookupResolver = { lookup },
        )

        val result = service.parseAndDispatch(
            text = "https://t.bilibili.com/1",
            context = commandEvent("").context,
            maxLinks = 1,
        )
        val request = withTimeout(3_000) { sourceUpdates.receive() }

        assertEquals(1, result.forwarded.size)
        assertEquals(1, lookup.fetchPublisherInfoCalls)
        assertEquals("本地用户", request.update.publisher.name)
        assertEquals("https://example.com/local-avatar.png", request.update.publisher.avatar.uri)
        assertEquals("https://example.com/remote-banner.png", request.update.publisher.banner?.uri)
        assertNull(PublisherRepository.findByKey(publisherKey)?.banner)
    }

    @Test
    fun `preview publisher should prefer local banner without remote lookup`() = runBlocking {
        initDb("preview-publisher-local-banner")
        val publisherKey = testPublisherKey(platformId = "bilibili", externalId = "42")
        PublisherRepository.upsertInfo(
            testPublisherInfo(
                key = publisherKey,
                name = "本地 UP",
                avatar = MediaRef("https://example.com/local-avatar.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/local-banner.png", MediaKind.COVER),
            ),
        )
        val lookup = FakePublisherLookupPlugin(
            testPublisherInfo(
                key = publisherKey,
                name = "远程 UP",
                avatar = MediaRef("https://example.com/remote-avatar.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/remote-banner.png", MediaKind.COVER),
            )
        )
        var renderedPreview: LinkPreview? = null
        val service = linkService(
            resolversProvider = {
                listOf(
                    FakeVideoLinkResolver(
                        publisher = testPublisherInfo(
                            key = publisherKey,
                            name = "视频 UP",
                            avatar = MediaRef("https://example.com/video-avatar.png", MediaKind.AVATAR),
                            banner = null,
                        )
                    )
                )
            },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}", video = "{draw}", live = "{draw}", user = "{draw}", link = "{draw}")),
                )
            },
            publisherLookupResolver = { lookup },
            previewRenderer = LinkPreviewRenderer { preview ->
                renderedPreview = preview
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(0, lookup.fetchPublisherInfoCalls)
        assertEquals("https://example.com/local-banner.png", renderedPreview?.publisher?.banner?.uri)
    }

    @Test
    fun `preview publisher should use remote lookup when local info is missing`() = runBlocking {
        initDb("preview-publisher-remote-banner")
        val publisherKey = testPublisherKey(platformId = "bilibili", externalId = "42")
        val lookup = FakePublisherLookupPlugin(
            testPublisherInfo(
                key = publisherKey,
                name = "远程 UP",
                avatar = MediaRef("https://example.com/remote-avatar.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/remote-banner.png", MediaKind.COVER),
            )
        )
        var renderedPreview: LinkPreview? = null
        val service = linkService(
            resolversProvider = {
                listOf(
                    FakeVideoLinkResolver(
                        publisher = testPublisherInfo(
                            key = publisherKey,
                            name = "视频 UP",
                            avatar = MediaRef("https://example.com/video-avatar.png", MediaKind.AVATAR),
                            banner = null,
                        )
                    )
                )
            },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}", video = "{draw}", live = "{draw}", user = "{draw}", link = "{draw}")),
                )
            },
            publisherLookupResolver = { lookup },
            previewRenderer = LinkPreviewRenderer { preview ->
                renderedPreview = preview
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(1, lookup.fetchPublisherInfoCalls)
        assertEquals("https://example.com/remote-banner.png", renderedPreview?.publisher?.banner?.uri)
        assertNull(PublisherRepository.findByKey(publisherKey))
    }

    @Test
    fun `user preview should use enriched publisher banner as cover`() = runBlocking {
        initDb("preview-user-cover")
        val publisherKey = testPublisherKey(platformId = "bilibili", externalId = "42")
        val lookup = FakePublisherLookupPlugin(
            testPublisherInfo(
                key = publisherKey,
                name = "远程 UP",
                avatar = MediaRef("https://example.com/remote-avatar.png", MediaKind.AVATAR),
                banner = MediaRef("https://example.com/remote-banner.png", MediaKind.COVER),
            )
        )
        val service = linkService(
            resolversProvider = {
                listOf(
                    FakeUserLinkResolver(
                        publisher = testPublisherInfo(
                            key = publisherKey,
                            name = "用户 UP",
                            avatar = MediaRef("https://example.com/user-avatar.png", MediaKind.AVATAR),
                            banner = null,
                        )
                    )
                )
            },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{cover}", video = "{cover}", live = "{cover}", user = "{cover}", link = "{cover}")),
                )
            },
            publisherLookupResolver = { lookup },
        )

        val result = service.parseAndDispatch(
            text = "https://space.bilibili.com/42",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(1, lookup.fetchPublisherInfoCalls)
        val delivery = MessageDeliveryRepository.findRecent(limit = 1).single()
        val message = MessageDeliveryRepository.findMessage(delivery.messageId)!!
        val cover = message.batches.single().content.single() as MessageContent.Image
        assertEquals("https://example.com/remote-banner.png", cover.image.uri)
    }

    @Test
    fun `auto parser should require bot mention and recall one progress prompt`() = runBlocking {
        initDb("auto-mention-progress")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val messenger = RecordingProgressMessenger()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.MENTION_ONLY,
                        progressReply = LinkParseProgressReplyConfig(),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            progressMessenger = messenger,
        )

        listener.onMessage(incomingTextEvent("https://t.bilibili.com/1", botAccountId = "42"))
        assertEquals(0, resolver.resolveCalls)

        listener.onMessage(
            incomingTextEvent(
                "@42 https://t.bilibili.com/1",
                botAccountId = "42",
                mentionedAccountIds = setOf("42"),
            )
        )
        val request = withTimeout(3_000) { sourceUpdates.receive() }

        assertEquals("1", request.update.key.externalId)
        assertEquals(1, resolver.resolveCalls)
        assertEquals(listOf("链接解析中，请稍候..."), messenger.sentTexts)
        assertEquals(listOf("progress-1"), messenger.recalledIds)
    }

    @Test
    fun `auto parser should process structured link urls without plain text`() = runBlocking {
        initDb("auto-structured-link")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                        progressReply = LinkParseProgressReplyConfig(text = ""),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
        )

        listener.onMessage(
            incomingTextEvent(
                rawText = "",
                linkUrls = listOf("https://t.bilibili.com/1"),
            ),
        )

        assertEquals("1", withTimeout(3_000) { sourceUpdates.receive() }.update.key.externalId)
        assertEquals(1, resolver.resolveCalls)
    }

    @Test
    fun `auto parser should send progress before slow link detection completes`() = runBlocking {
        initDb("auto-progress-before-parse")
        val resolver = BlockingLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val messenger = RecordingProgressMessenger()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                        progressReply = LinkParseProgressReplyConfig(),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            progressMessenger = messenger,
        )

        val job = async {
            listener.onMessage(incomingTextEvent("https://slow.example/1"))
        }
        withTimeout(3_000) { resolver.parseStarted.await() }

        assertEquals(1, messenger.sentTexts.size)
        assertEquals(0, resolver.resolveCalls)

        resolver.continueParsing.complete(Unit)
        val request = withTimeout(3_000) { sourceUpdates.receive() }
        job.await()

        assertEquals("1", request.update.key.externalId)
        assertEquals(1, resolver.resolveCalls)
        assertEquals(listOf("progress-1"), messenger.recalledIds)
    }

    @Test
    fun `auto parser should not send progress when progress text is blank`() = runBlocking {
        initDb("auto-progress-blank-text")
        val resolver = BlockingLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val messenger = RecordingProgressMessenger()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                        progressReply = LinkParseProgressReplyConfig(text = ""),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            progressMessenger = messenger,
        )

        val job = async {
            listener.onMessage(incomingTextEvent("https://slow.example/1"))
        }
        withTimeout(3_000) { resolver.parseStarted.await() }

        assertEquals(emptyList(), messenger.sentTexts)

        resolver.continueParsing.complete(Unit)
        val request = withTimeout(3_000) { sourceUpdates.receive() }
        job.await()

        assertEquals("1", request.update.key.externalId)
        assertEquals(1, resolver.resolveCalls)
        assertEquals(emptyList(), messenger.recalledIds)
    }

    @Test
    fun `auto parser should not send progress for unsupported urls`() = runBlocking {
        initDb("auto-progress-unsupported")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val messenger = RecordingProgressMessenger()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                        progressReply = LinkParseProgressReplyConfig(),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            progressMessenger = messenger,
        )

        listener.onMessage(incomingTextEvent("https://example.com/not-supported", hasSupportedLinks = false))

        assertEquals(emptyList(), messenger.sentTexts)
        assertEquals(0, resolver.parseCalls)
        assertEquals(0, resolver.resolveCalls)
    }

    @Test
    fun `auto parser should not reply failure for plain text without links`() = runBlocking {
        initDb("auto-failure-reply-plain-text")
        val eventBus = EventBus()
        val reply = CompletableDeferred<CommandResultEvent>()
        eventBus.subscribe(
            object : Listener<CommandResultEvent> {
                override suspend fun onMessage(event: CommandResultEvent) {
                    reply.complete(event)
                }
            },
        )
        val resolver = FakeLinkResolver()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
            ),
            eventBus = eventBus,
        )

        listener.onMessage(incomingTextEvent("今天也正常聊天", hasSupportedLinks = false))

        assertNull(withTimeoutOrNull(300) { reply.await() })
        assertEquals(0, resolver.parseCalls)
        assertEquals(0, resolver.resolveCalls)
    }

    @Test
    fun `auto parser should not reply failure for unsupported url`() = runBlocking {
        initDb("auto-failure-no-reply-unsupported-url")
        val eventBus = EventBus()
        val reply = CompletableDeferred<CommandResultEvent>()
        eventBus.subscribe(
            object : Listener<CommandResultEvent> {
                override suspend fun onMessage(event: CommandResultEvent) {
                    reply.complete(event)
                }
            },
        )
        val resolver = FakeLinkResolver()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
            ),
            eventBus = eventBus,
        )

        listener.onMessage(incomingTextEvent("https://example.com/not-supported", hasSupportedLinks = false))

        assertNull(withTimeoutOrNull(300) { reply.await() })
        assertEquals(0, resolver.parseCalls)
        assertEquals(0, resolver.resolveCalls)
    }

    @Test
    fun `auto parser should reply when supported link resolution fails`() = runBlocking {
        initDb("auto-resolution-failure")
        val eventBus = EventBus()
        val reply = CompletableDeferred<CommandResultEvent>()
        eventBus.subscribe(
            object : Listener<CommandResultEvent> {
                override suspend fun onMessage(event: CommandResultEvent) {
                    reply.complete(event)
                }
            },
        )
        val messenger = RecordingProgressMessenger()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                        progressReply = LinkParseProgressReplyConfig(),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(FailedVideoResolver()) },
            ),
            eventBus = eventBus,
            progressMessenger = messenger,
        )

        listener.onMessage(incomingTextEvent("https://fail.example/video/BV1PnV46DEP"))
        val result = withTimeout(3_000) { reply.await() }

        assertEquals(CommandStatus.FAILED, result.status)
        assertTrue(renderMessage(result).contains("CODE: -400; MESSAGE: 请求错误"))
        assertEquals(listOf("progress-1"), messenger.recalledIds)
    }

    @Test
    fun `auto parser should enforce per-plugin trigger modes on same target`() = runBlocking {
        initDb("auto-per-plugin-trigger-modes")
        val target = TargetAddress.of("onebot", TargetKind.GROUP, "100")
        LinkParseTargetConfigRepository.replacePlatformTriggerModes(
            address = target,
            platformTriggerModes = mapOf(
                "bilibili" to LinkParseTriggerMode.ALWAYS,
                "heibox" to LinkParseTriggerMode.MENTION_ONLY,
            ),
            updatedBy = "test",
        )
        val bilibiliResolver = FakeLinkResolver()
        val heiboxResolver = FakePlatformLinkResolver(
            platform = "heibox",
            urlPrefix = "https://api.xiaoheihe.cn/link/",
        )
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val messenger = RecordingProgressMessenger()
        val eventBus = EventBus()
        val replies = mutableListOf<CommandResultEvent>()
        eventBus.subscribe(
            object : Listener<CommandResultEvent> {
                override suspend fun onMessage(event: CommandResultEvent) {
                    replies += event
                }
            },
        )
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.DISABLED,
                        maxLinksPerMessage = 1,
                        autoDedupeTtlSeconds = 60.0,
                        progressReply = LinkParseProgressReplyConfig(),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(heiboxResolver, bilibiliResolver) },
                snapshotRecorder = { source, update ->
                    sourceUpdates.publish(
                        SourceUpdatePublishRequest(
                            source,
                            update,
                            deliveryTag = LINK_PARSE_EVENT_LABEL,
                            deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW,
                            publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY,
                        ),
                    )
                },
            ),
            eventBus = eventBus,
            progressMessenger = messenger,
        )

        listener.onMessage(incomingTextEvent("https://api.xiaoheihe.cn/link/10", botAccountId = "42"))
        assertEquals(0, heiboxResolver.parseCalls)
        assertEquals(0, heiboxResolver.resolveCalls)
        assertEquals(emptyList(), messenger.sentTexts)
        assertEquals(emptyList(), replies)

        listener.onMessage(incomingTextEvent("https://t.bilibili.com/11", botAccountId = "42"))
        assertEquals("11", withTimeout(3_000) { sourceUpdates.receive() }.update.key.externalId)
        assertEquals(1, bilibiliResolver.resolveCalls)
        assertEquals(1, messenger.sentTexts.size)

        listener.onMessage(
            incomingTextEvent(
                "https://api.xiaoheihe.cn/link/20 https://t.bilibili.com/21",
                botAccountId = "42",
            ),
        )
        assertEquals("21", withTimeout(3_000) { sourceUpdates.receive() }.update.key.externalId)
        assertEquals(0, heiboxResolver.parseCalls)
        assertEquals(2, bilibiliResolver.resolveCalls)

        repeat(2) {
            listener.onMessage(
                incomingTextEvent(
                    "@42 https://api.xiaoheihe.cn/link/30",
                    botAccountId = "42",
                    mentionedAccountIds = setOf("42"),
                ),
            )
            assertEquals("30", withTimeout(3_000) { sourceUpdates.receive() }.update.key.externalId)
        }
        assertEquals(2, heiboxResolver.resolveCalls)

        LinkParseTargetConfigRepository.upsertPlatformTriggerMode(
            address = target,
            resolverPlatformId = "bilibili",
            triggerMode = LinkParseTriggerMode.DISABLED,
            updatedBy = "test",
        )
        listener.onMessage(
            incomingTextEvent(
                "@42 https://t.bilibili.com/40",
                botAccountId = "42",
                mentionedAccountIds = setOf("42"),
            ),
        )
        assertEquals(2, bilibiliResolver.resolveCalls)
        assertEquals(emptyList(), replies)
    }

    @Test
    fun `auto parser should only run on primary bot by default`() = runBlocking {
        initDb("auto-primary-bot")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            incomingBotAccountSelector = IncomingBotAccountSelector(primaryBotAccountResolver = { "42" }),
        )

        listener.onMessage(incomingTextEvent("https://t.bilibili.com/1", botAccountId = "24"))
        assertEquals(0, resolver.resolveCalls)

        listener.onMessage(incomingTextEvent("https://t.bilibili.com/1", botAccountId = "42"))
        val request = withTimeout(3_000) { sourceUpdates.receive() }

        assertEquals("1", request.update.key.externalId)
        assertEquals(1, resolver.resolveCalls)
    }

    @Test
    fun `auto parser should run on mentioned non-primary bot`() = runBlocking {
        initDb("auto-mentioned-non-primary-bot")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            incomingBotAccountSelector = IncomingBotAccountSelector(primaryBotAccountResolver = { "42" }),
        )

        listener.onMessage(
            incomingTextEvent(
                "@24 https://t.bilibili.com/2",
                botAccountId = "24",
                mentionedAccountIds = setOf("24"),
            )
        )
        val request = withTimeout(3_000) { sourceUpdates.receive() }

        assertEquals("2", request.update.key.externalId)
        assertEquals(1, resolver.resolveCalls)
    }

    @Test
    fun `auto parser should ignore current bot messages`() = runBlocking {
        initDb("auto-ignore-current-bot")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            incomingBotAccountSelector = IncomingBotAccountSelector(primaryBotAccountResolver = { "42" }),
        )

        listener.onMessage(
            incomingTextEvent(
                "动态推送 https://t.bilibili.com/1",
                senderId = "42",
                botAccountId = "42",
            ),
        )

        assertEquals(0, resolver.resolveCalls)
        assertNull(withTimeoutOrNull(300) { sourceUpdates.receive() })
    }

    @Test
    fun `auto parser should ignore known bot messages from same target`() = runBlocking {
        initDb("auto-ignore-known-bot")
        val resolver = FakeLinkResolver()
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(resolver) },
                snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            ),
            incomingBotAccountSelector = IncomingBotAccountSelector(
                primaryBotAccountResolver = { "42" },
                knownBotAccountIdsResolver = { setOf("42", "24") },
            ),
        )

        listener.onMessage(
            incomingTextEvent(
                "另一个 Bot 发出的链接 https://t.bilibili.com/1",
                senderId = "24",
                botAccountId = "42",
            ),
        )

        assertEquals(0, resolver.resolveCalls)
        assertNull(withTimeoutOrNull(300) { sourceUpdates.receive() })
    }

    @Test
    fun `video preview should enqueue preview before downloading and video separately when enabled`() = runBlocking {
        initDb("video-download")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val resolver = FakeVideoLinkResolver()
        val messenger = RecordingProgressMessenger()
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
                title = "demo video",
                durationSeconds = 120,
            ),
            onRequest = {
                val deliveries = MessageDeliveryRepository.findRecent(limit = 10)
                assertEquals(1, deliveries.size)
                val previewMessage = MessageDeliveryRepository.findMessage(deliveries.single().messageId)!!
                assertEquals(1, previewMessage.batches.size)
                val content = previewMessage.batches.single().content
                assertTrue(content.any { it is MessageContent.Image })
                assertEquals(emptyList(), content.filterIsInstance<MessageContent.Text>())
                assertEquals(listOf("视频下载中，请稍候..."), messenger.sentTexts)
            },
        )
        val service = linkService(
            resolversProvider = { listOf(resolver) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}\\r{video}", video = "{draw}\\r{video}", live = "{draw}\\r{video}", user = "{draw}\\r{video}", link = "{draw}\\r{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxDurationSeconds = 300,
                            maxFileMegabytes = 1.0,
                            cacheRoot = cacheRoot.toString(),
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
            progressMessenger = messenger,
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
            inReplyTo = "trace",
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(2, result.forwarded.single().deliveryCount)
        assertEquals("BV1xx411c7mD", downloader.requests.single().parsedLink.targetId)
        assertEquals(listOf("progress-1"), messenger.recalledIds)
        val messages = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
        assertEquals(2, messages.size)
        assertEquals(1, messages.count { message -> message.batches.single().content.any { it is MessageContent.Image } })
        val videoMessage = messages.single { message -> message.batches.single().content.any { it is MessageContent.Video } }
        val video = videoMessage.batches.single().content.single() as MessageContent.Video
        assertEquals(videoFile.toString(), video.video.uri)
        assertEquals(MediaKind.VIDEO, video.video.kind)
    }

    @Test
    fun `video preview resolved from dynamic link should download video`() = runBlocking {
        initDb("video-download-from-dynamic")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
                durationSeconds = 120,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver(linkKind = LinkKinds.DYNAMIC)) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{video}", video = "{video}", live = "{video}", user = "{video}", link = "{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(cacheRoot = cacheRoot.toString()),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(LinkKinds.DYNAMIC, downloader.requests.single().parsedLink.kind)
        assertTrue(
            MessageDeliveryRepository.findRecent(limit = 5)
                .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
                .any { message -> message.batches.single().content.any { it is MessageContent.Video } },
        )
    }

    @Test
    fun `dynamic attached video should download and send video after card`() = runBlocking {
        initDb("dynamic-attached-video")
        val cacheRoot = createTempDirectory("dynamic-bot-attached-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
                title = "demo video",
                durationSeconds = 120,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{video}", video = "{video}", live = "{video}", user = "{video}", link = "{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(cacheRoot = cacheRoot.toString()),
                    ),
                )
            },
            snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            videoDownloadersProvider = { listOf(downloader) },
        )

        val result = service.parseAndDispatch(
            text = "https://t.bilibili.com/123456",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals("123456", sourceUpdates.receive().update.key.externalId)
        assertEquals("123456", downloader.requests.single().parsedLink.targetId)

        val messages = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { message -> MessageDeliveryRepository.findMessage(message.messageId) }
        val videoMessage = messages.single { message -> message.batches.single().content.any { it is MessageContent.Video } }
        val video = videoMessage.batches.single().content.single() as MessageContent.Video
        assertEquals(videoFile.toString(), video.video.uri)
        assertTrue(
            messages.any { message ->
                message.batches.single().content.any { content ->
                    content is MessageContent.Text && content.fallbackText.contains("视频下载中")
                }
            },
        )
    }

    @Test
    fun `dynamic attached video should not download without video placeholder`() = runBlocking {
        initDb("dynamic-attached-video-no-placeholder")
        val sourceUpdates = RecordingSourceUpdatePublisher()
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef("https://example.com/video.mp4", MediaKind.VIDEO),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver()) },
            snapshotRecorder = { source, update -> sourceUpdates.publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            videoDownloadersProvider = { listOf(downloader) },
        )

        service.parseAndDispatch(
            text = "https://t.bilibili.com/223344",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals("223344", sourceUpdates.receive().update.key.externalId)
        assertTrue(downloader.requests.isEmpty())
    }

    @Test
    fun `dynamic attached video with unknown duration downloads when duration limit disabled`() = runBlocking {
        initDb("dynamic-attached-video-unknown-duration")
        val cacheRoot = createTempDirectory("dynamic-bot-attached-video-unknown")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver(durationSeconds = null)) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{video}", video = "{video}", live = "{video}", user = "{video}", link = "{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            cacheRoot = cacheRoot.toString(),
                            maxDurationSeconds = 0,
                        ),
                    ),
                )
            },
            snapshotRecorder = { source, update -> RecordingSourceUpdatePublisher().publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            videoDownloadersProvider = { listOf(downloader) },
        )

        service.parseAndDispatch(
            text = "https://t.bilibili.com/334455",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, downloader.requests.size)
    }

    @Test
    fun `dynamic attached video with unknown duration is rejected when duration limit enabled`() = runBlocking {
        initDb("dynamic-attached-video-duration-limit")
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef("https://example.com/video.mp4", MediaKind.VIDEO),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver(durationSeconds = null)) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{video}", video = "{video}", live = "{video}", user = "{video}", link = "{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(maxDurationSeconds = 300),
                    ),
                )
            },
            snapshotRecorder = { source, update -> RecordingSourceUpdatePublisher().publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            videoDownloadersProvider = { listOf(downloader) },
        )

        service.parseAndDispatch(
            text = "https://t.bilibili.com/445566",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertTrue(downloader.requests.isEmpty())
        val texts = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { message -> MessageDeliveryRepository.findMessage(message.messageId) }
            .mapNotNull { message -> message.batches.single().content.singleOrNull() as? MessageContent.Text }
            .map { text -> text.fallbackText }
        assertTrue(texts.any { it.contains("时长未知") })
    }

    @Test
    fun `dynamic video failure keeps useful unsent content and sends failure prompt`() = runBlocking {
        initDb("dynamic-attached-video-failure")
        val cacheRoot = createTempDirectory("dynamic-bot-attached-video-failure")
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef("https://example.com/video.mp4", MediaKind.VIDEO),
                fileSizeBytes = 4,
            ),
            onRequest = { error("boom") },
        )
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{video}（{name}）")),
                    linkParsing = LinkParsingConfig(
                        // 让"无视频回退"可辨识：回退会渲染出「（demo video）」

                        videoDownload = LinkVideoDownloadConfig(cacheRoot = cacheRoot.toString()),
                    ),
                )
            },
            snapshotRecorder = { source, update -> RecordingSourceUpdatePublisher().publish(SourceUpdatePublishRequest(source, update, deliveryTag = LINK_PARSE_EVENT_LABEL, deliveryMode = top.colter.dynamic.core.event.SourceUpdateDeliveryMode.LINK_PREVIEW, publisherPersistenceMode = PublisherPersistenceMode.READ_ONLY)) },
            videoDownloadersProvider = { listOf(downloader) },
        )

        service.parseAndDispatch(
            text = "https://t.bilibili.com/556677",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, downloader.requests.size)
        val messages = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { message -> MessageDeliveryRepository.findMessage(message.messageId) }
        // 下载失败只移除视频字段，保留尚未发送的正文，不重复生成动态卡片。
        assertEquals(3, messages.size)
        assertTrue(messages.none { message -> message.batches.single().content.any { it is MessageContent.Video } })
        val texts = messages
            .mapNotNull { message -> message.batches.singleOrNull()?.content?.singleOrNull() as? MessageContent.Text }
            .map { text -> text.fallbackText }
        assertTrue(texts.any { it.contains("视频下载中") })
        assertTrue(texts.any { it.contains("视频下载或推送未完成") && it.contains("下载失败，请稍后重试") })
        assertTrue(texts.none { it.contains("boom") })
        assertTrue(texts.any { it.startsWith("（") && it.endsWith("）") })
    }

    @Test
    fun `video preview stats placeholder should render metrics`() = runBlocking {
        initDb("video-preview-stats")
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{stats}", video = "{stats}", live = "{stats}", user = "{stats}", link = "{stats}")),
                )
            },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        val delivery = MessageDeliveryRepository.findRecent(limit = 1).single()
        val message = MessageDeliveryRepository.findMessage(delivery.messageId)!!
        val text = message.batches.single().content.single() as MessageContent.Text
        assertEquals("12.3万播放 / 234弹幕 / 56点赞 / 9投币 / 8收藏 / 7评论 / 10转发", text.fallbackText)
    }

    @Test
    fun `missing preview fields are removed while unknown fields remain visible`() = runBlocking {
        initDb("live-preview-missing-placeholders")
        val service = linkService(
            resolversProvider = { listOf(FakeLiveLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "标题：{title} 大小：{size}\\n未知：{not_exists}\\n{stats}\\r{video}", video = "标题：{title} 大小：{size}\\n未知：{not_exists}\\n{stats}\\r{video}", live = "标题：{title} 大小：{size}\\n未知：{not_exists}\\n{stats}\\r{video}", user = "标题：{title} 大小：{size}\\n未知：{not_exists}\\n{stats}\\r{video}", link = "标题：{title} 大小：{size}\\n未知：{not_exists}\\n{stats}\\r{video}")),
                )
            },
            previewRenderer = LinkPreviewRenderer {
                error("缺失占位符清理不应触发绘图")
            },
        )

        val result = service.parseAndDispatch(
            text = "https://live.bilibili.com/14375476",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        val message = MessageDeliveryRepository.findRecent(limit = 1)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
            .single()
        val text = message.batches.single().content.single() as MessageContent.Text
        assertEquals("标题：demo live\n未知：{not_exists}\n42在线", text.fallbackText)
        assertTrue(text.fallbackText.startsWith("标题：demo live"))
        assertTrue(text.fallbackText.contains("{not_exists}"))
        assertFalse(text.fallbackText.contains("大小"))
        assertTrue(text.fallbackText.contains("未知"))
    }

    @Test
    fun `preview template diagnostics should report skipped video fields`() = runBlocking {
        initDb("video-preview-diagnostics")
        val renderer = LinkPreviewTemplateRenderer(
            LinkPreviewRenderer {
                error("preview-only rendering should not request draw here")
            },
        )
        val result = renderer.renderPreviewResult(
            "{title}\\n{size}\\n{stats}\\r{video}",
            LinkPreview(
                platformId = PlatformId.of("bilibili"),
                kind = LinkKinds.VIDEO,
                id = "BV1xx411c7mD",
                url = "https://www.bilibili.com/video/BV1xx411c7mD",
                title = "demo video",
                description = "demo description",
                metrics = listOf(DynamicMetric("play", display = "12.3万")),
            ),
        )

        assertEquals("demo video\n12.3万播放", result.batches.single().content.single().fallbackText)
        assertTrue(result.diagnostics.missingPlaceholders.contains("size"))
        assertTrue(result.diagnostics.missingPlaceholders.contains("video"))
        assertTrue(result.diagnostics.previewSkippedVideoPlaceholders)
        assertTrue(result.diagnostics.clearedFragments >= 1)
    }

    @Test
    fun `video download should not limit file size when max megabytes is zero`() = runBlocking {
        initDb("video-download-unlimited-size")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 512L * 1024L * 1024L,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}\\r{video}", video = "{draw}\\r{video}", live = "{draw}\\r{video}", user = "{draw}\\r{video}", link = "{draw}\\r{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxFileMegabytes = 0.0,
                            cacheRoot = cacheRoot.toString(),
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(0, downloader.requests.single().maxBytes)
        val messages = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
        assertTrue(messages.any { message -> message.batches.single().content.any { it is MessageContent.Video } })
    }

    @Test
    fun `video download should continue in background when scope is configured`() = runBlocking {
        initDb("video-download-background")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val downloadStarted = CompletableDeferred<Unit>()
        val releaseDownload = CompletableDeferred<Unit>()
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
            onRequest = {
                downloadStarted.complete(Unit)
                releaseDownload.await()
            },
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}\\r{video}", video = "{draw}\\r{video}", live = "{draw}\\r{video}", user = "{draw}\\r{video}", link = "{draw}\\r{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxFileMegabytes = 1.0,
                            cacheRoot = cacheRoot.toString(),
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
            progressMessenger = RecordingProgressMessenger(),
            backgroundScope = this,
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
            inReplyTo = "trace",
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(1, result.forwarded.single().deliveryCount)
        withTimeout(3_000) { downloadStarted.await() }
        assertEquals(1, MessageDeliveryRepository.findRecent(limit = 10).size)

        releaseDownload.complete(Unit)
        withTimeout(3_000) {
            while (MessageDeliveryRepository.findRecent(limit = 10).size < 2) {
                delay(10)
            }
        }
    }

    @Test
    fun `same video link should not run duplicate downloads concurrently`() = runBlocking {
        initDb("video-download-same-link")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        val firstDownloadStarted = CompletableDeferred<Unit>()
        val releaseFirstDownload = CompletableDeferred<Unit>()
        val requestCount = AtomicInteger()
        val activeDownloads = AtomicInteger()
        val maxActiveDownloads = AtomicInteger()
        var secondRequestSawCachedFile = false
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
            onRequest = {
                val active = activeDownloads.incrementAndGet()
                maxActiveDownloads.updateAndGet { current -> maxOf(current, active) }
                try {
                    when (requestCount.incrementAndGet()) {
                        1 -> {
                            firstDownloadStarted.complete(Unit)
                            releaseFirstDownload.await()
                            videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
                        }
                        2 -> {
                            secondRequestSawCachedFile = videoFile.toFile().isFile
                        }
                    }
                } finally {
                    activeDownloads.decrementAndGet()
                }
            },
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}\\r{video}", video = "{draw}\\r{video}", live = "{draw}\\r{video}", user = "{draw}\\r{video}", link = "{draw}\\r{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxConcurrentDownloads = 2,
                            maxFileMegabytes = 1.0,
                            cacheRoot = cacheRoot.toString(),
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
        )

        val first = async {
            service.parseAndDispatch(
                text = "https://www.bilibili.com/video/BV1xx411c7mD",
                context = commandEvent("", targetExternalId = "100").context,
                maxLinks = 1,
            )
        }
        val second = async {
            service.parseAndDispatch(
                text = "https://www.bilibili.com/video/BV1xx411c7mD",
                context = commandEvent("", targetExternalId = "200").context,
                maxLinks = 1,
            )
        }

        withTimeout(3_000) { firstDownloadStarted.await() }
        delay(100)
        assertEquals(1, requestCount.get())

        releaseFirstDownload.complete(Unit)
        first.await()
        second.await()

        assertEquals(2, requestCount.get())
        assertEquals(1, maxActiveDownloads.get())
        assertTrue(secondRequestSawCachedFile)
    }

    @Test
    fun `link preview should use configured text template without drawing`() = runBlocking {
        initDb("preview-template-text")
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "【{kind}】{title}\\n{name}@{uid}\\n{content}\\n{link}", video = "【{kind}】{title}\\n{name}@{uid}\\n{content}\\n{link}", live = "【{kind}】{title}\\n{name}@{uid}\\n{content}\\n{link}", user = "【{kind}】{title}\\n{name}@{uid}\\n{content}\\n{link}", link = "【{kind}】{title}\\n{name}@{uid}\\n{content}\\n{link}")),
                )
            },
            previewRenderer = LinkPreviewRenderer {
                error("纯文本链接解析模板不应触发绘图")
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        val delivery = MessageDeliveryRepository.findRecent(limit = 1).single()
        val message = MessageDeliveryRepository.findMessage(delivery.messageId)!!
        val text = message.batches.single().content.single() as MessageContent.Text
        assertEquals(
            "【视频】demo video\nbilibili@BV1xx411c7mD\ndemo description\nhttps://www.bilibili.com/video/BV1xx411c7mD",
            text.fallbackText,
        )
    }

    @Test
    fun `video link template without video placeholder should not download video`() = runBlocking {
        initDb("video-download-template-without-video")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef("video.mp4", MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{title}\\n{link}", video = "{title}\\n{link}", live = "{title}\\n{link}", user = "{title}\\n{link}", link = "{title}\\n{link}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxFileMegabytes = 1.0,
                            cacheRoot = cacheRoot.toString(),
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                error("纯文本链接解析模板不应触发绘图")
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(emptyList(), downloader.requests)
        val delivery = MessageDeliveryRepository.findRecent(limit = 1).single()
        val message = MessageDeliveryRepository.findMessage(delivery.messageId)!!
        val text = message.batches.single().content.single() as MessageContent.Text
        assertEquals("demo video\nhttps://www.bilibili.com/video/BV1xx411c7mD", text.fallbackText)
    }

    @Test
    fun `video placeholder inside forward should wait for download and send video in merged forward`() = runBlocking {
        initDb("video-download-forward-sync")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val downloadStarted = CompletableDeferred<Unit>()
        val releaseDownload = CompletableDeferred<Unit>()
        val messenger = RecordingProgressMessenger()
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
            onRequest = {
                downloadStarted.complete(Unit)
                releaseDownload.await()
            },
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{>>}{draw}\\r{video}{<<}", video = "{>>}{draw}\\r{video}{<<}", live = "{>>}{draw}\\r{video}{<<}", user = "{>>}{draw}\\r{video}{<<}", link = "{>>}{draw}\\r{video}{<<}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxFileMegabytes = 1.0,
                            cacheRoot = cacheRoot.toString(),
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
            progressMessenger = messenger,
            backgroundScope = this,
        )

        val resultJob = async {
            service.parseAndDispatch(
                text = "https://www.bilibili.com/video/BV1xx411c7mD",
                context = commandEvent("").context,
                maxLinks = 1,
                inReplyTo = "trace",
            )
        }

        withTimeout(3_000) { downloadStarted.await() }
        assertFalse(resultJob.isCompleted)
        assertEquals(emptyList(), MessageDeliveryRepository.findRecent(limit = 10))
        assertEquals(listOf("视频下载中，请稍候..."), messenger.sentTexts)

        releaseDownload.complete(Unit)
        val result = withTimeout(3_000) { resultJob.await() }

        assertEquals(1, result.forwarded.size)
        assertEquals(1, result.forwarded.single().deliveryCount)
        assertEquals(listOf("progress-1"), messenger.recalledIds)
        val message = MessageDeliveryRepository.findRecent(limit = 1)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
            .single()
        val forward = message.batches.single().content.single() as MessageContent.Forward
        assertEquals(2, forward.nodes.size)
        assertTrue(forward.nodes[0].batches.single().content.any { it is MessageContent.Image })
        assertTrue(forward.nodes[1].batches.single().content.any { it is MessageContent.Video })
    }

    @Test
    fun `video placeholder inside forward should keep non-video nodes when duration exceeds limit`() = runBlocking {
        initDb("video-download-forward-skip-duration")
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef("video.mp4", MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", video = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", live = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", user = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", link = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxDurationSeconds = 60,
                            maxFileMegabytes = 1.0,
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(2, result.forwarded.single().deliveryCount)
        assertEquals(emptyList(), downloader.requests)
        val messages = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
        assertEquals(2, messages.size)
        val forward = messages
            .flatMap { message -> message.batches.single().content }
            .filterIsInstance<MessageContent.Forward>()
            .single()
        assertEquals(2, forward.nodes.size)
        val firstNodeText = forward.nodes[0].batches.single().content.single() as MessageContent.Text
        assertEquals("demo video\ndemo description", firstNodeText.fallbackText)
        assertTrue(forward.nodes[1].batches.single().content.single() is MessageContent.Image)
        assertFalse(forward.nodes.any { node ->
            node.batches.any { batch -> batch.content.any { it is MessageContent.Video } }
        })
        val feedback = messages
            .flatMap { message -> message.batches.single().content }
            .filterIsInstance<MessageContent.Text>()
            .single { it.fallbackText.contains("视频下载或推送未完成") }
        assertTrue(feedback.fallbackText.contains("视频时长 2m 超过限制 1m"))
    }

    @Test
    fun `video preview should send skipped download hint separately when duration exceeds limit`() = runBlocking {
        initDb("video-download-skip-duration")
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef("video.mp4", MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}\\r{video}", video = "{draw}\\r{video}", live = "{draw}\\r{video}", user = "{draw}\\r{video}", link = "{draw}\\r{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxDurationSeconds = 60,
                            maxFileMegabytes = 1.0,
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
        )

        val result = service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(1, result.forwarded.size)
        assertEquals(2, result.forwarded.single().deliveryCount)
        assertEquals(emptyList(), downloader.requests)
        val messages = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
        assertEquals(2, messages.size)
        val previewMessage = messages.single { message -> message.batches.single().content.any { it is MessageContent.Image } }
        val content = previewMessage.batches.single().content
        val image = content.filterIsInstance<MessageContent.Image>().single()
        assertEquals("", image.fallbackText)
        assertEquals(emptyList(), content.filterIsInstance<MessageContent.Text>())
        val feedback = messages.single { message -> message.batches.single().content.any { it is MessageContent.Text } }
        val text = feedback.batches.single().content.single() as MessageContent.Text
        assertTrue(text.fallbackText.contains("视频下载或推送未完成"))
        assertTrue(text.fallbackText.contains("视频时长 2m 超过限制 1m"))
    }

    @Test
    fun `live link with video only template should fallback to preview text`() = runBlocking {
        initDb("live-video-only-template")
        val service = linkService(
            resolversProvider = { listOf(FakeLiveLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", video = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", live = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", user = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}", link = "{>>}{title}\\n{content}\\r{cover}\\r{video}{<<}")),
                )
            },
            previewRenderer = LinkPreviewRenderer {
                error("纯视频占位符直播模板不应触发绘图")
            },
        )

        val result = service.parseAndDispatch(
            text = "https://live.bilibili.com/14375476",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(emptyList(), result.failures)
        assertEquals(1, result.forwarded.size)
        assertEquals(1, result.forwarded.single().deliveryCount)
        val message = MessageDeliveryRepository.findRecent(limit = 1)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
            .single()
        val forward = message.batches.single().content.single() as MessageContent.Forward
        assertEquals(2, forward.nodes.size)
        val firstNodeText = forward.nodes[0].batches.single().content.single() as MessageContent.Text
        assertEquals("demo live\ndemo live description", firstNodeText.fallbackText)
        assertTrue(forward.nodes[1].batches.single().content.single() is MessageContent.Image)
    }

    @Test
    fun `video download should resolve blank ffmpeg path from project root`() = runBlocking {
        initDb("video-download-ffmpeg")
        val cacheRoot = createTempDirectory("dynamic-bot-link-video-cache")
        val projectRoot = createTempDirectory("dynamic-bot-project-root")
        val ffmpegName = if (System.getProperty("os.name").contains("windows", ignoreCase = true)) {
            "ffmpeg.exe"
        } else {
            "ffmpeg"
        }
        val ffmpeg = projectRoot.resolve("ffmpeg").resolve("bin").resolve(ffmpegName)
        ffmpeg.parent.createDirectories()
        ffmpeg.writeBytes(byteArrayOf(1))
        val videoFile = cacheRoot.resolve("video.mp4")
        videoFile.writeBytes(byteArrayOf(0, 0, 0, 1))
        val downloader = FakeVideoDownloader(
            result = LinkVideoDownloadResult(
                video = MediaRef(videoFile.toString(), MediaKind.VIDEO, mimeType = "video/mp4"),
                fileSizeBytes = 4,
            ),
        )
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(linkParsing = TemplateOverrides(dynamic = "{draw}\\r{video}", video = "{draw}\\r{video}", live = "{draw}\\r{video}", user = "{draw}\\r{video}", link = "{draw}\\r{video}")),
                    linkParsing = LinkParsingConfig(

                        videoDownload = LinkVideoDownloadConfig(
                            maxFileMegabytes = 1.0,
                            cacheRoot = cacheRoot.toString(),
                            ffmpegPath = "",
                        ),
                    ),
                )
            },
            videoDownloadersProvider = { listOf(downloader) },
            previewRenderer = LinkPreviewRenderer {
                MediaRef("https://example.com/preview.png", MediaKind.IMAGE)
            },
            projectRootProvider = { projectRoot.toFile() },
        )

        service.parseAndDispatch(
            text = "https://www.bilibili.com/video/BV1xx411c7mD",
            context = commandEvent("").context,
            maxLinks = 1,
        )

        assertEquals(ffmpeg.toFile().absolutePath, downloader.requests.single().ffmpegPath)
    }

    @Test
    fun `dynamic video uses one forward and preserves reply correlation`() = runBlocking {
        initDb("unified-dynamic-video")
        val downloader = FakeVideoDownloader(LinkVideoDownloadResult(MediaRef("video.mp4", MediaKind.VIDEO), 4))
        var draws = 0
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver()) },
            configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(
                dynamic = "{>>}{content}\\r{draw}\\r{video}\\r尾部{<<}",
            ))) },
            videoDownloadersProvider = { listOf(downloader) },
            dynamicDrawService = top.colter.dynamic.draw.DynamicDrawService { _, _ ->
                draws++
                MediaRef("draw.png", MediaKind.IMAGE)
            },
            progressMessenger = RecordingProgressMessenger(),
        )
        val result = service.parseAndDispatch("https://t.bilibili.com/12345", commandEvent("").context,
            inReplyTo = "platform-message", correlationId = "internal-trace")
        assertTrue(result.failures.isEmpty())
        val message = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }.single()
        val forward = message.batches.single().content.single() as MessageContent.Forward
        assertEquals(4, forward.nodes.size)
        assertEquals(1, draws)
        assertEquals(1, downloader.requests.size)
        assertNotNull(downloader.requests.single().resource)
        assertEquals("platform-message", message.replyToMessageId)
        assertEquals("internal-trace", message.correlationId)
        assertNotNull(message.sourceUpdateKey)
    }

    @Test
    fun `failed download preserves suffix order without repeating rendered prefix`() = runBlocking {
        initDb("unified-video-order")
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var draws = 0
        val downloader = FakeVideoDownloader(LinkVideoDownloadResult(MediaRef("video.mp4", MediaKind.VIDEO), 4), onRequest = {
            started.complete(Unit)
            release.await()
            error("资源暂不可用")
        })
        val service = linkService(
            resolversProvider = { listOf(FakeAttachedVideoLinkResolver()) },
            configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(
                dynamic = "前言{draw}\\r大小：{size}\\r{video}\\r尾部{draw}",
            ))) },
            videoDownloadersProvider = { listOf(downloader) },
            dynamicDrawService = top.colter.dynamic.draw.DynamicDrawService { _, _ ->
                draws++
                MediaRef("draw.png", MediaKind.IMAGE)
            },
            progressMessenger = RecordingProgressMessenger(),
        )
        val job = async { service.parseAndDispatch("https://t.bilibili.com/23456", commandEvent("").context, inReplyTo = "message") }
        withTimeout(3_000) { started.await() }
        val prefix = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }.single()
        assertEquals("前言", prefix.batches.single().content.first().fallbackText)
        release.complete(Unit)
        assertTrue(withTimeout(3_000) { job.await() }.failures.isEmpty())
        val messages = MessageDeliveryRepository.findRecent(limit = 10).mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }
        assertEquals(2, messages.size)
        assertEquals(1, messages.count { it.batches.first().content.first().fallbackText == "前言" })
        assertEquals(1, messages.count { it.batches.first().content.first().fallbackText == "尾部" })
        assertEquals(1, draws)
    }

    @Test
    fun `uncertain drawing receipt still sends video and suffix without replay`() = runBlocking {
        initDb("unknown-prefix-video")
        val requests = mutableListOf<MessageSendRequest>()
        val downloader = FakeVideoDownloader(LinkVideoDownloadResult(MediaRef("video.mp4", MediaKind.VIDEO), 4))
        val messenger = RecordingProgressMessenger()
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(
                video = "{draw}\\r{video}\\r尾部",
            ))) },
            videoDownloadersProvider = { listOf(downloader) },
            progressMessenger = messenger,
            sendNow = { request ->
                requests += request
                if (requests.size == 1) MessageSendResult.uncertain("missing receipt")
                else MessageSendResult.sent("video-receipt")
            },
        )

        val result = service.parseAndDispatch("https://www.bilibili.com/video/BV1xx411c7mD", commandEvent("").context,
            inReplyTo = "platform-message", correlationId = "internal-trace")

        assertTrue(result.failures.isEmpty())
        assertEquals(2, result.forwarded.single().deliveryCount)
        assertEquals(1, downloader.requests.size)
        assertEquals(2, requests.size)
        assertTrue(requests[0].message.batches.single().content.single() is MessageContent.Image)
        val remaining = requests[1].message.batches.flatMap { it.content }
        assertTrue(remaining.first() is MessageContent.Video)
        assertEquals("尾部", remaining.last().fallbackText)
        assertTrue(remaining.none { it is MessageContent.Image })
        assertTrue(requests.all { it.message.replyToMessageId == "platform-message" && it.message.correlationId == "internal-trace" })
        assertEquals(listOf("视频下载中，请稍候..."), messenger.sentTexts)
        assertEquals(listOf("progress-1"), messenger.recalledIds)
        assertEquals(setOf(DeliveryStatus.SEND_UNKNOWN, DeliveryStatus.SENT),
            MessageDeliveryRepository.findRecent(limit = 10).map { it.status }.toSet())
    }

    @Test
    fun `uncertain prefix continues video in background`() = runBlocking {
        initDb("unknown-prefix-background")
        val videoSent = CompletableDeferred<Unit>()
        val requests = mutableListOf<MessageSendRequest>()
        val downloader = FakeVideoDownloader(LinkVideoDownloadResult(MediaRef("video.mp4", MediaKind.VIDEO), 4))
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(
                video = "{title}\\r{video}",
            ))) },
            videoDownloadersProvider = { listOf(downloader) },
            backgroundScope = this,
            progressMessenger = RecordingProgressMessenger(),
            sendNow = { request ->
                requests += request
                if (requests.size == 1) MessageSendResult.uncertain("missing receipt")
                else {
                    videoSent.complete(Unit)
                    MessageSendResult.sent("video-receipt")
                }
            },
        )

        val result = service.parseAndDispatch("https://www.bilibili.com/video/BV1xx411c7mD", commandEvent("").context,
            inReplyTo = "platform-message")
        assertTrue(result.failures.isEmpty())
        withTimeout(3_000) { videoSent.await() }
        assertEquals(1, downloader.requests.size)
        assertEquals(2, requests.size)
        assertTrue(requests.last().message.batches.single().content.single() is MessageContent.Video)
    }

    @Test
    fun `uncertain final receipt does not trigger fallback or replay`() = runBlocking {
        initDb("unknown-final")
        var sends = 0
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(video = "{draw}"))) },
            sendNow = { sends++; MessageSendResult.uncertain("missing receipt") },
        )

        val result = service.parseAndDispatch("https://www.bilibili.com/video/BV1xx411c7mD", commandEvent("").context)

        assertTrue(result.failures.isEmpty())
        assertEquals(1, result.forwarded.size)
        assertEquals(1, sends)
        assertEquals(DeliveryStatus.SEND_UNKNOWN, MessageDeliveryRepository.findRecent(limit = 10).single().status)
    }

    @Test
    fun `failed or partially sent prefix still stops remaining steps`() = runBlocking {
        val cases = listOf(
            MessageSendResult.failed("发送被拒绝", retryable = false) to "发送失败：发送被拒绝",
            MessageSendResult.partiallySent(listOf(MessageSendResult.receipt("partial")), "服务繁忙") to "部分发送失败：服务繁忙",
        )
        for ((index, case) in cases.withIndex()) {
            val (sendResult, expectedReason) = case
            initDb("rejected-prefix-$index")
            var sends = 0
            val downloader = FakeVideoDownloader(LinkVideoDownloadResult(MediaRef("video.mp4", MediaKind.VIDEO), 4))
            val service = linkService(
                resolversProvider = { listOf(FakeVideoLinkResolver()) },
                configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(
                    video = "{draw}\\r{video}\\r尾部",
                ))) },
                videoDownloadersProvider = { listOf(downloader) },
                sendNow = { sends++; sendResult },
            )

            val result = service.parseAndDispatch("https://www.bilibili.com/video/BV1xx411c7mD", commandEvent("").context)

            assertEquals(1, result.failures.size)
            assertEquals(expectedReason, result.failures.single().reason)
            assertEquals(1, sends)
            assertTrue(downloader.requests.isEmpty())
        }
    }

    @Test
    fun `auto parser should reply with concrete outbound send failure reason`() = runBlocking {
        initDb("auto-send-failure-detail")
        val detail = "发送 QQ 官方机器人消息失败：状态码=400 业务码=40034006 消息=消息内容违规"
        val eventBus = EventBus()
        val reply = CompletableDeferred<CommandResultEvent>()
        eventBus.subscribe(
            object : Listener<CommandResultEvent> {
                override suspend fun onMessage(event: CommandResultEvent) {
                    reply.complete(event)
                }
            },
        )
        val listener = LinkAutoParseListener(
            configProvider = {
                MainDynamicConfig(
                    linkParsing = LinkParsingConfig(
                        fallbackTriggerMode = LinkParseTriggerMode.ALWAYS,
                        progressReply = LinkParseProgressReplyConfig(),
                    ),
                )
            },
            linkParseService = linkService(
                resolversProvider = { listOf(FakeVideoLinkResolver()) },
                configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(video = "{draw}"))) },
                sendNow = { MessageSendResult.failed(detail, retryable = false) },
            ),
            eventBus = eventBus,
        )

        listener.onMessage(incomingTextEvent("https://www.bilibili.com/video/BV1xx411c7mD"))
        val result = withTimeout(3_000) { reply.await() }

        assertEquals(CommandStatus.FAILED, result.status)
        assertEquals(
            "链接解析失败：bilibili:video:BV1xx411c7mD 发送失败：消息内容违规",
            renderMessage(result),
        )
        val delivery = MessageDeliveryRepository.findRecent(limit = 10).single()
        assertTrue(delivery.lastError.orEmpty().contains("状态码=400"))
        assertTrue(delivery.lastError.orEmpty().contains("业务码=40034006"))
    }

    @Test
    fun `display budget never leaves an unpaired surrogate`() {
        val prefix = "错".repeat(198)
        assertEquals(prefix + "…", (prefix + "😀结束").truncateForDisplay(200))
        assertEquals(prefix + "😀", (prefix + "😀").truncateForDisplay(200))
    }

    @Test
    fun `only public send failures reach replies and routes are sanitized independently`() = runBlocking {
        val fallback = "链接结果发送失败，请在消息记录中查看状态"
        val cases = listOf(
            Triple(
                "sanitize-url",
                MessageSendResult.failed("上传失败\n  https://cos.example.com/a?sig=private\t超时"),
                "发送失败：上传超时",
            ),
            Triple(
                "local-media",
                MessageSendResult.failed("QQ 官方机器人富媒体资源准备失败：D:/data/cache/demo.mp4"),
                fallback,
            ),
            Triple(
                "private-api-detail",
                MessageSendResult.failed("发送失败：状态码=400 业务码=1234 消息=内部错误 /srv/private/demo.mp4"),
                fallback,
            ),
            Triple(
                "private-partial",
                MessageSendResult.partiallySent(listOf(MessageSendResult.receipt("p")), "连接失败 host=internal"),
                "链接结果未完整发送，请在消息记录中查看状态",
            ),
            Triple(
                "upper-case-url",
                MessageSendResult.failed("上传失败 HTTPS://example.org/a?sig=private"),
                "发送失败：上传失败",
            ),
            Triple(
                "route-url",
                MessageSendResult.failed("消息发送所有发送路线均失败：a:1=上传失败 https://example.org/a；b:2=服务繁忙"),
                "发送失败：上传失败；服务繁忙",
            ),
            Triple(
                "private-and-public-routes",
                MessageSendResult.failed("消息发送所有发送路线均失败：a:1=file:///private/demo.mp4；b:2=消息内容违规"),
                "发送失败：消息内容违规",
            ),
            Triple(
                "unknown-long",
                MessageSendResult.failed("错".repeat(198) + "😀结束"),
                fallback,
            ),
            Triple(
                "blank-failed",
                MessageSendResult.failed("   \n\t ", retryable = false),
                "链接结果发送失败，请在消息记录中查看状态",
            ),
            Triple(
                "blank-partial",
                MessageSendResult.partiallySent(listOf(MessageSendResult.receipt("p1")), "  "),
                "链接结果未完整发送，请在消息记录中查看状态",
            ),
            Triple(
                "strip-media-openapi-codes",
                MessageSendResult.failed(
                    "QQ 官方机器人富媒体资源准备失败：直传 QQ 官方机器人 Markdown 图片失败：状态码=400 业务码=40035001 消息=文件大小超限",
                    retryable = false,
                ),
                "发送失败：文件大小超限",
            ),
            Triple(
                "strip-openapi-status-without-code",
                MessageSendResult.failed(
                    "获取 QQ 官方机器人 WebSocket 接入点失败：状态码=502 消息=Bad Gateway",
                    retryable = false,
                ),
                "发送失败：平台服务暂时不可用",
            ),
            Triple(
                "strip-route-prefix-and-dedupe",
                MessageSendResult.failed(
                    "消息发送所有发送路线均失败：qqbot:qq-official:102082925=发送 QQ 官方机器人消息失败：状态码=500 业务码=50055002 消息=服务繁忙；qqbot:qq-official:102082926=发送 QQ 官方机器人消息失败：状态码=500 业务码=50055002 消息=服务繁忙",
                    retryable = true,
                ),
                "发送失败：服务繁忙",
            ),
            Triple(
                "strip-retcode-token",
                MessageSendResult.failed("发送被拒绝 (retcode=1200)", retryable = false),
                "发送失败：发送被拒绝",
            ),
            Triple(
                "keep-normal-parens",
                MessageSendResult.failed("文件过大（限 10MB）", retryable = false),
                "发送失败：文件过大（限 10MB）",
            ),
        )
        for ((suffix, sendResult, expectedReason) in cases) {
            initDb("send-failure-$suffix")
            val service = linkService(
                resolversProvider = { listOf(FakeVideoLinkResolver()) },
                configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(video = "{draw}"))) },
                sendNow = { sendResult },
            )

            val result = service.parseAndDispatch("https://www.bilibili.com/video/BV1xx411c7mD", commandEvent("").context)

            assertEquals(1, result.failures.size, suffix)
            assertEquals(expectedReason, result.failures.single().reason, suffix)
            val original = when (sendResult) {
                is MessageSendResult.Failed -> sendResult.reason
                is MessageSendResult.PartiallySent -> sendResult.reason
                else -> error("预期发送失败")
            }
            if (original.isNotBlank()) {
                assertEquals(original, MessageDeliveryRepository.findRecent(limit = 1).single().lastError, suffix)
            }
        }
    }

    @Test
    fun `video step send failure prompt should include concrete send failure reason`() = runBlocking {
        initDb("video-send-failure-prompt")
        val messenger = RecordingProgressMessenger()
        val downloader = FakeVideoDownloader(LinkVideoDownloadResult(MediaRef("video.mp4", MediaKind.VIDEO), 4))
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            configProvider = { MainDynamicConfig(templates = PushTemplates(linkParsing = TemplateOverrides(video = "{video}"))) },
            videoDownloadersProvider = { listOf(downloader) },
            progressMessenger = messenger,
            sendNow = { MessageSendResult.failed("文件超过大小限制", retryable = false) },
        )

        val result = service.parseAndDispatch(
            "https://www.bilibili.com/video/BV1xx411c7mD",
            commandEvent("").context,
            inReplyTo = "platform-msg",
        )

        assertEquals(1, result.failures.size)
        assertEquals("发送失败：文件超过大小限制", result.failures.single().reason)
        assertTrue(messenger.sentTexts.any { it.contains("发送失败：文件超过大小限制") })
    }

    @Test
    fun `preview draw failure still publishes useful fallback text`() = runBlocking {
        initDb("preview-draw-fallback")
        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver()) },
            previewRenderer = LinkPreviewRenderer { error("图片不可用") },
        )

        val result = service.parseAndDispatch("https://www.bilibili.com/video/BV1xx411c7mD", commandEvent("").context)

        assertTrue(result.failures.isEmpty())
        val message = MessageDeliveryRepository.findRecent(limit = 10)
            .mapNotNull { MessageDeliveryRepository.findMessage(it.messageId) }.single()
        val text = message.batches.flatMap { it.content }.joinToString("") { it.fallbackText }
        assertTrue("demo video" in text)
        assertTrue("https://www.bilibili.com/video/BV1xx411c7mD" in text)
    }

    private suspend fun dispatchCommand(
        eventBus: EventBus,
        listener: CommandListener,
        event: CommandEvent,
    ): CommandResultEvent {
        val result = CompletableDeferred<CommandResultEvent>()
        eventBus.subscribe(
            object : Listener<CommandResultEvent> {
                override suspend fun onMessage(event: CommandResultEvent) {
                    result.complete(event)
                }
            },
        )

        listener.onMessage(event)
        return withTimeout(3_000) { result.await() }
    }

    @Test
    fun `link parse preview and dynamic should apply target per-plugin draw layout`() = runBlocking {
        initDb("target-draw-layout")
        val targetWithStarletter = CommandContext.of(
            platform = "onebot",
            kind = TargetKind.GROUP,
            externalId = "301",
            senderId = "sender",
        )
        val targetWithDefault = CommandContext.of(
            platform = "onebot",
            kind = TargetKind.GROUP,
            externalId = "302",
            senderId = "sender",
        )
        top.colter.dynamic.repository.TargetDrawLayoutRepository.upsertPlatformLayout(
            address = targetWithStarletter.target,
            sourcePlatformId = "bilibili",
            drawLayout = "starletter",
        )
        top.colter.dynamic.repository.TargetDrawLayoutRepository.upsertPlatformLayout(
            address = targetWithDefault.target,
            sourcePlatformId = "heibox",
            drawLayout = "folio",
        )

        val previewLayouts = mutableListOf<String>()
        val dynamicLayouts = mutableListOf<String>()
        val recordingPreviewRenderer = object : LinkPreviewRenderer {
            override fun withConfig(config: MainDynamicConfig): LinkPreviewRenderer {
                return LinkPreviewRenderer {
                    previewLayouts += config.draw.layout
                    MediaRef("D:/tmp/preview-${config.draw.layout}.png", MediaKind.IMAGE)
                }
            }

            override suspend fun render(preview: LinkPreview): MediaRef {
                previewLayouts += "default"
                return MediaRef("D:/tmp/preview-default.png", MediaKind.IMAGE)
            }
        }
        val recordingDrawService = object : top.colter.dynamic.draw.DynamicDrawService {
            override fun withConfig(config: MainDynamicConfig): top.colter.dynamic.draw.DynamicDrawService {
                return top.colter.dynamic.draw.DynamicDrawService { _, _ ->
                    dynamicLayouts += config.draw.layout
                    MediaRef("D:/tmp/dynamic-${config.draw.layout}.png", MediaKind.IMAGE)
                }
            }

            override suspend fun render(update: top.colter.dynamic.core.data.SourceUpdate, storedPublisher: top.colter.dynamic.core.data.Publisher?): MediaRef {
                dynamicLayouts += "default"
                return MediaRef("D:/tmp/dynamic-default.png", MediaKind.IMAGE)
            }
        }

        val service = linkService(
            resolversProvider = { listOf(FakeVideoLinkResolver(), FakeLinkResolver()) },
            configProvider = {
                MainDynamicConfig(
                    templates = PushTemplates(
                        dynamic = "{draw}",
                        linkParsing = TemplateOverrides(dynamic = "{draw}", video = "{draw}"),
                    ),
                    draw = top.colter.dynamic.DrawSettings(layout = "default"),
                )
            },
            previewRenderer = recordingPreviewRenderer,
            dynamicDrawService = recordingDrawService,
        )

        service.parseAndDispatch("https://www.bilibili.com/video/BV1test", targetWithStarletter, maxLinks = 1)
        service.parseAndDispatch("https://www.bilibili.com/video/BV1test", targetWithDefault, maxLinks = 1)
        assertEquals(listOf("starletter", "default"), previewLayouts)

        service.parseAndDispatch("https://t.bilibili.com/1", targetWithStarletter, maxLinks = 1)
        service.parseAndDispatch("https://t.bilibili.com/1", targetWithDefault, maxLinks = 1)
        assertEquals(listOf("starletter", "default"), dynamicLayouts)
    }

    private fun linkService(
        resolversProvider: () -> List<LinkResolver>,
        configProvider: () -> MainDynamicConfig = { MainDynamicConfig(templates = PushTemplates(dynamic = "{name}\\n{content}\\n{link}")) },
        snapshotRecorder: suspend (String, top.colter.dynamic.core.data.SourceUpdate) -> Unit = { source, update -> top.colter.dynamic.repository.SourceUpdateSnapshotRepository.upsert(source, update); Unit },
        videoDownloadersProvider: () -> List<LinkVideoDownloader> = { emptyList() },
        publisherLookupResolver: (String) -> PublisherLookupPlugin? = { null },
        previewRenderer: LinkPreviewRenderer = LinkPreviewRenderer { MediaRef("https://example.com/draw.png", MediaKind.IMAGE) },
        progressMessenger: LinkParseProgressMessenger = NoopLinkParseProgressMessenger,
        backgroundScope: kotlinx.coroutines.CoroutineScope? = null,
        projectRootProvider: () -> java.io.File = { java.io.File(System.getProperty("user.dir")) },
        dynamicDrawService: top.colter.dynamic.draw.DynamicDrawService = top.colter.dynamic.draw.DynamicDrawService { _, _ -> MediaRef("https://example.com/dynamic.png", MediaKind.IMAGE) },
        sendNow: suspend (MessageSendRequest) -> MessageSendResult = { MessageSendResult.sent("test-id") },
    ): LinkParseService = LinkParseService(
        resolversProvider = resolversProvider, configProvider = configProvider,
        snapshotRecorder = snapshotRecorder, videoDownloadersProvider = videoDownloadersProvider,
        publisherLookupResolver = publisherLookupResolver, previewRenderer = previewRenderer,
        dynamicDrawService = dynamicDrawService,
        progressMessenger = progressMessenger, backgroundScope = backgroundScope,
        projectRootProvider = projectRootProvider,
        outboundMessageService = top.colter.dynamic.message.OutboundMessageService(sendNow = sendNow),
    )

    private fun initDb(suffix: String) {
        val tempDir = createTempDirectory("dynamic-bot-main-link-$suffix").toFile()
        PersistenceManager.init(tempDir.resolve("test.db").path)
    }

    private fun commandEvent(
        rawText: String,
        targetExternalId: String = "100",
        botAccountId: String? = null,
        mentionedAccountIds: Set<String> = emptySet(),
    ): CommandEvent {
        return CommandEvent(
            sourcePlugin = "test",
            context = CommandContext.of(
                platform = "onebot",
                kind = TargetKind.GROUP,
                externalId = targetExternalId,
                senderId = "sender",
                botAccountId = botAccountId,
                mentionedAccountIds = mentionedAccountIds,
            ),
            rawText = rawText,
            traceId = "trace",
        )
    }

    private fun incomingTextEvent(
        rawText: String,
        linkUrls: List<String> = emptyList(),
        targetExternalId: String = "100",
        senderId: String = "sender",
        botAccountId: String? = null,
        mentionedAccountIds: Set<String> = emptySet(),
        hasSupportedLinks: Boolean = true,
    ): IncomingTextMessageEvent {
        val context = CommandContext.of(
            platform = "onebot",
            kind = TargetKind.GROUP,
            externalId = targetExternalId,
            senderId = senderId,
            botAccountId = botAccountId,
            mentionedAccountIds = mentionedAccountIds,
        )
        return IncomingTextMessageEvent(
            sourcePlugin = "test",
            message = IncomingMessage(
                platformId = context.target.platformId,
                target = context.target,
                senderId = context.senderId,
                botAccountId = context.botAccountId,
                text = rawText,
                mentions = context.mentionedAccountIds,
            ),
            context = context,
            rawText = rawText,
            linkUrls = linkUrls,
            traceId = "trace",
            hasSupportedLinks = hasSupportedLinks,
        )
    }

    private fun renderMessage(result: CommandResultEvent): String {
        return result.chain.flatMap { it.content }.joinToString("\n") { it.fallbackText }
    }

    private class RecordingProgressMessenger : LinkParseProgressMessenger {
        val sentTexts: MutableList<String> = mutableListOf()
        val recalledIds: MutableList<String> = mutableListOf()

        override suspend fun send(
            context: CommandContext,
            inReplyTo: String,
            correlationId: String?,
            text: String,
        ): LinkParseProgressReceipt? {
            sentTexts += text
            return LinkParseProgressReceipt(context.target, "progress-${sentTexts.size}")
        }

        override suspend fun recall(receipt: LinkParseProgressReceipt) {
            recalledIds += receipt.sinkMessageId
        }
    }

    private class RecordingSourceUpdatePublisher : SourceUpdatePublisher {
        private val received = Channel<SourceUpdatePublishRequest>(Channel.UNLIMITED)

        override suspend fun publish(request: SourceUpdatePublishRequest): SourceUpdatePublishResult {
            received.send(request)
            return SourceUpdatePublishResult.enqueued(1)
        }

        suspend fun receive(): SourceUpdatePublishRequest = received.receive()
    }

    private class FakePublisherLookupPlugin(
        private val info: PublisherInfo,
    ) : PublisherLookupPlugin {
        override val platformId: PlatformId = info.platformId
        var fetchPublisherInfoCalls: Int = 0
            private set

        override suspend fun fetchPublisherInfo(userId: String): PublisherInfo? {
            fetchPublisherInfoCalls += 1
            return info.takeIf { it.externalId == userId }
        }
    }

    private class FakeLinkResolver(
        private val publisher: PublisherInfo = testPublisherInfo(
            key = testPublisherKey(platformId = "bilibili", externalId = "123"),
            name = "demo-up",
        ),
    ) : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")
        var parseCalls: Int = 0
            private set
        var resolveCalls: Int = 0
            private set
        val resolvedIds: MutableList<String> = mutableListOf()

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://t.bilibili.com/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            parseCalls += 1
            val id = inputUrl.substringAfter("https://t.bilibili.com/", missingDelimiterValue = "")
                .takeWhile { it.isDigit() }
                .takeIf { it.isNotBlank() }
                ?: return null
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.DYNAMIC,
                targetId = id,
                normalizedUrl = "https://t.bilibili.com/$id",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            resolveCalls += 1
            resolvedIds += parsedLink.targetId
            return LinkResolution.Dynamic(
                parsedLink = parsedLink,
                update = testDynamicUpdate(
                    publisher = publisher,
                    externalId = parsedLink.targetId,
                ).copy(link = parsedLink.normalizedUrl),
            )
        }
    }

    private class FakePlatformLinkResolver(
        platform: String,
        private val urlPrefix: String,
    ) : LinkResolver {
        override val platformId: PlatformId = PlatformId.of(platform)
        var parseCalls: Int = 0
            private set
        var resolveCalls: Int = 0
            private set

        override fun matchesLink(inputUrl: String): Boolean = inputUrl.startsWith(urlPrefix)

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            parseCalls += 1
            val id = inputUrl.substringAfter(urlPrefix, missingDelimiterValue = "")
                .takeWhile { it.isDigit() }
                .takeIf { it.isNotBlank() }
                ?: return null
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.DYNAMIC,
                targetId = id,
                normalizedUrl = "$urlPrefix$id",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            resolveCalls += 1
            return LinkResolution.Dynamic(
                parsedLink = parsedLink,
                update = testDynamicUpdate(
                    publisher = testPublisherInfo(
                        key = testPublisherKey(platformId = platformId.value, externalId = "999"),
                        name = "${platformId.value}-author",
                    ),
                    externalId = parsedLink.targetId,
                ).copy(link = parsedLink.normalizedUrl),
            )
        }
    }

    private class BlockingLinkResolver : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")
        val parseStarted = CompletableDeferred<Unit>()
        val continueParsing = CompletableDeferred<Unit>()
        var resolveCalls: Int = 0
            private set

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://slow.example/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            parseStarted.complete(Unit)
            continueParsing.await()
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.DYNAMIC,
                targetId = "1",
                normalizedUrl = "https://t.bilibili.com/1",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            resolveCalls += 1
            return LinkResolution.Dynamic(
                parsedLink = parsedLink,
                update = testDynamicUpdate(
                    publisher = testPublisherInfo(
                        key = testPublisherKey(platformId = "bilibili", externalId = "123"),
                        name = "demo-up",
                    ),
                    externalId = parsedLink.targetId,
                ).copy(link = parsedLink.normalizedUrl),
            )
        }
    }

    private class FailedVideoResolver : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://fail.example/video/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink {
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.VIDEO,
                targetId = inputUrl.substringAfterLast("/"),
                normalizedUrl = inputUrl,
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            return LinkResolution.Failed(
                parsedLink = parsedLink,
                reason = "CODE: -400; MESSAGE: 请求错误",
            )
        }
    }

    private class FakeVideoLinkResolver(
        private val publisher: PublisherInfo? = null,
        private val linkKind: String = LinkKinds.VIDEO,
    ) : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://www.bilibili.com/video/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            val id = inputUrl.substringAfterLast("/").substringBefore("?").takeIf { it.isNotBlank() } ?: return null
            return ParsedLink(
                platformId = platformId,
                kind = linkKind,
                targetId = id,
                normalizedUrl = "https://www.bilibili.com/video/$id",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            return LinkResolution.Preview(
                parsedLink = parsedLink,
                preview = LinkPreview(
                    platformId = platformId,
                    kind = LinkKinds.VIDEO,
                    id = parsedLink.targetId,
                    url = parsedLink.normalizedUrl,
                    title = "demo video",
                    description = "demo description",
                    cover = MediaRef("https://example.com/cover.png", MediaKind.IMAGE),
                    publisher = publisher,
                    metrics = listOf(
                        DynamicMetric("play", raw = 123_456, display = "12.3万"),
                        DynamicMetric("danmaku", raw = 234, display = "234"),
                        DynamicMetric("like", raw = 56, display = "56"),
                        DynamicMetric("coin", raw = 9, display = "9"),
                        DynamicMetric("favorite", raw = 8, display = "8"),
                        DynamicMetric("comment", raw = 7, display = "7"),
                        DynamicMetric("share", raw = 10, display = "10"),
                    ),
                    durationSeconds = 120,
                ),
                video = LinkVideoResource(platformId, parsedLink.targetId, 120),
            )
        }
    }

    private class FakeAttachedVideoLinkResolver(
        private val publisher: PublisherInfo = testPublisherInfo(
            key = testPublisherKey(platformId = "bilibili", externalId = "123"),
            name = "demo-up",
        ),
        private val durationSeconds: Long? = 120,
        private val withAttachedVideo: Boolean = true,
    ) : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://t.bilibili.com/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            val id = inputUrl.substringAfter("https://t.bilibili.com/", missingDelimiterValue = "")
                .takeWhile { it.isDigit() }
                .takeIf { it.isNotBlank() }
                ?: return null
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.DYNAMIC,
                targetId = id,
                normalizedUrl = "https://t.bilibili.com/$id",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            val update = testDynamicUpdate(publisher = publisher, externalId = parsedLink.targetId)
                .copy(link = parsedLink.normalizedUrl)
            val attachedVideo = if (withAttachedVideo) {
                LinkPreview(
                    platformId = platformId,
                    kind = LinkKinds.VIDEO,
                    id = parsedLink.targetId,
                    url = parsedLink.normalizedUrl,
                    title = "demo video",
                    cover = MediaRef("https://example.com/cover.png", MediaKind.IMAGE),
                    publisher = publisher,
                    durationSeconds = durationSeconds,
                )
            } else {
                null
            }
            return LinkResolution.Dynamic(
                parsedLink = parsedLink,
                update = update,
                video = attachedVideo?.let { LinkVideoResource(it.platformId, it.id, it.durationSeconds) },
            )
        }
    }

    private class FakeUserLinkResolver(
        private val publisher: PublisherInfo,
    ) : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://space.bilibili.com/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            val id = inputUrl.substringAfterLast("/").substringBefore("?").takeIf { it.isNotBlank() } ?: return null
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.USER,
                targetId = id,
                normalizedUrl = "https://space.bilibili.com/$id",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            return LinkResolution.Preview(
                parsedLink = parsedLink,
                preview = LinkPreview(
                    platformId = platformId,
                    kind = LinkKinds.USER,
                    id = parsedLink.targetId,
                    url = parsedLink.normalizedUrl,
                    title = publisher.name,
                    description = "Bilibili 用户 ${publisher.externalId}",
                    badge = "用户",
                    cover = null,
                    publisher = publisher,
                ),
            )
        }
    }

    private class FakeLiveLinkResolver : LinkResolver {
        override val platformId: PlatformId = PlatformId.of("bilibili")

        override fun matchesLink(inputUrl: String): Boolean {
            return inputUrl.startsWith("https://live.bilibili.com/")
        }

        override suspend fun parseLink(inputUrl: String): ParsedLink? {
            val id = inputUrl.substringAfterLast("/").substringBefore("?").takeIf { it.isNotBlank() } ?: return null
            return ParsedLink(
                platformId = platformId,
                kind = LinkKinds.LIVE,
                targetId = id,
                normalizedUrl = "https://live.bilibili.com/$id",
                sourceUrl = inputUrl,
            )
        }

        override suspend fun resolveLink(parsedLink: ParsedLink): LinkResolution {
            return LinkResolution.Preview(
                parsedLink = parsedLink,
                preview = LinkPreview(
                    platformId = platformId,
                    kind = LinkKinds.LIVE,
                    id = parsedLink.targetId,
                    url = parsedLink.normalizedUrl,
                    title = "demo live",
                    description = "demo live description",
                    cover = MediaRef("https://example.com/live-cover.png", MediaKind.IMAGE),
                    metrics = listOf(
                        top.colter.dynamic.core.data.DynamicMetric(
                            key = "online",
                            display = "42",
                        ),
                    ),
                ),
            )
        }
    }

    private class FakeVideoDownloader(
        private val result: LinkVideoDownloadResult,
        private val onRequest: suspend () -> Unit = {},
    ) : LinkVideoDownloader {
        override val platformId: PlatformId = PlatformId.of("bilibili")
        val requests: MutableList<LinkVideoDownloadRequest> = mutableListOf()

        override suspend fun downloadVideoLink(request: LinkVideoDownloadRequest): LinkVideoDownloadResult {
            requests += request
            onRequest()
            return result
        }
    }
}
