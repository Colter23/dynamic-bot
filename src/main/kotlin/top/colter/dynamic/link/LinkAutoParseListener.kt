package top.colter.dynamic.link

import top.colter.dynamic.LinkParseTriggerMode
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.data.CommandStatus
import top.colter.dynamic.core.data.CommandTarget
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.tools.loggerFor
import top.colter.dynamic.event.CommandResultEvent
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.event.IncomingTextMessageEvent
import top.colter.dynamic.event.Listener
import top.colter.dynamic.incoming.IncomingBotAccountSelector
import top.colter.dynamic.repository.LinkParseTargetConfigRepository
import top.colter.dynamic.util.displayValue
import kotlin.math.roundToLong

private val autoParseLogger = loggerFor<LinkAutoParseListener>()

internal class LinkAutoParseListener(
    private val configProvider: () -> MainDynamicConfig,
    private val linkParseService: LinkParseService,
    private val eventBus: EventBus = EventBus(),
    private val dedupe: LinkParseDedupe = LinkParseDedupe(),
    private val progressMessenger: LinkParseProgressMessenger = NoopLinkParseProgressMessenger,
    private val incomingBotAccountSelector: IncomingBotAccountSelector = IncomingBotAccountSelector(),
) : Listener<IncomingTextMessageEvent> {
    override suspend fun onMessage(event: IncomingTextMessageEvent) {
        val config = configProvider()
        val linkParsing = config.linkParsing
        if (!linkParsing.autoParseEnabled) return
        val hasSupportedCandidate = event.hasSupportedLinks
        if (!hasSupportedCandidate) return
        when (autoParseRejection(event)) {
            AutoParseRejection.KNOWN_BOT_SENDER -> {
                logKnownBotSenderBlocked(event)
                return
            }
            AutoParseRejection.NON_CANONICAL_BOT -> {
                logBotBlocked(event)
                return
            }
            null -> Unit
        }

        val targetConfig = LinkParseTargetConfigRepository.findEffectiveByAddress(event.context.target)
        val defaultMode = targetConfig?.triggerMode ?: linkParsing.fallbackTriggerMode
        val linkUrls = event.linkUrls.ifEmpty { LinkUrlExtractor.extract(event.rawText) }
        val resolverFilter: (top.colter.dynamic.core.link.LinkResolver) -> Boolean
        val autoDedupe: LinkParseDedupe?
        val shouldDedupe: (top.colter.dynamic.core.link.ParsedLink) -> Boolean

        if (targetConfig == null || targetConfig.platformTriggerModes.isEmpty()) {
            if (!defaultMode.allows(event)) {
                logTriggerBlocked(event, defaultMode)
                return
            }
            resolverFilter = { true }
            autoDedupe = dedupe.takeIf { defaultMode == LinkParseTriggerMode.ALWAYS }
            shouldDedupe = { true }
        } else {
            val modeForPlatform: (String) -> LinkParseTriggerMode = { platformId ->
                targetConfig.effectiveTriggerMode(platformId, linkParsing.fallbackTriggerMode)
            }
            val matchedPlatforms = linkParseService.matchedResolverPlatformIds(linkUrls, linkParsing.maxLinksPerMessage)
            if (matchedPlatforms.isEmpty()) {
                if (!defaultMode.allows(event)) {
                    logTriggerBlocked(event, defaultMode)
                    return
                }
            } else {
                val (allowedPlatforms, blockedPlatforms) = matchedPlatforms.partition { platformId ->
                    modeForPlatform(platformId).allows(event)
                }
                blockedPlatforms.forEach { platformId ->
                    logPlatformTriggerBlocked(event, platformId, modeForPlatform(platformId))
                }
                if (allowedPlatforms.isEmpty()) {
                    return
                }
            }
            resolverFilter = { resolver -> modeForPlatform(resolver.platformId.value).allows(event) }
            autoDedupe = dedupe
            shouldDedupe = { parsedLink -> modeForPlatform(parsedLink.platformId.value) == LinkParseTriggerMode.ALWAYS }
        }

        var progressReceipt: LinkParseProgressReceipt? = null
        var result: LinkParseBatchResult? = null
        suspend fun sendProgressOnce() {
            if (progressReceipt == null && linkParsing.progressReply.text.isNotBlank()) {
                progressReceipt = progressMessenger.send(event, linkParsing.progressReply)
            }
        }
        val finalResult = try {
            sendProgressOnce()
            linkParseService.parseAndDispatch(
                urls = linkUrls,
                context = event.context,
                maxLinks = linkParsing.maxLinksPerMessage,
                dedupe = autoDedupe,
                dedupeTtlMs = if (autoDedupe == null) {
                    0
                } else {
                    secondsToMillis(linkParsing.autoDedupeTtlSeconds, minimumMillis = 0)
                },
                inReplyTo = event.replyToMessageId,
                correlationId = event.traceId,
                onForwardingStarted = {
                    sendProgressOnce()
                },
                resolverFilter = resolverFilter,
                shouldDedupe = shouldDedupe,
            ).also { result = it }
        } finally {
            if (linkParsing.progressReply.recallOnComplete || result?.hasForwarded != true) {
                progressReceipt?.let { progressMessenger.recall(it) }
            }
        }

        val hasFailedSupportedLink = (hasSupportedCandidate && !finalResult.hasSupportedLinks) ||
            finalResult.failures.isNotEmpty()
        val shouldReplyFailure = hasFailedSupportedLink
        if (shouldReplyFailure) {
            when {
                finalResult.disabledReason != null -> reply(event, "链接解析失败：${finalResult.disabledReason}", CommandStatus.FAILED)
                hasSupportedCandidate && !finalResult.hasSupportedLinks -> {
                    reply(event, "链接解析失败：无法获取链接信息，请检查链接是否正确或稍后再试。", CommandStatus.FAILED)
                }
                !finalResult.hasSupportedLinks -> reply(event, "未找到支持的链接", CommandStatus.FAILED)
                finalResult.failures.isNotEmpty() && !finalResult.hasForwarded -> {
                    reply(event, "链接解析失败：${finalResult.failureSummary.ifBlank { "没有链接成功解析" }}", CommandStatus.FAILED)
                }
                finalResult.failures.isNotEmpty() -> {
                    reply(event, "部分链接解析失败：${finalResult.failureSummary}", CommandStatus.SUCCESS)
                }
            }
        }
        logForwardResult(event, finalResult)
    }

    private suspend fun reply(event: IncomingTextMessageEvent, message: String, status: CommandStatus) {
        CommandResultEvent(
            sourcePlugin = LINK_PARSE_EVENT_SOURCE,
            target = CommandTarget(
                address = event.context.target.withPreferredAccount(event.context.botAccountId),
                senderId = event.context.senderId,
            ),
            chain = listOf(MessageBatch(listOf(MessageContent.Text(message)))),
            inReplyTo = event.replyToMessageId,
            traceId = event.traceId,
            status = status,
            errorMessage = if (status == CommandStatus.FAILED) message else null,
        ).let { eventBus.dispatch(it) }
    }

    private fun secondsToMillis(seconds: Double, minimumMillis: Long): Long {
        if (seconds <= 0.0 && minimumMillis <= 0) return 0
        return (seconds * 1_000.0).roundToLong().coerceAtLeast(minimumMillis)
    }

    private fun LinkParseTriggerMode.allows(event: IncomingTextMessageEvent): Boolean {
        return when (this) {
            LinkParseTriggerMode.DISABLED -> false
            LinkParseTriggerMode.ALWAYS -> true
            LinkParseTriggerMode.MENTION_ONLY -> event.context.mentionsBot()
        }
    }

    private suspend fun autoParseRejection(event: IncomingTextMessageEvent): AutoParseRejection? {
        if (incomingBotAccountSelector.isKnownBotSender(event.context)) {
            return AutoParseRejection.KNOWN_BOT_SENDER
        }
        if (!incomingBotAccountSelector.select(event.context).acceptsCanonical()) {
            return AutoParseRejection.NON_CANONICAL_BOT
        }
        return null
    }

    private fun logKnownBotSenderBlocked(event: IncomingTextMessageEvent) {
        val context = event.context
        autoParseLogger.debug {
            "链接自动解析未触发：消息发送者是已知 Bot target=${context.target.displayValue()} senderId=${context.senderId} botAccountId=${context.botAccountId ?: "未知"}"
        }
    }

    private fun logBotBlocked(event: IncomingTextMessageEvent) {
        val context = event.context
        autoParseLogger.debug {
            "链接自动解析未触发：当前 Bot 不是主 Bot 且未被 @ target=${context.target.displayValue()} botAccountId=${context.botAccountId ?: "未知"} mentionedAccountIds=${context.mentionedAccountIds.joinToString(",").ifBlank { "无" }}"
        }
    }

    private fun logTriggerBlocked(event: IncomingTextMessageEvent, triggerMode: LinkParseTriggerMode) {
        val context = event.context
        when (triggerMode) {
            LinkParseTriggerMode.DISABLED -> autoParseLogger.debug {
                "链接自动解析未触发：当前消息目标已关闭链接解析 target=${context.target.displayValue()}"
            }
            LinkParseTriggerMode.MENTION_ONLY -> autoParseLogger.debug {
                "链接自动解析未触发：需要在同一条消息中 @ 当前 bot target=${context.target.displayValue()} botAccountId=${context.botAccountId ?: "未知"} mentionedAccountIds=${context.mentionedAccountIds.joinToString(",").ifBlank { "无" }}"
            }
            LinkParseTriggerMode.ALWAYS -> Unit
        }
    }

    private fun logPlatformTriggerBlocked(
        event: IncomingTextMessageEvent,
        platformId: String,
        triggerMode: LinkParseTriggerMode,
    ) {
        val context = event.context
        when (triggerMode) {
            LinkParseTriggerMode.DISABLED -> autoParseLogger.debug {
                "链接自动解析未触发：当前消息目标已关闭该插件链接解析 target=${context.target.displayValue()} platform=$platformId"
            }
            LinkParseTriggerMode.MENTION_ONLY -> autoParseLogger.debug {
                "链接自动解析未触发：该插件需要在同一条消息中 @ 当前 bot target=${context.target.displayValue()} platform=$platformId botAccountId=${context.botAccountId ?: "未知"} mentionedAccountIds=${context.mentionedAccountIds.joinToString(",").ifBlank { "无" }}"
            }
            LinkParseTriggerMode.ALWAYS -> Unit
        }
    }

    private fun logForwardResult(event: IncomingTextMessageEvent, result: LinkParseBatchResult) {
        val target = event.context.target.displayValue()
        result.items.forEach { item ->
            when (item) {
                is LinkParseItemResult.Forwarded -> autoParseLogger.info {
                    "链接自动解析已提交：target=$target，platform=${item.parsedLink.platformId.value}，kind=${item.parsedLink.kind}，id=${item.parsedLink.targetId}，deliveryCount=${item.deliveryCount}"
                }
                is LinkParseItemResult.Duplicate -> autoParseLogger.debug {
                    "链接自动解析跳过重复链接：target=$target，platform=${item.parsedLink.platformId.value}，kind=${item.parsedLink.kind}，id=${item.parsedLink.targetId}"
                }
                is LinkParseItemResult.Failed -> autoParseLogger.warn {
                    "链接自动解析失败：target=$target，platform=${item.parsedLink.platformId.value}，kind=${item.parsedLink.kind}，id=${item.parsedLink.targetId}，原因=${item.reason}"
                }
            }
        }
        if (result.disabledReason != null) {
            autoParseLogger.warn {
                "链接自动解析失败：target=$target，原因=${result.disabledReason}"
            }
        } else if (!result.hasSupportedLinks) {
            autoParseLogger.debug {
                "链接自动解析未找到支持的链接：target=$target"
            }
        }
    }

    private fun top.colter.dynamic.core.data.CommandContext.mentionsBot(): Boolean {
        val botId = botAccountId?.trim()?.takeIf { it.isNotBlank() } ?: return false
        return mentionedAccountIds.any { it == botId }
    }

    private fun top.colter.dynamic.core.data.TargetAddress.withPreferredAccount(
        accountId: String?,
    ): top.colter.dynamic.core.data.TargetAddress {
        val normalized = accountId?.trim()?.takeIf { it.isNotBlank() } ?: return this
        return copy(accountId = normalized)
    }

    private enum class AutoParseRejection {
        KNOWN_BOT_SENDER,
        NON_CANONICAL_BOT,
    }
}
