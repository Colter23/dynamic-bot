package top.colter.dynamic.listener

import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.PushTemplates
import top.colter.dynamic.core.data.DeliveryStatus
import top.colter.dynamic.core.data.DynamicContent
import top.colter.dynamic.core.data.DynamicMediaCard
import top.colter.dynamic.core.data.DynamicMediaCardKind
import top.colter.dynamic.core.data.DynamicMetric
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.EntityState
import top.colter.dynamic.core.data.FilterCondition
import top.colter.dynamic.core.data.MediaCardBlock
import top.colter.dynamic.core.data.MediaCardStyle
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MessageRecordPolicyType
import top.colter.dynamic.core.data.OutboundMessageKind
import top.colter.dynamic.core.data.Publisher
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.data.Subscriber
import top.colter.dynamic.core.data.SubscriberState
import top.colter.dynamic.core.data.SubscriptionEventKind
import top.colter.dynamic.core.data.SubscriptionPolicy
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.data.TextBlock
import top.colter.dynamic.core.data.policyType
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.event.Listener
import top.colter.dynamic.event.MessageEvent
import top.colter.dynamic.core.event.SourceUpdatePublishRequest
import top.colter.dynamic.core.event.SourceUpdatePublishStatus
import top.colter.dynamic.core.event.SourceUpdateDeliveryTags
import top.colter.dynamic.core.event.SourceUpdateDeliveryMode
import top.colter.dynamic.core.plugin.MessageSendResult
import top.colter.dynamic.draw.DynamicDrawService
import top.colter.dynamic.link.LINK_PARSE_EVENT_LABEL
import top.colter.dynamic.repository.DynamicFilterRuleRepository
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.PersistenceManager
import top.colter.dynamic.repository.PublisherRepository
import top.colter.dynamic.repository.SubscriberRepository
import top.colter.dynamic.repository.SourceUpdateSnapshotRepository
import top.colter.dynamic.repository.SubscriptionRepository
import top.colter.dynamic.message.OutboundMessageService
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testMedia
import top.colter.dynamic.testPublisher
import top.colter.dynamic.testTargetAddress

class SourceUpdateDynamicTest {
    @Test
    fun shouldConvertDynamicUpdateToMessageEventWithGlobalTemplateAndImage() = runBlocking {
        initDb("dynamic-listener-global-template")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(subscriber.id, publisher.id)
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{draw}\nvideo {name} {content}")),
            eventBus = eventBus,
            drawService = DynamicDrawService { _, _ -> MediaRef("D:/tmp/dynamic.png", MediaKind.IMAGE) },
        )

        val received = captureMessageEvent(eventBus)
        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))
        val event = withTimeout(3_000) { received.await() }

        assertEquals(listOf(subscriber.address), event.message.targets)
        assertEquals(OutboundMessageKind.SOURCE_UPDATE, event.message.kind)
        val contents = event.message.batches.single().content
        assertTrue(contents.first() is MessageContent.Image)
        assertEquals("D:/tmp/dynamic.png", (contents.first() as MessageContent.Image).image.uri)
        assertEquals("\nvideo Demo UP Demo content", contents.filterIsInstance<MessageContent.Text>().single().fallbackText)
    }

    @Test
    fun shouldKeepDuplicateProtectionForRegularDynamicUpdates() = runBlocking {
        initDb("dynamic-listener-regular-dedupe")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(subscriber.id, publisher.id)
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{name} {link}")),
            eventBus = eventBus,
            outboundMessageService = successfulOutboundMessageService(),
        )
        val received = captureMessageEvents(eventBus)
        val request = SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher))

        val first = listener.process(request)
        val firstEvent = withTimeout(3_000) { received.receive() }
        val second = listener.process(request)

        assertEquals(SourceUpdatePublishStatus.ENQUEUED, first.status)
        assertEquals(SourceUpdatePublishStatus.DUPLICATE, second.status)
        assertEquals("${request.update.key.stableValue()}:default", firstEvent.message.id)
        assertEquals(request.update.key, SourceUpdateSnapshotRepository.findByUpdateKey(request.update.key)?.updateKey)
        assertEquals(1, MessageDeliveryRepository.countByStatus(DeliveryStatus.PENDING))
        assertNull(withTimeoutOrNull(300) { received.receive() })
    }

    @Test
    fun shouldKeepQueuedResultWhenImmediateDeliveryTriggerFails() = runBlocking {
        initDb("dynamic-listener-queued-callback-failure")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(subscriber.id, publisher.id)
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{name} {link}")),
            eventBus = eventBus,
            onDeliveriesQueued = { error("dispatch failed") },
        )
        val received = captureMessageEvent(eventBus)

        val result = listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))
        val event = withTimeout(3_000) { received.await() }

        assertEquals(SourceUpdatePublishStatus.ENQUEUED, result.status)
        assertEquals(listOf(subscriber.address), event.message.targets)
        assertEquals(1, MessageDeliveryRepository.countByStatus(DeliveryStatus.PENDING))
    }

    @Test
    fun shouldCreateNewDeliveriesForRepeatedLinkParseRequests() = runBlocking {
        initDb("dynamic-listener-link-parse-repeat")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{name} {link}")),
            eventBus = eventBus,
            outboundMessageService = successfulOutboundMessageService(),
        )
        val received = captureMessageEvents(eventBus)
        val request = SourceUpdatePublishRequest(
            sourcePlugin = "test",
            deliveryTarget = subscriber,
            deliveryTag = LINK_PARSE_EVENT_LABEL,
            deliveryMode = SourceUpdateDeliveryMode.LINK_PREVIEW,
            update = demoDynamic(publisher),
        )

        val first = listener.process(request)
        val firstEvent = withTimeout(3_000) { received.receive() }
        val second = listener.process(request)
        val secondEvent = withTimeout(3_000) { received.receive() }

        assertEquals(SourceUpdatePublishStatus.ENQUEUED, first.status)
        assertEquals(SourceUpdatePublishStatus.ENQUEUED, second.status)
        assertEquals(0, MessageDeliveryRepository.countByStatus(DeliveryStatus.PENDING))
        assertEquals(2, MessageDeliveryRepository.countByStatus(DeliveryStatus.SENT))
        assertEquals(firstEvent.message.sourceUpdateKey, secondEvent.message.sourceUpdateKey)
        assertEquals(OutboundMessageKind.LINK_RESULT, firstEvent.message.kind)
        assertEquals(MessageRecordPolicyType.TRANSIENT, firstEvent.message.recordPolicy.policyType)
        assertNotEquals(firstEvent.message.id, secondEvent.message.id)
        assertTrue(firstEvent.message.id.contains(":default:LINK_PREVIEW:"))
        assertTrue(secondEvent.message.id.contains(":default:LINK_PREVIEW:"))
    }

    @Test
    fun shouldDeliverRepeatedManualQueryWithoutSubscriptionOrMentionAll() = runBlocking {
        initDb("dynamic-listener-manual-query-repeat")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriberRepository.replace(subscriber.copy(state = SubscriberState.DELIVERY_PAUSED))
        val pausedSubscriber = assertNotNull(SubscriberRepository.findByAddress(subscriber.address))
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "通知\n{atAll}\n{name}")),
            eventBus = eventBus,
            outboundMessageService = successfulOutboundMessageService(),
        )
        val received = captureMessageEvents(eventBus)
        val request = SourceUpdatePublishRequest(
            sourcePlugin = "test",
            deliveryTarget = pausedSubscriber,
            deliveryTag = SourceUpdateDeliveryTags.MANUAL_QUERY,
            deliveryMode = SourceUpdateDeliveryMode.MANUAL_QUERY,
            update = demoDynamic(publisher),
        )

        val first = listener.process(request)
        val firstEvent = withTimeout(3_000) { received.receive() }
        val second = listener.process(request)
        val secondEvent = withTimeout(3_000) { received.receive() }

        assertEquals(SourceUpdatePublishStatus.ENQUEUED, first.status)
        assertEquals(SourceUpdatePublishStatus.ENQUEUED, second.status)
        assertEquals(OutboundMessageKind.INTERACTION_REPLY, firstEvent.message.kind)
        assertEquals(MessageRecordPolicyType.TRANSIENT, firstEvent.message.recordPolicy.policyType)
        assertEquals(false, firstEvent.message.deliveryPolicy.requireActiveTarget)
        assertTrue(firstEvent.message.id.contains(":default:MANUAL_QUERY:"))
        assertTrue(secondEvent.message.id.contains(":default:MANUAL_QUERY:"))
        assertTrue(firstEvent.message.id != secondEvent.message.id)
        assertTrue(firstEvent.message.batches.flattenContent().none { it is MessageContent.MentionAll })
        assertTrue(secondEvent.message.batches.flattenContent().none { it is MessageContent.MentionAll })
    }

    @Test
    fun shouldNotMentionAllForLinkParseResultEvenWhenSubscriptionEnablesIt() = runBlocking {
        initDb("dynamic-listener-link-parse-no-at-all")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(
            subscriber.id,
            publisher.id,
            SubscriptionPolicy(
                enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
                mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
            ),
        )
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "通知\n{atAll}\n{name}")),
            eventBus = eventBus,
            outboundMessageService = successfulOutboundMessageService(),
        )
        val received = captureMessageEvents(eventBus)

        val result = listener.process(
            SourceUpdatePublishRequest(
                sourcePlugin = "test",
                deliveryTarget = subscriber,
                deliveryTag = LINK_PARSE_EVENT_LABEL,
                deliveryMode = SourceUpdateDeliveryMode.LINK_PREVIEW,
                update = demoDynamic(publisher),
            ),
        )
        val event = withTimeout(3_000) { received.receive() }

        assertEquals(SourceUpdatePublishStatus.ENQUEUED, result.status)
        assertEquals(OutboundMessageKind.LINK_RESULT, event.message.kind)
        assertEquals("default", event.message.renderVariant)
        assertTrue(event.message.id.contains(":default:LINK_PREVIEW:"))
        assertEquals("通知\nDemo UP", event.message.batches.single().content.single().fallbackText)
        assertTrue(event.message.batches.flattenContent().none { it is MessageContent.MentionAll })
        assertNull(withTimeoutOrNull(300) { received.receive() })
    }

    @Test
    fun shouldAllowLinkParseDeliveryToDeliveryPausedTarget() = runBlocking {
        initDb("dynamic-listener-link-parse-paused")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriberRepository.replace(subscriber.copy(state = SubscriberState.DELIVERY_PAUSED))
        val pausedSubscriber = assertNotNull(SubscriberRepository.findByAddress(subscriber.address))
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{name} {link}")),
            eventBus = eventBus,
            outboundMessageService = OutboundMessageService(sendNow = { MessageSendResult.sent("sent") }),
        )
        val received = captureMessageEvent(eventBus)

        val result = listener.process(
            SourceUpdatePublishRequest(
                sourcePlugin = "test",
                deliveryTarget = pausedSubscriber,
                deliveryTag = LINK_PARSE_EVENT_LABEL,
                deliveryMode = SourceUpdateDeliveryMode.LINK_PREVIEW,
                update = demoDynamic(publisher),
            ),
        )
        val event = withTimeout(3_000) { received.await() }

        assertEquals(SourceUpdatePublishStatus.ENQUEUED, result.status)
        assertEquals(listOf(pausedSubscriber.address), event.message.targets)
        assertEquals(false, event.message.deliveryPolicy.requireActiveTarget)
    }

    @Test
    fun shouldBlockLinkParseDeliveryToBlockedTargetAddress() = runBlocking {
        initDb("dynamic-listener-link-parse-blocked-address")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriberRepository.replace(subscriber.copy(state = SubscriberState.BLOCKED))
        val blockedSubscriber = assertNotNull(SubscriberRepository.findByAddress(subscriber.address))
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{name} {link}")),
            eventBus = eventBus,
        )
        val received = captureMessageEvent(eventBus)

        val result = listener.process(
            SourceUpdatePublishRequest(
                sourcePlugin = "test",
                deliveryTargetAddress = blockedSubscriber.address,
                deliveryTag = LINK_PARSE_EVENT_LABEL,
                deliveryMode = SourceUpdateDeliveryMode.LINK_PREVIEW,
                update = demoDynamic(publisher),
            ),
        )

        assertEquals(SourceUpdatePublishStatus.IGNORED, result.status)
        assertNull(withTimeoutOrNull(300) { received.await() })
        assertEquals(0, MessageDeliveryRepository.countAll())
    }

    @Test
    fun shouldSyncPublisherInfoAndFillMissingBannerFromLocalRecord() = runBlocking {
        initDb("dynamic-listener-sync-publisher")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(subscriber.id, publisher.id)
        val storedBanner = testMedia("https://example.com/header.png", MediaKind.COVER)
        PublisherRepository.replace(
            publisher.copy(
                name = "Old UP",
                state = EntityState.DISABLED,
                avatar = testMedia("https://example.com/old-face.png", MediaKind.AVATAR),
                banner = storedBanner,
            ),
        )
        val incoming = assertNotNull(PublisherRepository.findById(publisher.id)).copy(
            name = "New UP",
            avatar = testMedia("https://example.com/new-face.png", MediaKind.AVATAR),
            banner = null,
        )
        var renderedBanner: String? = null
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{draw}\n{name}")),
            eventBus = eventBus,
            drawService = DynamicDrawService { update, _ ->
                renderedBanner = update.publisher.banner?.uri
                MediaRef("D:/tmp/synced.png", MediaKind.IMAGE)
            },
        )

        val received = captureMessageEvent(eventBus)
        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(incoming)))
        val event = withTimeout(3_000) { received.await() }

        val updated = assertNotNull(PublisherRepository.findById(publisher.id))
        assertEquals("New UP", updated.name)
        assertEquals(EntityState.DISABLED, updated.state)
        assertEquals("https://example.com/new-face.png", updated.avatar.uri)
        assertEquals(storedBanner.uri, updated.banner?.uri)
        assertEquals(storedBanner.uri, renderedBanner)
        assertEquals("\nNew UP", event.message.batches.single().content.filterIsInstance<MessageContent.Text>().single().fallbackText)
    }

    @Test
    fun shouldAppendMentionAllByEventType() = runBlocking {
        initDb("dynamic-listener-at-all")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val atAllSubscriber = createSubscriber(id = 10, targetId = "100")
        val normalSubscriber = createSubscriber(id = 11, targetId = "200")
        SubscriptionRepository.subscribe(
            atAllSubscriber.id,
            publisher.id,
            SubscriptionPolicy(
                enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
                mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
            ),
        )
        SubscriptionRepository.subscribe(normalSubscriber.id, publisher.id)
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "tail {name}")),
            eventBus = eventBus,
            drawService = DynamicDrawService { _, _ -> MediaRef("D:/tmp/not-used.png", MediaKind.IMAGE) },
        )

        val received = captureMessageEvents(eventBus)
        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher, withVideo = true)))

        val events = listOf(
            withTimeout(3_000) { received.receive() },
            withTimeout(3_000) { received.receive() },
        ).associateBy { it.message.targets.single().externalId }

        val atAllContents = events.getValue("100").message.batches.single().content
        assertEquals("tail Demo UP\n", atAllContents.first().fallbackText)
        assertTrue(atAllContents.last() is MessageContent.MentionAll)
        assertEquals("tail Demo UP", events.getValue("200").message.batches.single().content.single().fallbackText)
    }

    @Test
    fun shouldPlaceMentionAllByTemplatePlaceholder() = runBlocking {
        initDb("dynamic-listener-at-all-template")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val atAllSubscriber = createSubscriber(id = 10, targetId = "100")
        val normalSubscriber = createSubscriber(id = 11, targetId = "200")
        SubscriptionRepository.subscribe(
            atAllSubscriber.id,
            publisher.id,
            SubscriptionPolicy(
                enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
                mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
            ),
        )
        SubscriptionRepository.subscribe(normalSubscriber.id, publisher.id)
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "通知\n{atAll}\n{name}")),
            eventBus = eventBus,
        )

        val received = captureMessageEvents(eventBus)
        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))

        val events = listOf(
            withTimeout(3_000) { received.receive() },
            withTimeout(3_000) { received.receive() },
        ).associateBy { it.message.targets.single().externalId }

        val atAllContents = events.getValue("100").message.batches.single().content
        assertEquals("通知\n", atAllContents[0].fallbackText)
        assertTrue(atAllContents[1] is MessageContent.MentionAll)
        assertEquals("\nDemo UP", atAllContents[2].fallbackText)
        assertEquals("通知\nDemo UP", events.getValue("200").message.batches.single().content.single().fallbackText)
    }

    @Test
    fun shouldFallbackMentionAllWhenPlaceholderOnlyAppearsInsideForwardBlock() = runBlocking {
        initDb("dynamic-listener-at-all-forward-fallback")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(
            subscriber.id,
            publisher.id,
            SubscriptionPolicy(
                enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
                mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
            ),
        )
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{>>}节点 {atAll}{<<}")),
            eventBus = eventBus,
        )
        val received = captureMessageEvent(eventBus)

        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))
        val event = withTimeout(3_000) { received.await() }

        val contents = event.message.batches.single().content
        val forward = assertIs<MessageContent.Forward>(contents[0])
        assertEquals("节点", forward.nodes.single().batches.single().content.single().fallbackText)
        assertTrue(forward.nodes.single().batches.single().content.none { it is MessageContent.MentionAll })
        assertEquals("\n", contents[1].fallbackText)
        assertTrue(contents[2] is MessageContent.MentionAll)
    }

    @Test
    fun shouldKeepFallbackContentWhenTemplateOnlyContainsMentionAll() = runBlocking {
        initDb("dynamic-listener-at-all-only-fallback")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val subscriber = createSubscriber()
        SubscriptionRepository.subscribe(subscriber.id, publisher.id, SubscriptionPolicy(
            enabledEvents = setOf(SubscriptionEventKind.DYNAMIC),
            mentionAllEvents = setOf(SubscriptionEventKind.DYNAMIC),
        ))
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "{atAll}")),
            eventBus = eventBus,
        )
        val received = captureMessageEvent(eventBus)

        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))

        val contents = withTimeout(3_000) { received.await() }.message.batches.single().content
        assertTrue(contents.any { it is MessageContent.Text && "Demo UP" in it.fallbackText })
        assertTrue(contents.last() is MessageContent.MentionAll)
    }

    @Test
    fun shouldDeliverOnlyUnfilteredTargetsAndSkipDrawWhenAllFiltered() = runBlocking {
        initDb("dynamic-listener-filter")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val filteredSubscriber = createSubscriber(id = 10, targetId = "100")
        val allowedSubscriber = createSubscriber(id = 11, targetId = "200")
        SubscriptionRepository.subscribe(filteredSubscriber.id, publisher.id)
        SubscriptionRepository.subscribe(allowedSubscriber.id, publisher.id)
        val filteredSubscription = SubscriptionRepository.findBySubscriberAndPublisher(filteredSubscriber.id, publisher.id)!!
        DynamicFilterRuleRepository.addRule(
            filteredSubscription.id,
            FilterCondition.TextMatch("Demo content"),
        )
        var renderCalls = 0
        val listener = SourceUpdateProcessor(
            config = MainDynamicConfig(templates = PushTemplates(dynamic = "allowed {name}")),
            eventBus = eventBus,
            drawService = DynamicDrawService { _, _ ->
                renderCalls += 1
                MediaRef("D:/tmp/allowed.png", MediaKind.IMAGE)
            },
        )

        val received = captureMessageEvent(eventBus)
        listener.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))
        val event = withTimeout(3_000) { received.await() }

        assertEquals(listOf(allowedSubscriber.address), event.message.targets)
        assertEquals(0, renderCalls)
        assertEquals(1, MessageDeliveryRepository.countByStatus(DeliveryStatus.PENDING))

        val targetReceived = captureMessageEvent(eventBus)
        listener.process(
            SourceUpdatePublishRequest(
                sourcePlugin = "test",
                deliveryTarget = filteredSubscriber,
                update = demoDynamic(publisher),
            ),
        )
        assertNull(withTimeoutOrNull(300) { targetReceived.await() })
    }

    @Test
    fun `subscription push groups targets by per-plugin draw layout and keeps manual query override`() = runBlocking {
        initDb("target-plugin-draw-layout")
        val eventBus = EventBus()
        val publisher = createPublisher()
        val defaultGroup = createSubscriber(id = 10, targetId = "100")
        val starGroupA = createSubscriber(id = 11, targetId = "101")
        val starGroupB = createSubscriber(id = 12, targetId = "102")
        val folioGroup = createSubscriber(id = 13, targetId = "103")
        listOf(defaultGroup, starGroupA, starGroupB, folioGroup).forEach {
            SubscriptionRepository.subscribe(it.id, publisher.id)
        }
        top.colter.dynamic.repository.TargetDrawLayoutRepository.upsertPlatformLayout(
            address = starGroupA.address,
            sourcePlatformId = "bilibili",
            drawLayout = "starletter",
        )
        top.colter.dynamic.repository.TargetDrawLayoutRepository.upsertPlatformLayout(
            address = starGroupB.address,
            sourcePlatformId = "bilibili",
            drawLayout = "starletter",
        )
        top.colter.dynamic.repository.TargetDrawLayoutRepository.upsertPlatformLayout(
            address = folioGroup.address,
            sourcePlatformId = "bilibili",
            drawLayout = "folio",
        )
        // 其他来源平台的覆盖不应影响 bilibili 推送
        top.colter.dynamic.repository.TargetDrawLayoutRepository.upsertPlatformLayout(
            address = defaultGroup.address,
            sourcePlatformId = "heibox",
            drawLayout = "relay",
        )

        val renderedLayouts = mutableListOf<String>()
        val captureDrawService = object : top.colter.dynamic.draw.DynamicDrawService {
            private var layout = "default"

            override fun withConfig(config: MainDynamicConfig): top.colter.dynamic.draw.DynamicDrawService {
                val copy = object : top.colter.dynamic.draw.DynamicDrawService {
                    override suspend fun render(update: SourceUpdate, storedPublisher: Publisher?): MediaRef {
                        renderedLayouts += config.draw.layout
                        return MediaRef("D:/tmp/draw-${config.draw.layout}.png", MediaKind.IMAGE)
                    }
                }
                return copy
            }

            override suspend fun render(update: SourceUpdate, storedPublisher: Publisher?): MediaRef {
                renderedLayouts += layout
                return MediaRef("D:/tmp/draw-$layout.png", MediaKind.IMAGE)
            }
        }

        val processor = SourceUpdateProcessor(
            config = MainDynamicConfig(
                templates = PushTemplates(dynamic = "{draw}\n{name}"),
                draw = top.colter.dynamic.DrawSettings(layout = "default"),
            ),
            eventBus = eventBus,
            drawService = captureDrawService,
        )

        val received = captureMessageEvents(eventBus)
        val result = processor.process(SourceUpdatePublishRequest(sourcePlugin = "test", update = demoDynamic(publisher)))
        assertEquals(SourceUpdatePublishStatus.ENQUEUED, result.status)
        assertEquals(4, result.deliveryCount)
        assertEquals(listOf("default", "starletter", "folio"), renderedLayouts)

        val events = List(3) { withTimeout(3_000) { received.receive() } }.associateBy { it.message.renderVariant }
        assertEquals(setOf("default", "layout:starletter", "layout:folio"), events.keys)
        assertEquals(listOf(defaultGroup.address), events.getValue("default").message.targets)
        assertEquals(setOf(starGroupA.address, starGroupB.address), events.getValue("layout:starletter").message.targets.toSet())
        assertEquals(listOf(folioGroup.address), events.getValue("layout:folio").message.targets)
        assertTrue(events.getValue("layout:starletter").message.batches.flattenContent().any { it is MessageContent.Image && it.image.uri == "D:/tmp/draw-starletter.png" })
        assertTrue(events.getValue("layout:folio").message.batches.flattenContent().any { it is MessageContent.Image && it.image.uri == "D:/tmp/draw-folio.png" })

        renderedLayouts.clear()
        processor.process(
            SourceUpdatePublishRequest(
                sourcePlugin = "manual-query",
                deliveryTarget = folioGroup,
                update = demoDynamic(publisher),
                deliveryTag = SourceUpdateDeliveryTags.MANUAL_QUERY,
                deliveryMode = SourceUpdateDeliveryMode.MANUAL_QUERY,
            ),
        )
        val manualEvent = withTimeout(3_000) { received.receive() }
        assertEquals(listOf("folio"), renderedLayouts)
        assertEquals("layout:folio", manualEvent.message.renderVariant)
        assertTrue(manualEvent.message.batches.flattenContent().any { it is MessageContent.Image && it.image.uri == "D:/tmp/draw-folio.png" })
    }

    private fun captureMessageEvent(eventBus: EventBus): CompletableDeferred<MessageEvent> {
        val received = CompletableDeferred<MessageEvent>()
        eventBus.subscribe(
            object : Listener<MessageEvent> {
                override suspend fun onMessage(event: MessageEvent) {
                    if (!received.isCompleted) received.complete(event)
                }
            },
        )
        return received
    }

    private fun captureMessageEvents(eventBus: EventBus): Channel<MessageEvent> {
        val received = Channel<MessageEvent>(Channel.UNLIMITED)
        eventBus.subscribe(
            object : Listener<MessageEvent> {
                override suspend fun onMessage(event: MessageEvent) {
                    received.send(event)
                }
            },
        )
        return received
    }

    private fun initDb(suffix: String) {
        val tempDir = createTempDirectory("dynamic-bot-main-$suffix").toFile()
        PersistenceManager.init(tempDir.resolve("test.db").path)
    }

    private fun createPublisher(): Publisher {
        PublisherRepository.create(testPublisher(id = 1, name = "Demo UP"))
        return assertNotNull(PublisherRepository.findByKey(testPublisher().key))
    }

    private fun createSubscriber(id: Int = 10, targetId: String = "100"): Subscriber {
        val address = testTargetAddress(kind = TargetKind.GROUP, externalId = targetId)
        SubscriberRepository.create(
            Subscriber(
                id = id,
                address = address,
                name = "group",
                state = SubscriberState.ACTIVE,
                createTime = 1,
                createUser = 1,
            ),
        )
        return assertNotNull(SubscriberRepository.findByAddress(address))
    }

    private fun successfulOutboundMessageService(): OutboundMessageService {
        return OutboundMessageService(
            sendNow = { request -> MessageSendResult.sent("sink-${request.target.externalId}") },
        )
    }

    private fun List<MessageBatch>.flattenContent(): List<MessageContent> {
        return flatMap { it.content }
    }

    private fun demoDynamic(
        publisher: Publisher,
        time: Long = System.currentTimeMillis() / 1000 + 60,
        withVideo: Boolean = false,
    ): SourceUpdate {
        return testDynamicUpdate(
            publisher = publisher.toInfo(),
            externalId = "dynamic-1",
            payload = DynamicPayload(
                blocks = buildList {
                    add(TextBlock(DynamicContent.text("Demo content")))
                    if (withVideo) {
                        add(
                            MediaCardBlock(
                                style = MediaCardStyle.LARGE,
                                card = DynamicMediaCard(
                                    kind = DynamicMediaCardKind.VIDEO,
                                    id = "BV1",
                                    title = "Demo video",
                                    description = "Demo video description",
                                    cover = testMedia("https://example.com/cover.png", MediaKind.COVER),
                                    durationSeconds = 60,
                                    badge = "video",
                                    metrics = listOf(
                                        DynamicMetric(key = "play", display = "1"),
                                        DynamicMetric(key = "danmaku", display = "2"),
                                        DynamicMetric(key = "like", display = "3"),
                                    ),
                                    link = "https://www.bilibili.com/video/BV1",
                                ),
                            ),
                        )
                    }
                },
            ),
        ).copy(
            occurredAtEpochSeconds = time,
            link = "https://t.bilibili.com/dynamic-1",
        )
    }
}
