package top.colter.dynamic.incoming

import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import top.colter.dynamic.CommandConfig
import top.colter.dynamic.CommandReceiveMode
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.command.CommandListener
import top.colter.dynamic.core.command.CommandPermissionRule
import top.colter.dynamic.core.data.CommandRole
import top.colter.dynamic.core.data.DynamicContent
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.ImageGridBlock
import top.colter.dynamic.core.data.ImageItem
import top.colter.dynamic.core.data.IncomingMessage
import top.colter.dynamic.core.data.IncomingMessageReference
import top.colter.dynamic.core.data.IncomingMessageSegment
import top.colter.dynamic.core.data.IncomingProcessingResult
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.Message
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.OutboundMessageKind
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.data.TextBlock
import top.colter.dynamic.core.plugin.IncomingMessagePublishRequest
import top.colter.dynamic.core.plugin.MessageSendResult
import top.colter.dynamic.core.plugin.QuotedMessageContent
import top.colter.dynamic.core.plugin.QuotedMessageRequest
import top.colter.dynamic.data.DynamicReplyConfig
import top.colter.dynamic.data.DynamicReplyPlatformTemplates
import top.colter.dynamic.data.KeywordMemoryConfig
import top.colter.dynamic.data.KeywordMemoryPolicy
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.initTestDatabase
import top.colter.dynamic.link.LinkParseService
import top.colter.dynamic.media.KeywordResponseMediaService
import top.colter.dynamic.message.OutboundMessageService
import top.colter.dynamic.repository.IncomingMessageAuditRepository
import top.colter.dynamic.repository.KeywordResponseRepository
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.MessageSinkReceiptRepository
import top.colter.dynamic.repository.SourceUpdateSnapshotRepository
import top.colter.dynamic.table.KeywordResponseEventTable
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testTargetAddress

class KeywordResponsePipelineTest {
    @Test
    fun plainTextUsesPrimaryBotAndDeduplicatesAcrossTraces() = runBlocking {
        initTestDatabase("keyword-response-pipeline")
        val target = testTargetAddress("test-platform", TargetKind.CHANNEL)
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "Live  Schedule", defaultBatches = text("schedule")))
        withPipeline { pipeline, sent ->
            pipeline.submit(target, "chat", "hi")
            pipeline.submit(target, "partial-match", "Live Schedule")
            pipeline.submit(target, "with-image", "Live  Schedule", extra = listOf(IncomingMessageSegment.Image("file.png")))
            pipeline.submit(target, "known-bot", "Live  Schedule", senderId = "bot-b")
            pipeline.submit(target, "same-message", "Live  Schedule", bot = "bot-b", trace = "secondary")
            assertTrue(sent.isEmpty())
            assertEquals(0, transaction { KeywordResponseEventTable.selectAll().count() })
            assertTrue(IncomingMessageAuditRepository.findRecent().isEmpty())

            pipeline.submit(target, "same-message", " LIVE  schedule ", trace = "selected", replyId = "platform-reply-id")
            pipeline.submit(target, "same-message", " LIVE  schedule ", trace = "retry-new-trace")
            val reply = sent.single()
            assertEquals(text("schedule"), reply.batches)
            assertEquals("bot-a", reply.targets.single().accountId)
            assertEquals("selected", reply.correlationId)
            assertEquals("platform-reply-id", reply.replyToMessageId)
            val audit = assertNotNull(IncomingMessageAuditRepository.findByTraceId("selected"))
            assertEquals(IncomingProcessingResult.SUCCEEDED, audit.processing.single().result)
            assertNull(IncomingMessageAuditRepository.findByTraceId("retry-new-trace"))
            assertEquals(1, transaction { KeywordResponseEventTable.selectAll().count() })

            pipeline.submit(target.copy(platformId = testTargetAddress("qq-official").platformId), "same-message", "Live  Schedule", trace = "other-platform")
            assertEquals(2, sent.size)
        }
    }

    @Test
    fun quotesUseOriginalDynamicContentAndSourcePlatformTemplate() = runBlocking {
        initTestDatabase("keyword-dynamic-replies")
        val target = testTargetAddress("qq-official")
        val sources = listOf("https://example.com/a.png", "https://example.com/b.png")
        val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(
            TextBlock(DynamicContent.text("first\n\nsecond")),
            ImageGridBlock(sources.map { ImageItem(MediaRef(it, MediaKind.IMAGE)) }),
        )))
        SourceUpdateSnapshotRepository.upsert("test", update)
        recordSent(target, "dynamic", OutboundMessageKind.SOURCE_UPDATE, update)
        recordSent(target, "link", OutboundMessageKind.LINK_RESULT, update)
        recordSent(target, "normal", OutboundMessageKind.NORMAL, update)
        recordSent(target, "preview", OutboundMessageKind.LINK_RESULT)
        recordSent(target, "expired", OutboundMessageKind.SOURCE_UPDATE, testDynamicUpdate(externalId = "expired-update"))
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "原文", defaultBatches = text("ordinary keyword")))
        val config = MainDynamicConfig(dynamicReplies = DynamicReplyConfig(
            platforms = listOf(DynamicReplyPlatformTemplates(update.platformId.value, textTemplate = "来源平台：{content}")),
        ))
        withPipeline(config) { pipeline, sent ->
            pipeline.submit(target, "plain", "原文")
            pipeline.submit(target, "wrong-ref", "原文", reference = quote("normal"))
            pipeline.submit(target, "preview-ref", "原图", reference = quote("preview"))
            pipeline.submit(target, "wrong-id-type", "原图", reference = IncomingMessageReference("platform-dynamic")
                .withPlatformReferenceId("platform-dynamic").withTransportId("qqbot"))
            pipeline.submit(target, "wrong-target", "原图", reference = quote("dynamic"), trace = "wrong-target", targetId = "other-group")
            assertEquals(List(2) { text("ordinary keyword") }, sent.map { it.batches })

            pipeline.submit(target, "dynamic-text", "原文", reference = quote("dynamic"))
            pipeline.submit(target, "link-images", "原图", reference = quote("link"))
            assertEquals(text("来源平台：first\n\nsecond"), sent[2].batches)
            assertEquals(sources, sent[3].batches.flatMap { it.content }.map { (it as MessageContent.Image).image.uri })

            pipeline.submit(target, "expired-ref", "原文", reference = quote("expired"))
            assertTrue(sent.last().batches.single().content.single().fallbackText.contains("已过期"))
            assertEquals(IncomingProcessingResult.FAILED, IncomingMessageAuditRepository.findByTraceId("expired-ref")?.processing?.single()?.result)
        }
    }

    @Test
    fun quotedDynamicUsesItsSendingBotEvenWhenAnotherBotIsPrimary() = runBlocking {
        initTestDatabase("keyword-quoted-secondary-bot")
        val target = testTargetAddress("qq")
        val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(TextBlock(DynamicContent.text("original")))))
        SourceUpdateSnapshotRepository.upsert("test", update)
        recordSent(target, "secondary-dynamic", OutboundMessageKind.SOURCE_UPDATE, update, bot = "bot-b")
        val reference = quote("secondary-dynamic")
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "原文", defaultBatches = text("ordinary keyword")))

        withPipeline { pipeline, sent ->
            pipeline.submit(target, "quoted", "原文", trace = "primary-observation", reference = reference)
            pipeline.submit(target, "known-bot-quote", "原文", bot = "bot-b", senderId = "bot-a", reference = reference)
            assertTrue(sent.isEmpty())

            pipeline.submit(target, "quoted", "原文", bot = "bot-b", reference = reference, replyId = "platform-event-id")
            pipeline.submit(target, "quoted", "原文", trace = "duplicate-quote", bot = "bot-b", reference = reference)

            val reply = sent.single()
            assertEquals(text("original"), reply.batches)
            assertEquals("bot-b", reply.targets.single().accountId)
            assertEquals("platform-event-id", reply.replyToMessageId)
            assertNull(IncomingMessageAuditRepository.findByTraceId("primary-observation"))
            assertNull(IncomingMessageAuditRepository.findByTraceId("duplicate-quote"))

            pipeline.submit(target, "plain", "原文")
            assertEquals(text("ordinary keyword"), sent.last().batches)
            assertEquals("bot-a", sent.last().targets.single().accountId)
        }
    }

    @Test
    fun expiredMemoryPromptOnlyAppliesToTheConversationThatSavedIt() = runBlocking {
        initTestDatabase("keyword-expired-reply")
        val target = testTargetAddress("test-platform")
        val definition = KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(
            keyword = "schedule", memory = KeywordMemoryPolicy(expiredText = "下周再来"),
        ))
        val saved = KeywordResponseRepository.putOverride(definition, target, "admin", text("old schedule"), isAdmin = true)
        KeywordResponseRepository.cleanup(saved.expiresAtEpochSeconds)
        withPipeline { pipeline, sent ->
            pipeline.submit(target.copy(externalId = "never-saved"), "no-memory", "schedule")
            pipeline.submit(target.copy(kind = TargetKind.USER), "private", "schedule")
            pipeline.submit(target, "expired", "schedule")
            assertEquals(text("下周再来"), sent.single().batches)
            KeywordResponseRepository.clearOverride("schedule", target)
            pipeline.submit(target, "cleared", "schedule")
            assertEquals(1, sent.size)
        }
    }

    @Test
    fun memoryTriggersUsePrimaryBotAndKeepTheOldValueWhenReadingFails() = runBlocking {
        initTestDatabase("keyword-memory-triggers")
        val config = MainDynamicConfig(
            command = CommandConfig(
                receiveMode = CommandReceiveMode.MENTIONED_ONLY,
                permissions = listOf(CommandPermissionRule(senderId = "admin", role = CommandRole.ADMIN)),
            ),
            keywordMemory = KeywordMemoryConfig(listOf("记忆", "记住", "save", "save as")),
        )
        val target = testTargetAddress("test-platform", TargetKind.CHANNEL)
        val request = KeywordResponseUpdateRequest(
            keyword = "Live  Schedule", aliases = listOf("Plan"), defaultBatches = text("default"), memory = KeywordMemoryPolicy(),
        )
        val definition = KeywordResponseRepository.upsert(request)
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "static", defaultBatches = text("fixed")))
        val bus = EventBus(Dispatchers.Unconfined)
        val replies = mutableListOf<Message>()
        val selector = IncomingBotAccountSelector(primaryBotAccountResolver = { "bot-a" })
        val media = KeywordResponseMediaService({ config }, createTempDirectory("keyword-command-media")) { _, _, _ ->
            throw IllegalArgumentException("图片下载失败")
        }
        var reads = 0
        val quoted = IncomingMessageReference("original")
        var quotedContent: QuotedMessageContent? = QuotedMessageContent(
            text = "saved",
            segments = listOf(IncomingMessageSegment.Text("saved"), IncomingMessageSegment.Video("video.mp4")),
        )
        val service = KeywordResponseService(
            OutboundMessageService(sendNow = { replies += it.message; MessageSendResult.sent() }), media,
        ) { quoteRequest ->
            assertEquals(quoted, quoteRequest.reference)
            assertEquals("bot-a", quoteRequest.message.botAccountId)
            reads++
            quotedContent
        }
        val pipeline = IncomingMessagePipeline(
            configProvider = { config }, linkParseService = LinkParseService(resolversProvider = { emptyList() }),
            eventBus = bus, incomingConsumerDispatcher = {}, incomingBotAccountSelector = selector, keywordResponseService = service,
        )
        try {
            pipeline.submit(target, "no-quote", "记忆Plan", senderId = "admin")
            pipeline.submit(target, "unknown", "记忆unknown", senderId = "admin", reference = quoted)
            pipeline.submit(target, "static", "记忆static", senderId = "admin", reference = quoted)
            pipeline.submit(target.copy(kind = TargetKind.USER), "private", "记忆Plan", senderId = "admin", reference = quoted)
            pipeline.submit(target, "member-denied", "记忆Live  Schedule", reference = quoted)
            pipeline.submit(target, "admin-save", "记住 Live  Schedule", trace = "secondary-save", bot = "bot-b", senderId = "admin", reference = quoted)
            assertEquals(0, reads)
            assertTrue(replies.isEmpty())
            assertEquals(listOf("member-denied"), IncomingMessageAuditRepository.findRecent().map { it.message.traceId })
            assertEquals(IncomingProcessingResult.REJECTED, IncomingMessageAuditRepository.findByTraceId("member-denied")?.processing?.single()?.result)

            pipeline.submit(target, "admin-save", "记忆Live  Schedule", senderId = "admin", reference = quoted)
            pipeline.submit(target, "admin-save", "SAVE AS Plan", trace = "different-observation", senderId = "admin", reference = quoted)
            assertEquals(1, reads)
            assertEquals(IncomingProcessingResult.SUCCEEDED, IncomingMessageAuditRepository.findByTraceId("admin-save")?.processing?.single()?.result)
            assertTrue(replies.single().batches.single().content.single().fallbackText.contains("已忽略 1 项"))
            assertEquals(text("saved"), KeywordResponseRepository.findMatch("plan", target)?.batches)

            quotedContent = null
            pipeline.submit(target, "missing-quote", "记住 Plan", senderId = "admin", reference = quoted)
            quotedContent = QuotedMessageContent(segments = listOf(IncomingMessageSegment.Image("image.png", "https://example.test/image.png")))
            pipeline.submit(target, "bad-image", "save asPLAN", senderId = "admin", reference = quoted)
            assertTrue(replies.takeLast(2).all { it.batches.single().content.single().fallbackText.contains("原内容未修改") })
            assertEquals(text("saved"), KeywordResponseRepository.findMatch("Live  Schedule", target)?.batches)

            KeywordResponseRepository.upsert(request.copy(
                id = definition.id, memory = KeywordMemoryPolicy(allowAllMembersToUpdate = true),
            ))
            quotedContent = QuotedMessageContent(text = "member update")
            pipeline.submit(target, "member-save", "Save As Plan", reference = quoted)
            assertEquals(text("member update"), KeywordResponseRepository.findMatch("Live  Schedule", target)?.batches)
            bus.subscribe(CommandListener(
                publisherLookupResolver = { null }, config = config, eventBus = bus,
                incomingBotAccountSelector = selector, keywordMediaService = media,
            ))
            val botMention = IncomingMessageSegment.Mention("bot-a")
            pipeline.submit(target, "member-forget", "/db 忘记 Plan", extra = listOf(botMention), mentions = setOf("bot-a"))
            assertEquals(text("member update"), KeywordResponseRepository.findMatch("Live  Schedule", target)?.batches)
            pipeline.submit(target, "admin-forget", "/db 忘记 Plan", senderId = "admin", extra = listOf(botMention), mentions = setOf("bot-a"))
            assertEquals(text("default"), KeywordResponseRepository.findMatch("Live  Schedule", target)?.batches)
            assertEquals(4, reads)
        } finally {
            bus.shutdown()
        }
    }

    @Test
    fun botMentionMustBeRealForBothKeywordRepliesAndMemory() = runBlocking {
        initTestDatabase("keyword-mention")
        val target = testTargetAddress("third-party", TargetKind.THREAD)
        val term = "a".repeat(160)
        val prefix = "m".repeat(40)
        val config = MainDynamicConfig(keywordMemory = KeywordMemoryConfig(listOf(prefix)))
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(
            keyword = "公告", aliases = listOf("Notice", term), requireBotMention = true, defaultBatches = text("default"),
            memory = KeywordMemoryPolicy(allowAllMembersToUpdate = true),
        ))
        var reads = 0
        withPipeline(config, quotedResolver = { reads++; QuotedMessageContent(text = "remembered") }) { pipeline, sent ->
            val quote = IncomingMessageReference("original")
            pipeline.submit(target, "plain", "Notice")
            pipeline.submit(target, "typed-at", "@bot-a Notice")
            pipeline.submit(target, "at-all", "Notice", extra = listOf(IncomingMessageSegment.Mention("all", all = true)))
            pipeline.submit(target, "at-person", "Notice", extra = listOf(IncomingMessageSegment.Mention("another-user")))
            pipeline.submit(target.copy(kind = TargetKind.USER), "private-implicit", "Notice")
            pipeline.submit(target, "memory-without-at", "$prefix $term", reference = quote)
            assertEquals(0, reads)
            assertTrue(sent.isEmpty())
            assertTrue(IncomingMessageAuditRepository.findRecent().isEmpty())

            val mention = IncomingMessageSegment.Mention("bot-b")
            pipeline.submit(target, "same", "NOTICE", trace = "primary-observation", extra = listOf(mention))
            pipeline.submit(target, "same", "NOTICE", trace = "mentioned-observation", bot = "bot-b", extra = listOf(mention))
            assertEquals("bot-b", sent.single().targets.single().accountId)
            assertEquals(text("default"), sent.single().batches)

            pipeline.submit(target, "save", "${prefix.uppercase()}   $term", bot = "bot-b", reference = quote, extra = listOf(mention))
            pipeline.submit(target, "save", "${prefix.uppercase()}   $term", trace = "duplicate", bot = "bot-b", reference = quote, extra = listOf(mention))
            assertEquals(1, reads)
            pipeline.submit(target, "query", "公告", mentions = setOf("bot-a"))
            assertEquals(text("remembered"), sent.last().batches)
            assertEquals("bot-a", sent.last().targets.single().accountId)
            assertEquals(3, sent.size)
        }
    }

    private suspend fun withPipeline(
        config: MainDynamicConfig = MainDynamicConfig(),
        quotedResolver: suspend (QuotedMessageRequest) -> QuotedMessageContent? = { null },
        block: suspend (IncomingMessagePipeline, List<Message>) -> Unit,
    ) {
        val bus = EventBus(Dispatchers.Unconfined)
        val sent = mutableListOf<Message>()
        val service = KeywordResponseService(
            OutboundMessageService(
                sendNow = {
                    assertTrue(!it.message.renderVariant.orEmpty().startsWith("dynamic-reply:"))
                    sent += it.message
                    MessageSendResult.sent()
                },
                sendAccountReply = { request, transport ->
                    assertEquals("qqbot", transport)
                    sent += request.message
                    MessageSendResult.sent()
                },
            ),
            KeywordResponseMediaService({ config }, createTempDirectory("keyword-pipeline-media")),
            quotedResolver,
        )
        try {
            block(IncomingMessagePipeline(
                configProvider = { config }, linkParseService = LinkParseService(resolversProvider = { emptyList() }),
                eventBus = bus, incomingConsumerDispatcher = {}, keywordResponseService = service,
                incomingBotAccountSelector = IncomingBotAccountSelector(
                    primaryBotAccountResolver = { "bot-a" }, knownBotAccountIdsResolver = { setOf("bot-a", "bot-b") },
                ),
            ), sent)
        } finally {
            bus.shutdown()
        }
    }

    private suspend fun IncomingMessagePipeline.submit(
        target: TargetAddress, messageId: String, text: String,
        trace: String = messageId, bot: String = "bot-a", senderId: String = "user", replyId: String = messageId,
        reference: IncomingMessageReference? = null, extra: List<IncomingMessageSegment> = emptyList(),
        targetId: String = target.externalId,
        mentions: Set<String> = emptySet(),
    ) {
        handle("gateway", IncomingMessagePublishRequest(
            IncomingMessage(
                platformId = target.platformId, target = target.copy(externalId = targetId, accountId = bot), senderId = senderId,
                botAccountId = bot, messageId = messageId, replyTo = reference, text = text,
                segments = listOf(IncomingMessageSegment.Text(text)) + extra, mentions = mentions,
            ), traceId = trace, replyToMessageId = replyId,
        ))
    }

    private fun recordSent(target: TargetAddress, id: String, kind: OutboundMessageKind, update: SourceUpdate? = null, bot: String = "bot-a") {
        val message = Message(id, 1, sourceUpdateKey = update?.key, kind = kind, targets = listOf(target), batches = text("rendered preview"))
        val delivery = MessageDeliveryRepository.enqueue(message).newDeliveries.single()
        MessageSinkReceiptRepository.recordSent(delivery, message, listOf(
            MessageSendResult.receiptWithPlatformReference("platform-$id", "REFIDX_$id", sinkAccountId = bot, sinkTransportId = "qqbot"),
        ))
    }

    private fun quote(id: String) = IncomingMessageReference("REFIDX_$id").withPlatformReferenceId("REFIDX_$id").withTransportId("qqbot")
    private fun text(value: String) = listOf(MessageBatch(listOf(MessageContent.Text(value))))
}
