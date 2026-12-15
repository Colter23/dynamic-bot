package top.colter.dynamic.table

import kotlin.time.Instant
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.dao.id.IntIdTable
import org.jetbrains.exposed.v1.datetime.timestamp
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.tools.nowInstant
import top.colter.dynamic.data.KeywordMemoryPolicy

public object KeywordResponseTable : IntIdTable("keyword_response") {
    public val keyword: Column<String> = varchar("keyword", 160)
    public val normalizedKeyword: Column<String> = varchar("normalized_keyword", 160)
    public val aliases: Column<List<String>?> = registerColumn("aliases_json", JsonColumnType(ListSerializer(String.serializer()))).nullable()
    public val requireBotMention: Column<Boolean> = bool("require_bot_mention").default(false)
    public val platformId: Column<String> = varchar("platform_id", 80).default("*")
    public val targetKind: Column<String> = varchar("target_kind", 30).default("*")
    public val targetId: Column<String> = varchar("target_id", 160).default("*")
    public val allowGroups: Column<Boolean> = bool("allow_groups").default(true)
    public val allowPrivateChats: Column<Boolean> = bool("allow_private_chats").default(true)
    public val defaultBatches: Column<List<MessageBatch>> = registerColumn("default_batches_json", messageBatchListColumn())
    public val memory: Column<KeywordMemoryPolicy?> = registerColumn("memory_json", JsonColumnType(KeywordMemoryPolicy.serializer())).nullable()
    public val createdAt: Column<Instant> = timestamp("created_at").clientDefault { nowInstant() }
    public val updatedAt: Column<Instant> = timestamp("updated_at").clientDefault { nowInstant() }

    init {
        uniqueIndex(normalizedKeyword, platformId, targetKind, targetId)
        index(isUnique = false, normalizedKeyword)
    }
}

public object KeywordResponseOverrideTable : IntIdTable("keyword_response_override") {
    public val definitionId: Column<Int> = integer("definition_id")
    public val platformId: Column<String> = varchar("platform_id", 80)
    public val targetKind: Column<TargetKind> = enumerationByName("target_kind", 30)
    public val targetId: Column<String> = varchar("target_id", 160)
    public val targetKey: Column<String> = text("target_key")
    public val editorId: Column<String> = varchar("editor_id", 160)
    public val batches: Column<List<MessageBatch>> = registerColumn("batches_json", messageBatchListColumn())
    public val updatedAt: Column<Instant> = timestamp("updated_at").clientDefault { nowInstant() }
    public val expiresAtEpochSeconds: Column<Long> = long("expires_at_epoch_seconds")

    init {
        uniqueIndex(definitionId, targetKey)
        index(isUnique = false, targetKey)
        index(isUnique = false, expiresAtEpochSeconds)
    }
}

public object KeywordResponseMediaTable : Table("keyword_response_media") {
    public val sha256: Column<String> = varchar("sha256", 64)
    public val path: Column<String> = text("path")
    public val sizeBytes: Column<Long> = long("size_bytes")
    public val contentType: Column<String> = varchar("content_type", 80)
    public val pendingUntilEpochSeconds: Column<Long?> = long("pending_until_epoch_seconds").nullable()
    public val createdAt: Column<Instant> = timestamp("created_at").clientDefault { nowInstant() }

    override val primaryKey: PrimaryKey = PrimaryKey(sha256)
}

public object KeywordResponseEventTable : Table("keyword_response_event") {
    public val platformId: Column<String> = varchar("platform_id", 80)
    public val targetKey: Column<String> = text("target_key")
    public val messageId: Column<String> = varchar("message_id", 255)
    public val createdAtEpochSeconds: Column<Long> = long("created_at_epoch_seconds")

    override val primaryKey: PrimaryKey = PrimaryKey(platformId, targetKey, messageId)
    init { index(isUnique = false, createdAtEpochSeconds) }
}
