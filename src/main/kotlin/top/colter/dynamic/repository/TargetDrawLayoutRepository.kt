package top.colter.dynamic.repository

import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.tools.nowInstant
import top.colter.dynamic.table.TargetDrawLayoutConfigTable

public fun normalizeDrawLayoutPlatformId(value: String): String = value.trim().lowercase()

public object TargetDrawLayoutRepository {
    public fun findByAddress(address: TargetAddress): Map<String, String> {
        val targetKey = address.stableValue()
        return transaction {
            findByTargetKeyInTransaction(targetKey)
        }
    }

    public fun findLayout(address: TargetAddress, sourcePlatformId: String): String? {
        val normalizedPlatform = normalizeDrawLayoutPlatformId(sourcePlatformId)
        if (normalizedPlatform.isBlank()) return null
        val targetKey = address.stableValue()
        return transaction {
            TargetDrawLayoutConfigTable
                .selectAll()
                .where {
                    (TargetDrawLayoutConfigTable.targetKey eq targetKey) and
                        (TargetDrawLayoutConfigTable.sourcePlatformId eq normalizedPlatform)
                }
                .firstOrNull()
                ?.get(TargetDrawLayoutConfigTable.drawLayout)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }
    }

    public fun findLayoutsForTargets(
        addresses: Collection<TargetAddress>,
        sourcePlatformId: String,
    ): Map<String, String> {
        val normalizedPlatform = normalizeDrawLayoutPlatformId(sourcePlatformId)
        if (addresses.isEmpty() || normalizedPlatform.isBlank()) return emptyMap()
        val targetKeys = addresses.map { it.stableValue() }.distinct()
        return transaction {
            TargetDrawLayoutConfigTable
                .selectAll()
                .where {
                    (TargetDrawLayoutConfigTable.targetKey inList targetKeys) and
                        (TargetDrawLayoutConfigTable.sourcePlatformId eq normalizedPlatform)
                }
                .mapNotNull { row ->
                    val layout = row[TargetDrawLayoutConfigTable.drawLayout].trim()
                    if (layout.isBlank()) null else row[TargetDrawLayoutConfigTable.targetKey] to layout
                }
                .toMap(linkedMapOf())
        }
    }

    public fun findAllByTargetKey(): Map<String, Map<String, String>> {
        return transaction {
            TargetDrawLayoutConfigTable
                .selectAll()
                .groupBy { it[TargetDrawLayoutConfigTable.targetKey] }
                .mapValues { (_, rows) ->
                    val layouts = linkedMapOf<String, String>()
                    rows.sortedBy { normalizeDrawLayoutPlatformId(it[TargetDrawLayoutConfigTable.sourcePlatformId]) }
                        .forEach { row ->
                            val platformId = normalizeDrawLayoutPlatformId(row[TargetDrawLayoutConfigTable.sourcePlatformId])
                            val layout = row[TargetDrawLayoutConfigTable.drawLayout].trim()
                            if (platformId.isNotBlank() && layout.isNotBlank()) {
                                layouts[platformId] = layout
                            }
                        }
                    layouts
                }
        }
    }

    public fun upsertPlatformLayout(
        address: TargetAddress,
        sourcePlatformId: String,
        drawLayout: String,
        updatedBy: String? = null,
    ): Map<String, String> {
        val normalizedPlatform = normalizeDrawLayoutPlatformId(sourcePlatformId)
        require(normalizedPlatform.isNotBlank()) { "绘图主题平台 ID 不能为空" }
        val normalizedLayout = drawLayout.trim()
        require(normalizedLayout.isNotBlank()) { "绘图主题不能为空" }
        val targetKey = address.stableValue()
        val now = nowInstant()
        return transaction {
            val existedRow = TargetDrawLayoutConfigTable
                .selectAll()
                .where {
                    (TargetDrawLayoutConfigTable.targetKey eq targetKey) and
                        (TargetDrawLayoutConfigTable.sourcePlatformId eq normalizedPlatform)
                }
                .firstOrNull()
            if (existedRow != null) {
                val changed = existedRow[TargetDrawLayoutConfigTable.drawLayout] != normalizedLayout ||
                    existedRow[TargetDrawLayoutConfigTable.updatedBy] != updatedBy ||
                    existedRow[TargetDrawLayoutConfigTable.platformId] != address.platformId.value ||
                    existedRow[TargetDrawLayoutConfigTable.kind] != address.kind ||
                    existedRow[TargetDrawLayoutConfigTable.externalId] != address.externalId ||
                    existedRow[TargetDrawLayoutConfigTable.scopeId] != address.scopeId ||
                    existedRow[TargetDrawLayoutConfigTable.threadId] != address.threadId ||
                    existedRow[TargetDrawLayoutConfigTable.accountId] != address.accountId
                if (changed) {
                    TargetDrawLayoutConfigTable.update({
                        TargetDrawLayoutConfigTable.id eq existedRow[TargetDrawLayoutConfigTable.id].value
                    }) {
                        it.writeAddress(address)
                        it[TargetDrawLayoutConfigTable.sourcePlatformId] = normalizedPlatform
                        it[TargetDrawLayoutConfigTable.drawLayout] = normalizedLayout
                        it[updatedAt] = now
                        it[TargetDrawLayoutConfigTable.updatedBy] = updatedBy
                    }
                }
            } else {
                TargetDrawLayoutConfigTable.insertAndGetId {
                    it.writeAddress(address)
                    it[TargetDrawLayoutConfigTable.sourcePlatformId] = normalizedPlatform
                    it[TargetDrawLayoutConfigTable.drawLayout] = normalizedLayout
                    it[createdAt] = now
                    it[updatedAt] = now
                    it[TargetDrawLayoutConfigTable.updatedBy] = updatedBy
                }
            }
            findByTargetKeyInTransaction(targetKey)
        }
    }

    public fun replacePlatformLayouts(
        address: TargetAddress,
        platformLayouts: Map<String, String>,
        updatedBy: String? = null,
    ): Map<String, String> {
        val normalizedLayouts = linkedMapOf<String, String>()
        platformLayouts.forEach { (rawKey, rawLayout) ->
            val key = normalizeDrawLayoutPlatformId(rawKey)
            require(key.isNotBlank()) { "绘图主题平台 ID 不能为空" }
            require(key !in normalizedLayouts) { "绘图主题平台 ID 重复：$key" }
            val layout = rawLayout.trim()
            if (layout.isNotBlank()) {
                normalizedLayouts[key] = layout
            }
        }
        val targetKey = address.stableValue()
        val now = nowInstant()
        return transaction {
            val existingRows = TargetDrawLayoutConfigTable
                .selectAll()
                .where { TargetDrawLayoutConfigTable.targetKey eq targetKey }
                .associateBy { normalizeDrawLayoutPlatformId(it[TargetDrawLayoutConfigTable.sourcePlatformId]) }

            existingRows.forEach { (platformId, row) ->
                if (platformId !in normalizedLayouts) {
                    TargetDrawLayoutConfigTable.deleteWhere {
                        TargetDrawLayoutConfigTable.id eq row[TargetDrawLayoutConfigTable.id].value
                    }
                }
            }

            normalizedLayouts.entries.sortedBy { it.key }.forEach { (platformId, layout) ->
                val existedRow = existingRows[platformId]
                if (existedRow != null) {
                    val changed = existedRow[TargetDrawLayoutConfigTable.drawLayout] != layout ||
                        existedRow[TargetDrawLayoutConfigTable.updatedBy] != updatedBy ||
                        existedRow[TargetDrawLayoutConfigTable.platformId] != address.platformId.value ||
                        existedRow[TargetDrawLayoutConfigTable.kind] != address.kind ||
                        existedRow[TargetDrawLayoutConfigTable.externalId] != address.externalId ||
                        existedRow[TargetDrawLayoutConfigTable.scopeId] != address.scopeId ||
                        existedRow[TargetDrawLayoutConfigTable.threadId] != address.threadId ||
                        existedRow[TargetDrawLayoutConfigTable.accountId] != address.accountId
                    if (changed) {
                        TargetDrawLayoutConfigTable.update({
                            TargetDrawLayoutConfigTable.id eq existedRow[TargetDrawLayoutConfigTable.id].value
                        }) {
                            it.writeAddress(address)
                            it[TargetDrawLayoutConfigTable.sourcePlatformId] = platformId
                            it[TargetDrawLayoutConfigTable.drawLayout] = layout
                            it[updatedAt] = now
                            it[TargetDrawLayoutConfigTable.updatedBy] = updatedBy
                        }
                    }
                } else {
                    TargetDrawLayoutConfigTable.insertAndGetId {
                        it.writeAddress(address)
                        it[TargetDrawLayoutConfigTable.sourcePlatformId] = platformId
                        it[TargetDrawLayoutConfigTable.drawLayout] = layout
                        it[createdAt] = now
                        it[updatedAt] = now
                        it[TargetDrawLayoutConfigTable.updatedBy] = updatedBy
                    }
                }
            }

            findByTargetKeyInTransaction(targetKey)
        }
    }

    public fun deleteByAddress(address: TargetAddress): Boolean {
        val targetKey = address.stableValue()
        return transaction {
            TargetDrawLayoutConfigTable.deleteWhere {
                TargetDrawLayoutConfigTable.targetKey eq targetKey
            } > 0
        }
    }

    private fun findByTargetKeyInTransaction(targetKey: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        TargetDrawLayoutConfigTable
            .selectAll()
            .where { TargetDrawLayoutConfigTable.targetKey eq targetKey }
            .toList()
            .sortedBy { normalizeDrawLayoutPlatformId(it[TargetDrawLayoutConfigTable.sourcePlatformId]) }
            .forEach { row ->
                val platformId = normalizeDrawLayoutPlatformId(row[TargetDrawLayoutConfigTable.sourcePlatformId])
                val layout = row[TargetDrawLayoutConfigTable.drawLayout].trim()
                if (platformId.isNotBlank() && layout.isNotBlank()) {
                    result[platformId] = layout
                }
            }
        return result
    }
}

private fun UpdateBuilder<*>.writeAddress(address: TargetAddress) {
    this[TargetDrawLayoutConfigTable.platformId] = address.platformId.value
    this[TargetDrawLayoutConfigTable.kind] = address.kind
    this[TargetDrawLayoutConfigTable.externalId] = address.externalId
    this[TargetDrawLayoutConfigTable.targetKey] = address.stableValue()
    this[TargetDrawLayoutConfigTable.scopeId] = address.scopeId
    this[TargetDrawLayoutConfigTable.threadId] = address.threadId
    this[TargetDrawLayoutConfigTable.accountId] = address.accountId
}
