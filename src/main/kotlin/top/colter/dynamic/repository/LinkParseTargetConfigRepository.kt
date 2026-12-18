package top.colter.dynamic.repository

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import top.colter.dynamic.LinkParseTriggerMode
import top.colter.dynamic.core.data.PlatformId
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.tools.nowInstant
import top.colter.dynamic.link.LinkParseTargetConfig
import top.colter.dynamic.link.normalizeLinkParseResolverPlatformId
import top.colter.dynamic.table.LinkParseTargetConfigTable
import top.colter.dynamic.table.LinkParseTargetPlatformConfigTable

public object LinkParseTargetConfigRepository {
    public fun findByAddress(address: TargetAddress): LinkParseTargetConfig? {
        return transaction {
            findByTargetKeyInTransaction(address.stableValue())
        }
    }

    public fun findEffectiveByAddress(address: TargetAddress): LinkParseTargetConfig? {
        return findByAddress(address)
    }

    public fun findAll(): List<LinkParseTargetConfig> {
        return transaction {
            val defaultRows = LinkParseTargetConfigTable
                .selectAll()
                .associateBy { it[LinkParseTargetConfigTable.targetKey] }
            val platformRowsByTarget = LinkParseTargetPlatformConfigTable
                .selectAll()
                .groupBy { it[LinkParseTargetPlatformConfigTable.targetKey] }
            val allKeys = linkedSetOf<String>()
            allKeys.addAll(defaultRows.keys)
            allKeys.addAll(platformRowsByTarget.keys)
            allKeys.mapNotNull { key ->
                mergeConfig(defaultRows[key], platformRowsByTarget[key].orEmpty())
            }
        }
    }

    public fun upsert(
        address: TargetAddress,
        triggerMode: LinkParseTriggerMode,
        updatedBy: String? = null,
    ): UpsertResult<LinkParseTargetConfig> {
        val targetKey = address.stableValue()
        val now = nowInstant()
        return transaction {
            val existedRow = LinkParseTargetConfigTable
                .selectAll()
                .where { LinkParseTargetConfigTable.targetKey eq targetKey }
                .firstOrNull()
            val created: Boolean
            val updated: Boolean
            if (existedRow != null) {
                val existedConfig = existedRow.toLinkParseTargetConfig()
                val changed = existedConfig.address != address ||
                    existedConfig.triggerMode != triggerMode ||
                    existedConfig.updatedBy != updatedBy
                if (changed) {
                    LinkParseTargetConfigTable.update({
                        LinkParseTargetConfigTable.id eq existedConfig.id
                    }) {
                        it.writeAddress(address)
                        it[LinkParseTargetConfigTable.triggerMode] = triggerMode
                        it[updatedAt] = now
                        it[LinkParseTargetConfigTable.updatedBy] = updatedBy
                    }
                }
                created = false
                updated = changed
            } else {
                LinkParseTargetConfigTable.insertAndGetId {
                    it.writeAddress(address)
                    it[LinkParseTargetConfigTable.triggerMode] = triggerMode
                    it[createdAt] = now
                    it[updatedAt] = now
                    it[LinkParseTargetConfigTable.updatedBy] = updatedBy
                }
                created = true
                updated = false
            }
            val merged = requireNotNull(findByTargetKeyInTransaction(targetKey))
            UpsertResult(value = merged, created = created, updated = updated)
        }
    }

    public fun clearDefaultTriggerMode(address: TargetAddress): Boolean {
        return transaction {
            LinkParseTargetConfigTable.deleteWhere {
                LinkParseTargetConfigTable.targetKey eq address.stableValue()
            } > 0
        }
    }

    public fun upsertPlatformTriggerMode(
        address: TargetAddress,
        resolverPlatformId: String,
        triggerMode: LinkParseTriggerMode,
        updatedBy: String? = null,
    ): UpsertResult<LinkParseTargetConfig> {
        val normalizedPlatform = normalizeLinkParseResolverPlatformId(resolverPlatformId)
        require(normalizedPlatform.isNotBlank()) { "解析插件平台 ID 不能为空" }
        val targetKey = address.stableValue()
        val now = nowInstant()
        return transaction {
            val existedRow = LinkParseTargetPlatformConfigTable
                .selectAll()
                .where {
                    (LinkParseTargetPlatformConfigTable.targetKey eq targetKey) and
                        (LinkParseTargetPlatformConfigTable.resolverPlatformId eq normalizedPlatform)
                }
                .firstOrNull()
            val created: Boolean
            val updated: Boolean
            if (existedRow != null) {
                val existedAddress = existedRow.toPlatformTargetAddress()
                val existedMode = existedRow[LinkParseTargetPlatformConfigTable.triggerMode]
                val existedUpdatedBy = existedRow[LinkParseTargetPlatformConfigTable.updatedBy]
                val changed = existedAddress != address ||
                    existedMode != triggerMode ||
                    existedUpdatedBy != updatedBy
                if (changed) {
                    LinkParseTargetPlatformConfigTable.update({
                        LinkParseTargetPlatformConfigTable.id eq existedRow[LinkParseTargetPlatformConfigTable.id].value
                    }) {
                        it.writePlatformAddress(address)
                        it[LinkParseTargetPlatformConfigTable.resolverPlatformId] = normalizedPlatform
                        it[LinkParseTargetPlatformConfigTable.triggerMode] = triggerMode
                        it[updatedAt] = now
                        it[LinkParseTargetPlatformConfigTable.updatedBy] = updatedBy
                    }
                }
                created = false
                updated = changed
            } else {
                LinkParseTargetPlatformConfigTable.insertAndGetId {
                    it.writePlatformAddress(address)
                    it[LinkParseTargetPlatformConfigTable.resolverPlatformId] = normalizedPlatform
                    it[LinkParseTargetPlatformConfigTable.triggerMode] = triggerMode
                    it[createdAt] = now
                    it[updatedAt] = now
                    it[LinkParseTargetPlatformConfigTable.updatedBy] = updatedBy
                }
                created = true
                updated = false
            }
            val merged = requireNotNull(findByTargetKeyInTransaction(targetKey))
            UpsertResult(value = merged, created = created, updated = updated)
        }
    }

    public fun deletePlatformTriggerMode(
        address: TargetAddress,
        resolverPlatformId: String,
    ): Boolean {
        val normalizedPlatform = normalizeLinkParseResolverPlatformId(resolverPlatformId)
        if (normalizedPlatform.isBlank()) return false
        return transaction {
            LinkParseTargetPlatformConfigTable.deleteWhere {
                (LinkParseTargetPlatformConfigTable.targetKey eq address.stableValue()) and
                    (LinkParseTargetPlatformConfigTable.resolverPlatformId eq normalizedPlatform)
            } > 0
        }
    }

    public fun replacePlatformTriggerModes(
        address: TargetAddress,
        platformTriggerModes: Map<String, LinkParseTriggerMode>,
        updatedBy: String? = null,
    ): LinkParseTargetConfig? {
        val normalizedModes = linkedMapOf<String, LinkParseTriggerMode>()
        platformTriggerModes.forEach { (rawKey, mode) ->
            val key = normalizeLinkParseResolverPlatformId(rawKey)
            require(key.isNotBlank()) { "解析插件平台 ID 不能为空" }
            require(key !in normalizedModes) { "解析插件平台 ID 重复：$key" }
            normalizedModes[key] = mode
        }
        val targetKey = address.stableValue()
        val now = nowInstant()
        return transaction {
            val existingRows = LinkParseTargetPlatformConfigTable
                .selectAll()
                .where { LinkParseTargetPlatformConfigTable.targetKey eq targetKey }
                .associateBy { normalizeLinkParseResolverPlatformId(it[LinkParseTargetPlatformConfigTable.resolverPlatformId]) }

            existingRows.forEach { (platformId, row) ->
                if (platformId !in normalizedModes) {
                    LinkParseTargetPlatformConfigTable.deleteWhere {
                        LinkParseTargetPlatformConfigTable.id eq row[LinkParseTargetPlatformConfigTable.id].value
                    }
                }
            }

            normalizedModes.entries.sortedBy { it.key }.forEach { (platformId, mode) ->
                val existedRow = existingRows[platformId]
                if (existedRow != null) {
                    val existedAddress = existedRow.toPlatformTargetAddress()
                    val existedMode = existedRow[LinkParseTargetPlatformConfigTable.triggerMode]
                    val existedUpdatedBy = existedRow[LinkParseTargetPlatformConfigTable.updatedBy]
                    if (existedAddress != address || existedMode != mode || existedUpdatedBy != updatedBy) {
                        LinkParseTargetPlatformConfigTable.update({
                            LinkParseTargetPlatformConfigTable.id eq existedRow[LinkParseTargetPlatformConfigTable.id].value
                        }) {
                            it.writePlatformAddress(address)
                            it[LinkParseTargetPlatformConfigTable.resolverPlatformId] = platformId
                            it[LinkParseTargetPlatformConfigTable.triggerMode] = mode
                            it[updatedAt] = now
                            it[LinkParseTargetPlatformConfigTable.updatedBy] = updatedBy
                        }
                    }
                } else {
                    LinkParseTargetPlatformConfigTable.insertAndGetId {
                        it.writePlatformAddress(address)
                        it[LinkParseTargetPlatformConfigTable.resolverPlatformId] = platformId
                        it[LinkParseTargetPlatformConfigTable.triggerMode] = mode
                        it[createdAt] = now
                        it[updatedAt] = now
                        it[LinkParseTargetPlatformConfigTable.updatedBy] = updatedBy
                    }
                }
            }

            findByTargetKeyInTransaction(targetKey)
        }
    }

    public fun deleteByAddress(address: TargetAddress): Boolean {
        val targetKey = address.stableValue()
        return transaction {
            val defaultDeleted = LinkParseTargetConfigTable.deleteWhere {
                LinkParseTargetConfigTable.targetKey eq targetKey
            }
            val platformDeleted = LinkParseTargetPlatformConfigTable.deleteWhere {
                LinkParseTargetPlatformConfigTable.targetKey eq targetKey
            }
            (defaultDeleted + platformDeleted) > 0
        }
    }

    private fun findByTargetKeyInTransaction(targetKey: String): LinkParseTargetConfig? {
        val defaultRow = LinkParseTargetConfigTable
            .selectAll()
            .where { LinkParseTargetConfigTable.targetKey eq targetKey }
            .firstOrNull()
        val platformRows = LinkParseTargetPlatformConfigTable
            .selectAll()
            .where { LinkParseTargetPlatformConfigTable.targetKey eq targetKey }
            .toList()
        return mergeConfig(defaultRow, platformRows)
    }

    private fun mergeConfig(
        defaultRow: ResultRow?,
        platformRows: List<ResultRow>,
    ): LinkParseTargetConfig? {
        if (defaultRow == null && platformRows.isEmpty()) return null
        val platformModes = linkedMapOf<String, LinkParseTriggerMode>()
        platformRows
            .sortedBy { normalizeLinkParseResolverPlatformId(it[LinkParseTargetPlatformConfigTable.resolverPlatformId]) }
            .forEach { row ->
                val platformId = normalizeLinkParseResolverPlatformId(row[LinkParseTargetPlatformConfigTable.resolverPlatformId])
                if (platformId.isNotBlank()) {
                    platformModes[platformId] = row[LinkParseTargetPlatformConfigTable.triggerMode]
                }
            }
        if (defaultRow != null) {
            return defaultRow.toLinkParseTargetConfig(platformModes)
        }
        val firstRow = platformRows.first()
        val latestRow = platformRows.maxBy { it[LinkParseTargetPlatformConfigTable.updatedAt].epochSeconds }
        return LinkParseTargetConfig(
            id = 0,
            address = firstRow.toPlatformTargetAddress(),
            triggerMode = null,
            platformTriggerModes = platformModes,
            createdAtEpochSeconds = platformRows.minOf { it[LinkParseTargetPlatformConfigTable.createdAt].epochSeconds },
            updatedAtEpochSeconds = latestRow[LinkParseTargetPlatformConfigTable.updatedAt].epochSeconds,
            updatedBy = latestRow[LinkParseTargetPlatformConfigTable.updatedBy],
        )
    }
}

private fun UpdateBuilder<*>.writeAddress(address: TargetAddress) {
    this[LinkParseTargetConfigTable.platformId] = address.platformId.value
    this[LinkParseTargetConfigTable.kind] = address.kind
    this[LinkParseTargetConfigTable.externalId] = address.externalId
    this[LinkParseTargetConfigTable.targetKey] = address.stableValue()
    this[LinkParseTargetConfigTable.scopeId] = address.scopeId
    this[LinkParseTargetConfigTable.threadId] = address.threadId
    this[LinkParseTargetConfigTable.accountId] = address.accountId
}

private fun UpdateBuilder<*>.writePlatformAddress(address: TargetAddress) {
    this[LinkParseTargetPlatformConfigTable.platformId] = address.platformId.value
    this[LinkParseTargetPlatformConfigTable.kind] = address.kind
    this[LinkParseTargetPlatformConfigTable.externalId] = address.externalId
    this[LinkParseTargetPlatformConfigTable.targetKey] = address.stableValue()
    this[LinkParseTargetPlatformConfigTable.scopeId] = address.scopeId
    this[LinkParseTargetPlatformConfigTable.threadId] = address.threadId
    this[LinkParseTargetPlatformConfigTable.accountId] = address.accountId
}

private fun ResultRow.toPlatformTargetAddress(): TargetAddress = TargetAddress(
    platformId = PlatformId.of(this[LinkParseTargetPlatformConfigTable.platformId]),
    kind = this[LinkParseTargetPlatformConfigTable.kind],
    externalId = this[LinkParseTargetPlatformConfigTable.externalId],
    scopeId = this[LinkParseTargetPlatformConfigTable.scopeId],
    threadId = this[LinkParseTargetPlatformConfigTable.threadId],
    accountId = this[LinkParseTargetPlatformConfigTable.accountId],
)

public fun ResultRow.toLinkParseTargetConfig(
    platformTriggerModes: Map<String, LinkParseTriggerMode> = emptyMap(),
): LinkParseTargetConfig = LinkParseTargetConfig(
    id = this[LinkParseTargetConfigTable.id].value,
    address = TargetAddress(
        platformId = PlatformId.of(this[LinkParseTargetConfigTable.platformId]),
        kind = this[LinkParseTargetConfigTable.kind],
        externalId = this[LinkParseTargetConfigTable.externalId],
        scopeId = this[LinkParseTargetConfigTable.scopeId],
        threadId = this[LinkParseTargetConfigTable.threadId],
        accountId = this[LinkParseTargetConfigTable.accountId],
    ),
    triggerMode = this[LinkParseTargetConfigTable.triggerMode],
    platformTriggerModes = platformTriggerModes,
    createdAtEpochSeconds = this[LinkParseTargetConfigTable.createdAt].epochSeconds,
    updatedAtEpochSeconds = this[LinkParseTargetConfigTable.updatedAt].epochSeconds,
    updatedBy = this[LinkParseTargetConfigTable.updatedBy],
)
