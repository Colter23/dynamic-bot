package top.colter.dynamic.listener

import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.plugin.MessageFormatProvider
import top.colter.dynamic.core.plugin.MessageSendRequest
import top.colter.dynamic.core.plugin.MessageSendResult
import top.colter.dynamic.core.plugin.MessageSinkPlugin

/** 降级只移除格式和操作，不再解析已经填入外部数据的备用文字。 */
internal fun MessageSendRequest.withMessageFormatFallback(sink: MessageSinkPlugin): MessageSendRequest {
    if (batches.none { it.format != null || it.content.any { content -> content is MessageContent.Forward } }) return this
    val provider = sink as? MessageFormatProvider
    val supported = provider?.supportedMessageFormatIds.orEmpty()
    val formats = provider?.providedMessageFormats.orEmpty()
    fun adapt(batch: MessageBatch, inForward: Boolean = false): MessageBatch? {
        val format = batch.format?.takeIf { it in supported }
        val fallback = format != batch.format
        // 以本次实际发送的格式为准，包括手写模板和推送时自动追加的通知。
        val allowMention = !inForward && (format == null || formats.any { it.id == format && it.allowMentionAll })
        if (!fallback && batch.content.none { it is MessageContent.Forward || !allowMention && it is MessageContent.MentionAll }) return batch
        val content = batch.content.mapNotNull { item ->
            when {
                !allowMention && item is MessageContent.MentionAll -> null
                fallback && item is MessageContent.Text -> MessageContent.Text(item.fallbackText)
                item is MessageContent.Forward -> {
                    val nodes = item.nodes.mapNotNull { node ->
                        val parts = node.batches.mapNotNull { adapt(it, inForward = true) }
                        if (parts.isEmpty()) null else node.copy(batches = parts)
                    }
                    if (nodes.isEmpty()) null else item.copy(nodes = nodes)
                }
                else -> item
            }
        }
        if (content.all { it is MessageContent.Text && it.fallbackText.isBlank() }) return null
        return MessageBatch(content, format)
    }
    val adapted = batches.mapNotNull { adapt(it) }
    return if (adapted == batches) this else copy(message = message.copy(batches = adapted))
}

internal fun MessageSendRequest.emptyContentFailure(): MessageSendResult? =
    if (batches.isNotEmpty()) null else MessageSendResult.failed(
        "当前消息格式下没有可发送的内容", retryable = false, routeFailure = false,
    )
