package top.colter.dynamic.incoming

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.command.CommandPermissionResolver
import top.colter.dynamic.core.data.CommandRole
import top.colter.dynamic.core.data.DynamicBlock
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.ImageGridBlock
import top.colter.dynamic.core.data.IncomingMessage
import top.colter.dynamic.core.data.IncomingMessageReference
import top.colter.dynamic.core.data.IncomingMessageSegment
import top.colter.dynamic.core.data.IncomingProcessingResult
import top.colter.dynamic.core.data.IncomingProcessingStage
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MessageDeliveryPolicy
import top.colter.dynamic.core.data.MessageRecordPolicy
import top.colter.dynamic.core.data.OutboundMessageKind
import top.colter.dynamic.core.data.RepostBlock
import top.colter.dynamic.core.data.SourceEventType
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.data.TextBlock
import top.colter.dynamic.core.data.UpdateKey
import top.colter.dynamic.core.plugin.IncomingMessageDispatchContext
import top.colter.dynamic.core.plugin.OutboundMessagePublishRequest
import top.colter.dynamic.core.plugin.QuotedMessageContent
import top.colter.dynamic.core.plugin.QuotedMessageRequest
import top.colter.dynamic.core.tools.loggerFor
import top.colter.dynamic.data.DynamicReplyConfig
import top.colter.dynamic.data.KeywordMemoryExpiry
import top.colter.dynamic.data.KeywordResponseDefinition
import top.colter.dynamic.data.normalizeKeyword
import top.colter.dynamic.data.supportsKeywordMemory
import top.colter.dynamic.media.KeywordResponseMediaService
import top.colter.dynamic.message.OutboundMessageService
import top.colter.dynamic.repository.IncomingMessageAuditRepository
import top.colter.dynamic.repository.IncomingProcessingWriteRequest
import top.colter.dynamic.repository.KeywordResponseMatch
import top.colter.dynamic.repository.KeywordResponseRepository
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.MessageSinkReceiptRepository
import top.colter.dynamic.repository.SourceUpdateSnapshotRepository
import top.colter.dynamic.template.MessageTemplateEngine
import top.colter.dynamic.template.TemplateSender
import top.colter.dynamic.util.formatTime

internal sealed interface KeywordReply {
    val handlerId: String

    data class Defined(val match: KeywordResponseMatch) : KeywordReply {
        override val handlerId: String = "keyword:${match.definition.id}"
    }

    data class Dynamic(
        val key: UpdateKey,
        val action: DynamicReplyAction,
        val template: String,
        val sendingBotAccountId: String,
        val transportId: String,
    ) : KeywordReply {
        override val handlerId: String = "dynamic-reply:${action.name.lowercase()}"
    }

    data class Remember(
        val definition: KeywordResponseDefinition,
        val keyword: String,
        val reference: IncomingMessageReference,
        val botMentioned: Boolean,
    ) : KeywordReply {
        override val handlerId: String = "keyword-memory:${definition.id}"
    }
}

internal enum class DynamicReplyAction(val label: String, val defaultTemplate: String) {
    TEXT("原文", "{content}"), IMAGES("原图", "{images}")
}

internal class KeywordResponseService(
    private val outbound: OutboundMessageService,
    private val media: KeywordResponseMediaService,
    private val quotedResolver: suspend (QuotedMessageRequest) -> QuotedMessageContent? = { null },
) {
    fun match(message: IncomingMessage, config: MainDynamicConfig): KeywordReply? {
        val input = message.keywordInput() ?: return null
        val reference = message.quotedReference()
        if (reference != null) {
            if (input.text.length <= 160) {
                config.dynamicReplies.actionFor(input.text)?.let { action ->
                    findDynamicReply(message, config.dynamicReplies, action)?.let { return it }
                }
            }
            if (message.target.kind.supportsKeywordMemory) {
                val keyword = config.keywordMemory.keywordFrom(input.text)
                if (keyword != null) {
                    val definition = KeywordResponseRepository.findMemoryDefinition(keyword, message.target, input.botMentioned)
                    if (definition != null) return KeywordReply.Remember(definition, keyword, reference, input.botMentioned)
                }
            }
        }
        return input.text.takeIf { it.length <= 160 }
            ?.let { KeywordResponseRepository.findMatch(it, message.target, botMentioned = input.botMentioned) }
            ?.let(KeywordReply::Defined)
    }

    private fun findDynamicReply(message: IncomingMessage, config: DynamicReplyConfig, action: DynamicReplyAction): KeywordReply.Dynamic? {
        if (message.keywordReceivingBotAccountId() == null) return null
        val receipt = MessageSinkReceiptRepository.findByIncomingReply(message)
            ?: MessageSinkReceiptRepository.findUnambiguousReplyInTransport(message) ?: return null
        val sendingBot = receipt.sinkAccountId?.takeIf(String::isNotBlank) ?: return null
        val transport = receipt.transportId.takeIf(String::isNotBlank) ?: return null
        val key = receipt.sourceUpdateKey?.takeIf { it.eventType == SourceEventType.DYNAMIC_CREATED } ?: return null
        val delivery = MessageDeliveryRepository.findById(receipt.deliveryId) ?: return null
        if (delivery.sourceUpdateKey != key || delivery.messageKind !in DYNAMIC_MESSAGE_KINDS) return null
        val platform = config.platforms.firstOrNull { it.platformId.trim().equals(key.platformId.value, ignoreCase = true) }
        val template = when (action) {
            DynamicReplyAction.TEXT -> platform?.textTemplate?.takeIf(String::isNotBlank) ?: config.textTemplate
            DynamicReplyAction.IMAGES -> platform?.imageTemplate?.takeIf(String::isNotBlank) ?: config.imageTemplate
        }
        return KeywordReply.Dynamic(key, action, template.ifBlank { action.defaultTemplate }, sendingBot, transport)
    }

    suspend fun respond(context: IncomingMessageDispatchContext, reply: KeywordReply, config: MainDynamicConfig) {
        val start = System.nanoTime()
        var error: String? = null
        val result = try {
            when (reply) {
                is KeywordReply.Defined -> {
                    val batches = reply.match.batches
                    val expiredText = reply.match.definition.memory?.expiredText.orEmpty()
                    when {
                        batches != null -> media.withMaterialized(batches) { publish(context, reply, it) }.asProcessingResult()
                        reply.match.expired && expiredText.isNotBlank() -> publish(context, reply, textBatches(expiredText)).asProcessingResult()
                        else -> IncomingProcessingResult.IGNORED
                    }
                }
                is KeywordReply.Dynamic -> {
                    val update = SourceUpdateSnapshotRepository.findUpdate(reply.key)
                    if (update == null) {
                        error = "关联的动态快照已过期"
                        publish(context, reply, textBatches("这条动态的关联内容已过期，无法获取${reply.action.label}。"))
                        IncomingProcessingResult.FAILED
                    } else {
                        val batches = renderDynamic(update, reply).ifEmpty { textBatches("这条动态没有可发送的${reply.action.label}。") }
                        publish(context, reply, batches).asProcessingResult()
                    }
                }
                is KeywordReply.Remember -> {
                    val outcome = remember(context, reply, config)
                    error = outcome.error
                    outcome.result
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = "关键词回复处理失败：${failure.javaClass.simpleName}"
            logger.warn { "$error，traceId=${context.traceId}" }
            IncomingProcessingResult.FAILED
        }
        runCatching {
            IncomingMessageAuditRepository.recordProcessing(
                IncomingProcessingWriteRequest(
                    traceId = context.traceId,
                    stage = IncomingProcessingStage.PLUGIN_CONSUMER,
                    handlerId = reply.handlerId,
                    result = result,
                    errorMessage = error ?: "关键词出站发送失败".takeIf { result == IncomingProcessingResult.FAILED },
                    durationMs = (System.nanoTime() - start) / 1_000_000,
                ),
            )
        }.onFailure { logger.warn(it) { "写入关键词处理审计失败：traceId=${context.traceId}" } }
    }

    private suspend fun remember(
        context: IncomingMessageDispatchContext,
        reply: KeywordReply.Remember,
        config: MainDynamicConfig,
    ): MemoryOutcome {
        val policy = checkNotNull(reply.definition.memory)
        val isAdmin = CommandPermissionResolver(config.command.permissions)
            .resolve(context.commandContext, commandPath = listOf("remember"), defaultRole = CommandRole.NONE)
            .satisfies(CommandRole.ADMIN)
        if (!isAdmin && !policy.allowAllMembersToUpdate) {
            return MemoryOutcome(IncomingProcessingResult.REJECTED, "仅项目管理员可更新该关键词")
        }

        suspend fun fail(reason: String): MemoryOutcome {
            publish(context, reply, textBatches("记忆失败：$reason，原内容未修改。"))
            return MemoryOutcome(IncomingProcessingResult.FAILED, reason)
        }
        val quoted = try {
            quotedResolver(QuotedMessageRequest(context.message, reply.reference))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return fail("无法读取被引用的消息")

        var ignored = 0
        val saved = try {
            val content = buildList {
                for (segment in quoted.segments.ifEmpty { listOf(IncomingMessageSegment.Text(quoted.text)) }) {
                    when (segment) {
                        is IncomingMessageSegment.Text -> if (segment.text.isNotEmpty()) add(MessageContent.Text(segment.text))
                        is IncomingMessageSegment.Image -> {
                            val uri = segment.url?.trim()?.takeIf(String::isNotBlank)
                                ?: throw IllegalArgumentException("引用图片缺少可下载地址")
                            add(MessageContent.Image("", MediaRef(uri, MediaKind.IMAGE)))
                        }
                        is IncomingMessageSegment.Reply -> Unit
                        else -> ignored++
                    }
                }
            }
            if (content.none { it !is MessageContent.Text || it.fallbackText.isNotBlank() }) {
                return fail("引用消息没有可保存的文字或图片")
            }
            media.saveOverride(
                definition = reply.definition,
                target = context.message.target,
                editorId = context.message.senderId,
                batches = listOf(MessageBatch(content)),
                isAdmin = isAdmin,
                matchedKeyword = reply.keyword,
                botMentioned = reply.botMentioned,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IllegalArgumentException) {
            return fail(error.message ?: "无法保存引用内容")
        } catch (_: Exception) {
            return fail("无法保存引用内容")
        }
        val zone = (policy.expiry as? KeywordMemoryExpiry.Weekly)?.let { ZoneId.of(it.zoneId) } ?: ZoneId.systemDefault()
        val expires = EXPIRY_DISPLAY.format(Instant.ofEpochSecond(saved.expiresAtEpochSeconds).atZone(zone))
        val message = buildString {
            append("已记住「${reply.definition.keyword}」，将在 $expires 到期。")
            if (ignored > 0) append("已忽略 $ignored 项不支持的内容。")
        }
        val sent = publish(context, reply, textBatches(message))
        return MemoryOutcome(IncomingProcessingResult.SUCCEEDED, if (sent) null else "已保存记忆，但确认消息未完全发出")
    }

    private data class MemoryOutcome(val result: IncomingProcessingResult, val error: String? = null)

    private fun renderDynamic(update: SourceUpdate, reply: KeywordReply.Dynamic): List<MessageBatch> {
        val blocks = collectDynamicBlocks(update)
        val original = when (reply.action) {
            DynamicReplyAction.TEXT -> blocks.filterIsInstance<TextBlock>()
                .map { it.content.plainText }.filter(String::isNotBlank).joinToString("\n")
                .takeIf(String::isNotBlank)?.let { listOf(MessageContent.Text(it)) }.orEmpty()
            DynamicReplyAction.IMAGES -> blocks.filterIsInstance<ImageGridBlock>().flatMap { block ->
                block.images.map { MessageContent.Image("", it.image, it.alt) }
            }
        }
        if (original.isEmpty()) return emptyList()
        return MessageTemplateEngine.render(
            MessageTemplateEngine.compile(reply.template).steps,
            TemplateSender(update.publisher.externalId, update.publisher.name, time = update.occurredAtEpochSeconds),
            resolve = { field, _ ->
                when (field) {
                    "content" -> original.takeIf { reply.action == DynamicReplyAction.TEXT }
                    "images" -> original.takeIf { reply.action == DynamicReplyAction.IMAGES }
                    "name" -> listOf(MessageContent.Text(update.publisher.name))
                    "link", "url" -> update.link?.let { listOf(MessageContent.Text(it)) }
                    "time" -> listOf(MessageContent.Text(update.occurredAtEpochSeconds.formatTime()))
                    else -> null
                }
            },
        )
    }

    private suspend fun publish(context: IncomingMessageDispatchContext, reply: KeywordReply, batches: List<MessageBatch>): Boolean {
        val target = context.message.target
        val accountId = if (reply is KeywordReply.Dynamic) reply.sendingBotAccountId else context.message.keywordReceivingBotAccountId()
        val request = OutboundMessagePublishRequest(
            sourcePlugin = "keyword-replies",
            targets = listOf(target.copy(accountId = accountId)),
            batches = batches,
            renderVariant = reply.handlerId,
            kind = OutboundMessageKind.INTERACTION_REPLY,
            recordPolicy = MessageRecordPolicy.Transient(),
            replyToMessageId = context.replyToMessageId.takeIf(String::isNotBlank),
            correlationId = context.traceId,
            deliveryPolicy = MessageDeliveryPolicy(requireActiveTarget = false),
        )
        return if (reply is KeywordReply.Dynamic) outbound.publishAccountReply(request, reply.transportId).accepted
        else outbound.publish(request).accepted
    }

    private companion object {
        val logger = loggerFor<KeywordResponseService>()
        val EXPIRY_DISPLAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss VV")
        val DYNAMIC_MESSAGE_KINDS = setOf(OutboundMessageKind.SOURCE_UPDATE, OutboundMessageKind.LINK_RESULT)
    }
}

private data class KeywordInput(val text: String, val botMentioned: Boolean)

internal fun IncomingMessage.keywordReceivingBotAccountId(): String? =
    botAccountId?.trim()?.takeIf(String::isNotBlank) ?: target.accountId?.trim()?.takeIf(String::isNotBlank)

private fun IncomingMessage.keywordInput(): KeywordInput? {
    val botId = botAccountId?.trim()?.takeIf(String::isNotEmpty)
    var mentioned = false
    for (accountId in mentions) {
        if (botId == null || accountId.trim() != botId) return null
        mentioned = true
    }
    val singleText = segments.singleOrNull() as? IncomingMessageSegment.Text
    val value = when {
        segments.isEmpty() -> text
        singleText != null -> singleText.text
        else -> buildString {
            for (segment in segments) {
                when (segment) {
                    is IncomingMessageSegment.Text -> append(segment.text)
                    is IncomingMessageSegment.Reply -> Unit
                    is IncomingMessageSegment.Mention -> {
                        if (segment.all || botId == null || segment.targetId.trim() != botId) return null
                        mentioned = true
                    }
                    else -> return null
                }
            }
        }
    }
    return value.trim().takeIf(String::isNotEmpty)?.let { KeywordInput(it, mentioned) }
}

private fun DynamicReplyConfig.actionFor(keyword: String): DynamicReplyAction? {
    val normalized = normalizeKeyword(keyword)
    return when {
        textTriggers.any { normalizeKeyword(it) == normalized } -> DynamicReplyAction.TEXT
        imageTriggers.any { normalizeKeyword(it) == normalized } -> DynamicReplyAction.IMAGES
        else -> null
    }
}

private fun collectDynamicBlocks(update: SourceUpdate): List<DynamicBlock> = buildList {
    val visited = mutableSetOf<UpdateKey>()
    fun collect(current: SourceUpdate) {
        if (!visited.add(current.key)) return
        (current.payload as? DynamicPayload)?.blocks?.forEach { block ->
            if (block is RepostBlock) block.embedded?.let(::collect) else add(block)
        }
    }
    collect(update)
}

private fun Boolean.asProcessingResult(): IncomingProcessingResult =
    if (this) IncomingProcessingResult.SUCCEEDED else IncomingProcessingResult.FAILED

private fun textBatches(text: String): List<MessageBatch> = listOf(MessageBatch(listOf(MessageContent.Text(text))))
