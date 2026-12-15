package top.colter.dynamic.repository

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import top.colter.dynamic.core.data.IncomingMessage
import top.colter.dynamic.core.data.Message
import top.colter.dynamic.core.data.PlatformId
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.data.UpdateKey
import top.colter.dynamic.core.plugin.MessageSinkSendReceipt
import top.colter.dynamic.core.tools.nowInstant
import top.colter.dynamic.table.MessageSinkReceiptTable

public data class MessageSinkReceipt(
    val id: Int,
    val transportId: String,
    val platformId: PlatformId,
    val target: TargetAddress,
    val sinkMessageId: String,
    val platformReferenceId: String? = null,
    val sinkRouteId: String? = null,
    val sinkAccountId: String? = null,
    val recallable: Boolean = true,
    val deliveryId: Int,
    val messageId: String,
    val sourceUpdateKey: UpdateKey? = null,
    val renderVariant: String? = null,
    val createdAtEpochSeconds: Long,
)

public object MessageSinkReceiptRepository {
    public fun recordSent(
        delivery: top.colter.dynamic.core.data.MessageDelivery,
        message: Message,
        receipts: List<MessageSinkSendReceipt>,
    ): Int {
        val normalizedReceipts = receipts
            .mapNotNull { receipt ->
                val sinkMessageId = receipt.sinkMessageId.normalized() ?: return@mapNotNull null
                receipt.copy(sinkMessageId = sinkMessageId).withPlatformReference(receipt.platformReferenceId)
            }
            .distinctBy { receipt ->
                listOf(
                    receipt.sinkTransportId.orEmpty(),
                    receipt.target?.stableValue().orEmpty(),
                    receipt.sinkAccountId.orEmpty(),
                    receipt.sinkMessageId,
                ).joinToString("\u001F")
            }
        if (normalizedReceipts.isEmpty()) return 0

        val createdAt = nowInstant()
        return transaction {
            normalizedReceipts.sumOf { receipt ->
                val target = receipt.target ?: delivery.target
                val transportId = receipt.sinkTransportId.normalized().orEmpty()
                val sinkRouteId = receipt.sinkRouteId.normalized()
                val sinkAccountId = receipt.sinkAccountId.normalized()
                val sinkAccountKey = sinkAccountId.orEmpty()
                MessageSinkReceiptTable.insertIgnore {
                    it[MessageSinkReceiptTable.transportId] = transportId
                    it[MessageSinkReceiptTable.platformId] = target.platformId.value
                    it[MessageSinkReceiptTable.targetKind] = target.kind
                    it[MessageSinkReceiptTable.targetId] = target.externalId
                    it[MessageSinkReceiptTable.targetKey] = target.stableValue()
                    it[MessageSinkReceiptTable.scopeId] = target.scopeId
                    it[MessageSinkReceiptTable.threadId] = target.threadId
                    it[MessageSinkReceiptTable.targetAccountId] = target.accountId
                    it[MessageSinkReceiptTable.sinkMessageId] = receipt.sinkMessageId
                    it[MessageSinkReceiptTable.platformReferenceId] = receipt.platformReferenceId.normalized()
                    it[MessageSinkReceiptTable.sinkRouteId] = sinkRouteId
                    it[MessageSinkReceiptTable.sinkAccountId] = sinkAccountId
                    it[MessageSinkReceiptTable.sinkAccountKey] = sinkAccountKey
                    it[MessageSinkReceiptTable.recallable] = receipt.recallable
                    it[MessageSinkReceiptTable.deliveryId] = delivery.id
                    it[MessageSinkReceiptTable.messageId] = message.id
                    it[MessageSinkReceiptTable.sourceUpdateKey] = message.sourceUpdateKey
                    it[MessageSinkReceiptTable.renderVariant] = message.renderVariant
                    it[MessageSinkReceiptTable.createdAt] = createdAt
                }.insertedCount
            }
        }
    }

    public fun recordSent(
        delivery: top.colter.dynamic.core.data.MessageDelivery,
        message: Message,
        result: top.colter.dynamic.core.plugin.MessageSendResult.Sent,
    ): Int = recordSent(delivery, message, result.receipts)

    public fun findByIncomingReply(message: IncomingMessage): MessageSinkReceipt? {
        val reply = message.quotedReference() ?: return null
        return findByPlatformMessage(
            platformId = message.platformId,
            target = message.target,
            sinkMessageId = reply.messageId,
            sinkAccountId = message.botAccountId.normalized() ?: message.target.accountId,
            platformReferenceId = reply.platformReferenceId,
            transportId = reply.transportId,
        )
    }

    // Only identifies a possible owner in the same transport; callers must not reply on its behalf.
    internal fun findUnambiguousReplyInTransport(message: IncomingMessage): MessageSinkReceipt? {
        val reply = message.quotedReference() ?: return null
        val transport = reply.transportId.normalized() ?: return null
        val messageId = reply.messageId.normalized() ?: return null
        return findMatchingReceipts(
            message.platformId, message.target.stableValue(), messageId,
            reply.platformReferenceId.normalized(), transport, sinkAccountKey = null, limit = 2,
        ).singleOrNull()
    }

    public fun findByPlatformMessage(
        platformId: PlatformId,
        target: TargetAddress,
        sinkMessageId: String,
        sinkAccountId: String? = null,
        platformReferenceId: String? = null,
        transportId: String? = null,
    ): MessageSinkReceipt? {
        val normalizedMessageId = sinkMessageId.normalized() ?: return null
        val targetKey = target.stableValue()
        val accountKey = sinkAccountId.normalized()
        val referenceKey = platformReferenceId.normalized()
        val transportKey = transportId.normalized()
        return findMatchingReceipts(platformId, targetKey, normalizedMessageId, referenceKey, transportKey, accountKey, limit = 1).firstOrNull()
    }

    public fun findByMessageId(messageId: String): List<MessageSinkReceipt> {
        val normalizedMessageId = messageId.normalized() ?: return emptyList()
        return transaction {
            MessageSinkReceiptTable
                .selectAll()
                .where { MessageSinkReceiptTable.messageId eq normalizedMessageId }
                .orderBy(MessageSinkReceiptTable.createdAt to SortOrder.DESC, MessageSinkReceiptTable.id to SortOrder.DESC)
                .map { it.toMessageSinkReceipt() }
        }
    }

    public fun deleteByDeliveryIds(deliveryIds: Collection<Int>): Int {
        val ids = deliveryIds.distinct()
        if (ids.isEmpty()) return 0
        return transaction {
            MessageSinkReceiptTable.deleteWhere { MessageSinkReceiptTable.deliveryId inList ids }
        }
    }

    private fun findMatchingReceipts(
        platformId: PlatformId,
        targetKey: String,
        sinkMessageId: String,
        platformReferenceId: String?,
        transportId: String?,
        sinkAccountKey: String?,
        limit: Int,
    ): List<MessageSinkReceipt> {
        return transaction {
            val baseFilter = (MessageSinkReceiptTable.platformId eq platformId.value) and
                (MessageSinkReceiptTable.targetKey eq targetKey) and
                (if (platformReferenceId != null) {
                    MessageSinkReceiptTable.platformReferenceId eq platformReferenceId
                } else {
                    MessageSinkReceiptTable.sinkMessageId eq sinkMessageId
                })
            val transportFilter = transportId?.let { baseFilter and (MessageSinkReceiptTable.transportId eq it) } ?: baseFilter
            val filter = sinkAccountKey?.let { transportFilter and (MessageSinkReceiptTable.sinkAccountKey eq it) }
                ?: transportFilter
            MessageSinkReceiptTable
                .selectAll()
                .where { filter }
                .orderBy(MessageSinkReceiptTable.createdAt to SortOrder.DESC, MessageSinkReceiptTable.id to SortOrder.DESC)
                .limit(limit)
                .map { it.toMessageSinkReceipt() }
        }
    }

}

private fun ResultRow.toMessageSinkReceipt(): MessageSinkReceipt = MessageSinkReceipt(
    id = this[MessageSinkReceiptTable.id].value,
    transportId = this[MessageSinkReceiptTable.transportId],
    platformId = PlatformId.of(this[MessageSinkReceiptTable.platformId]),
    target = TargetAddress(
        platformId = PlatformId.of(this[MessageSinkReceiptTable.platformId]),
        kind = this[MessageSinkReceiptTable.targetKind],
        externalId = this[MessageSinkReceiptTable.targetId],
        scopeId = this[MessageSinkReceiptTable.scopeId],
        threadId = this[MessageSinkReceiptTable.threadId],
        accountId = this[MessageSinkReceiptTable.targetAccountId],
    ),
    sinkMessageId = this[MessageSinkReceiptTable.sinkMessageId],
    platformReferenceId = this[MessageSinkReceiptTable.platformReferenceId],
    sinkRouteId = this[MessageSinkReceiptTable.sinkRouteId],
    sinkAccountId = this[MessageSinkReceiptTable.sinkAccountId],
    recallable = this[MessageSinkReceiptTable.recallable],
    deliveryId = this[MessageSinkReceiptTable.deliveryId],
    messageId = this[MessageSinkReceiptTable.messageId],
    sourceUpdateKey = this[MessageSinkReceiptTable.sourceUpdateKey],
    renderVariant = this[MessageSinkReceiptTable.renderVariant],
    createdAtEpochSeconds = this[MessageSinkReceiptTable.createdAt].epochSeconds,
)

private fun String?.normalized(): String? = this?.trim()?.takeIf { it.isNotBlank() }
