package top.colter.dynamic.repository

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import top.colter.dynamic.core.tools.nowInstant
import top.colter.dynamic.table.PublisherDrawLayoutTable
import top.colter.dynamic.table.PublisherTable

public data class PublisherDrawLayout(
    val publisherId: Int,
    val layout: String,
    val updatedAtEpochSeconds: Long,
)

public object PublisherDrawLayoutRepository {
    public fun findByPublisherId(publisherId: Int): PublisherDrawLayout? {
        return transaction {
            PublisherDrawLayoutTable
                .selectAll()
                .where { PublisherDrawLayoutTable.publisherId eq EntityID(publisherId, PublisherTable) }
                .firstOrNull()
                ?.toPublisherDrawLayout()
        }
    }

    public fun findAll(): List<PublisherDrawLayout> {
        return transaction {
            PublisherDrawLayoutTable
                .selectAll()
                .map { it.toPublisherDrawLayout() }
        }
    }

    public fun upsert(publisherId: Int, layout: String): PublisherDrawLayout {
        val normalizedLayout = layout.trim()
        require(normalizedLayout.isNotBlank()) { "发布者绘图布局不能为空" }
        val now = nowInstant()
        transaction {
            val inserted = PublisherDrawLayoutTable.insertIgnore {
                it[PublisherDrawLayoutTable.publisherId] = EntityID(publisherId, PublisherTable)
                it[PublisherDrawLayoutTable.layout] = normalizedLayout
                it[updatedAt] = now
            }.insertedCount > 0
            if (!inserted) {
                PublisherDrawLayoutTable.update({
                    PublisherDrawLayoutTable.publisherId eq EntityID(publisherId, PublisherTable)
                }) {
                    it[PublisherDrawLayoutTable.layout] = normalizedLayout
                    it[updatedAt] = now
                }
            }
        }
        return findByPublisherId(publisherId)
            ?: error("发布者绘图布局已写入但无法重新读取：publisherId=$publisherId")
    }

    public fun deleteByPublisherId(publisherId: Int): Boolean {
        return transaction {
            PublisherDrawLayoutTable.deleteWhere {
                PublisherDrawLayoutTable.publisherId eq EntityID(publisherId, PublisherTable)
            } > 0
        }
    }
}

public fun ResultRow.toPublisherDrawLayout(): PublisherDrawLayout = PublisherDrawLayout(
    publisherId = this[PublisherDrawLayoutTable.publisherId].value,
    layout = this[PublisherDrawLayoutTable.layout],
    updatedAtEpochSeconds = this[PublisherDrawLayoutTable.updatedAt].epochSeconds,
)
