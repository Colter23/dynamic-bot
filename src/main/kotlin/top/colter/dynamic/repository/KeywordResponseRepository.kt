package top.colter.dynamic.repository

import java.nio.file.Path
import java.time.LocalTime
import java.time.ZoneId
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertAndGetId
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.tools.nowInstant
import top.colter.dynamic.data.KeywordMemoryExpiry
import top.colter.dynamic.data.KeywordResponseDefinition
import top.colter.dynamic.data.KeywordResponseOverride
import top.colter.dynamic.data.KeywordResponseOverrideView
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.data.KeywordResponseView
import top.colter.dynamic.data.expiresAt
import top.colter.dynamic.data.normalizeKeyword
import top.colter.dynamic.data.supportsKeywordMemory
import top.colter.dynamic.table.KeywordResponseTable as Definitions
import top.colter.dynamic.table.KeywordResponseOverrideTable as Overrides
import top.colter.dynamic.table.KeywordResponseMediaTable as Media
import top.colter.dynamic.table.KeywordResponseEventTable as Handled

internal const val KEYWORD_MEDIA_PREFIX = "keyword-media:"
internal val KEYWORD_MEDIA_HASH = Regex("[a-f0-9]{64}")
private const val ALL = "*"

public data class KeywordMediaFile(val sha256: String, val path: Path, val sizeBytes: Long, val contentType: String)

internal data class KeywordResponseMatch(val definition: KeywordResponseDefinition, val batches: List<MessageBatch>?, val expired: Boolean)

private data class KeywordScope(
    val platform: String,
    val kind: TargetKind?,
    val targetId: String,
    val allowGroups: Boolean,
    val allowPrivateChats: Boolean,
) {
    val specificity: Int = (if (targetId != ALL) 4 else 0) + (if (platform != ALL) 2 else 0) + (if (kind != null) 1 else 0)

    fun appliesTo(platformId: String, targetKind: TargetKind, externalId: String): Boolean =
        (platform == ALL || platform == platformId) && (kind == null || kind == targetKind) &&
            (targetId == ALL || targetId == externalId) && when (targetKind) {
                TargetKind.USER -> allowPrivateChats
                TargetKind.GROUP, TargetKind.CHANNEL, TargetKind.THREAD -> allowGroups
                else -> kind != null || allowGroups && allowPrivateChats
            }
}

private data class IndexedKeyword(val id: Int, val scope: KeywordScope, val requireBotMention: Boolean, val dynamic: Boolean)

public object KeywordResponseRepository {
    public const val MEDIA_QUOTA_BYTES: Long = 1L shl 30

    private val indexLock = Any()
    @Volatile
    private var keywordIndex: Pair<String?, Map<String, List<IndexedKeyword>>>? = null

    internal fun tryBeginMessage(target: TargetAddress, messageId: String, beginDispatch: () -> Boolean): Boolean = transaction {
        val inserted = Handled.insertIgnore {
            it[platformId] = target.platformId.value
            it[targetKey] = target.stableValue()
            it[Handled.messageId] = messageId
            it[createdAtEpochSeconds] = nowInstant().epochSeconds
        }.insertedCount > 0
        inserted && beginDispatch()
    }

    internal fun pruneHandledMessages(beforeEpochSeconds: Long): Int = transaction {
        Handled.deleteWhere { createdAtEpochSeconds lessEq beforeEpochSeconds }
    }

    internal fun warmKeywordIndex() { indexedKeywords() }

    internal fun findMemoryDefinition(keyword: String, target: TargetAddress, botMentioned: Boolean): KeywordResponseDefinition? {
        val normalized = normalizeKeyword(keyword)
        val candidate = matchIndex(normalized, target)?.takeIf { it.dynamic && (!it.requireBotMention || botMentioned) } ?: return null
        return transaction {
            matchingDefinition(candidate.id, normalized, target)?.takeIf { it.memory != null && (!it.requireBotMention || botMentioned) }
        }
    }

    internal fun findMatch(
        keyword: String, target: TargetAddress, nowEpochSeconds: Long = nowInstant().epochSeconds, botMentioned: Boolean = false,
    ): KeywordResponseMatch? {
        val normalized = normalizeKeyword(keyword)
        val candidate = matchIndex(normalized, target)?.takeUnless { it.requireBotMention && !botMentioned } ?: return null
        return transaction {
            val definition = matchingDefinition(candidate.id, normalized, target)
                ?.takeUnless { it.requireBotMention && !botMentioned } ?: return@transaction null
            val override = if (definition.memory != null && target.kind.supportsKeywordMemory) {
                Overrides.selectAll().where { (Overrides.definitionId eq definition.id) and (Overrides.targetKey eq target.stableValue()) }
                    .firstOrNull()?.toOverride()
            } else null
            if (override != null && override.expiresAtEpochSeconds > nowEpochSeconds && override.batches.isNotEmpty()) {
                KeywordResponseMatch(definition, override.batches, expired = false)
            } else {
                KeywordResponseMatch(definition, definition.defaultBatches.takeIf { it.isNotEmpty() }, expired = override != null)
            }
        }
    }

    internal fun findAll(): Pair<List<KeywordResponseView>, List<KeywordResponseOverrideView>> = transaction {
        val now = nowInstant().epochSeconds
        val definitions = Definitions.selectAll().map { it.toDefinition() }.associateBy { it.id }
        val overrides = Overrides.selectAll().mapNotNull { row ->
            val definition = definitions[row[Overrides.definitionId]] ?: return@mapNotNull null
            val override = row.toOverride()
            val expired = override.expiresAtEpochSeconds <= now || override.batches.isEmpty()
            val suspended = definition.memory == null || !override.targetKind.supportsKeywordMemory ||
                !definition.scope().appliesTo(override.platformId, override.targetKind, override.targetId)
            KeywordResponseOverrideView(if (expired) override.copy(batches = emptyList(), editorId = "") else override, definition.keyword, expired, suspended)
        }
        val counts = overrides.filterNot { it.expired || it.suspended }.groupingBy { it.override.definitionId }.eachCount()
        definitions.values.map { KeywordResponseView(it, counts[it.id] ?: 0) } to overrides
    }

    internal fun findDefinition(id: Int): KeywordResponseDefinition? = transaction { definitionRow(id)?.toDefinition() }

    internal fun upsert(request: KeywordResponseUpdateRequest): KeywordResponseDefinition = editDefinitions {
        val keyword = request.keyword.trim()
        val normalized = normalizeKeyword(keyword)
        val aliases = request.aliases.map(String::trim)
        val terms = listOf(normalized) + aliases.map(::normalizeKeyword)
        val platform = request.platformId.trim().lowercase().ifBlank { ALL }
        val targetId = request.targetId.trim().ifBlank { ALL }
        val targetKind = request.targetKind?.name ?: ALL
        validateRequest(request, keyword, platform, targetId)
        require(aliases.size <= 20 && aliases.all { it.length in 1..160 }) { "最多允许 20 个别名，每个为 1 至 160 个字符" }
        require(terms.distinct().size == terms.size) { "关键词和别名不能重复" }
        val existing = request.id.takeUnless { it == 0 }?.let { definitionRow(it) ?: throw NoSuchElementException("关键词定义不存在") }
        require(Definitions.select(Definitions.id, Definitions.normalizedKeyword, Definitions.aliases).where {
            (Definitions.platformId eq platform) and (Definitions.targetKind eq targetKind) and (Definitions.targetId eq targetId)
        }.none { it[Definitions.id].value != request.id && it.keywordTerms().any(terms::contains) }) { "该范围内已存在相同的关键词或别名" }
        val now = nowInstant()
        requireMedia(request.defaultBatches, now.epochSeconds)

        fun UpdateBuilder<*>.writeDefinition() {
            this[Definitions.keyword] = keyword
            this[Definitions.normalizedKeyword] = normalized
            this[Definitions.aliases] = aliases.takeIf { it.isNotEmpty() }
            this[Definitions.requireBotMention] = request.requireBotMention
            this[Definitions.platformId] = platform
            this[Definitions.targetKind] = targetKind
            this[Definitions.targetId] = targetId
            this[Definitions.allowGroups] = request.allowGroups
            this[Definitions.allowPrivateChats] = request.allowPrivateChats
            this[Definitions.defaultBatches] = request.defaultBatches
            this[Definitions.memory] = request.memory?.let { it.copy(expiredText = it.expiredText.trim()) }
            this[Definitions.updatedAt] = now
        }

        val id = if (existing == null) Definitions.insertAndGetId { it.writeDefinition() }.value else {
            Definitions.update({ Definitions.id eq request.id }) { it.writeDefinition() }
            request.id
        }
        val definition = checkNotNull(definitionRow(id)).toDefinition()
        consumeDrafts(request.defaultBatches)
        pruneUnusedMedia(now.epochSeconds)
        checkQuota()
        definition
    }

    internal fun putOverride(
        definition: KeywordResponseDefinition,
        target: TargetAddress,
        editorId: String,
        batches: List<MessageBatch>,
        isAdmin: Boolean,
        media: List<KeywordMediaFile> = emptyList(),
        matchedKeyword: String = definition.keyword,
        botMentioned: Boolean = false,
    ): KeywordResponseOverride = synchronized(indexLock) {
        val normalized = normalizeKeyword(matchedKeyword)
        val selectedId = matchIndex(normalized, target)?.id
        transaction {
            val current = selectedId?.let { matchingDefinition(it, normalized, target) }
            require(current != null && current.id == definition.id) { "关键词或适用范围已变更，请重新发送记忆消息" }
            val policy = requireNotNull(current.memory) { "静态关键词不能保存会话记忆" }
            require(target.kind.supportsKeywordMemory) { "当前会话不支持保存关键词记忆" }
            require(!current.requireBotMention || botMentioned) { "该关键词需要 @Bot" }
            require(isAdmin || policy.allowAllMembersToUpdate) { "只有项目管理员可以更新该关键词" }
            require(policy.expiry == definition.memory?.expiry) { "记忆有效期已变更，请重新发送记忆消息" }
            val now = nowInstant()
            require(batches.isNotEmpty()) { "引用消息没有可保存的文字或图片" }
            registerMedia(media)
            requireMedia(batches, now.epochSeconds, media.mapTo(hashSetOf()) { it.sha256 })
            val key = target.stableValue()
            val existing = Overrides.selectAll()
                .where { (Overrides.definitionId eq current.id) and (Overrides.targetKey eq key) }
                .firstOrNull()?.get(Overrides.id)

            fun UpdateBuilder<*>.writeOverride() {
                this[Overrides.editorId] = editorId
                this[Overrides.batches] = batches
                this[Overrides.updatedAt] = now
                this[Overrides.expiresAtEpochSeconds] = policy.expiry.expiresAt(now.epochSeconds)
            }

            val id = if (existing == null) {
                Overrides.insertAndGetId {
                    it[definitionId] = current.id
                    it[platformId] = target.platformId.value
                    it[targetKind] = target.kind
                    it[targetId] = target.externalId
                    it[targetKey] = key
                    it.writeOverride()
                }
            } else {
                Overrides.update({ Overrides.id eq existing }) { it.writeOverride() }
                existing
            }
            consumeDrafts(batches)
            pruneUnusedMedia(now.epochSeconds)
            checkQuota()
            Overrides.selectAll().where { Overrides.id eq id }.first().toOverride()
        }
    }

    internal fun deleteDefinition(id: Int): Boolean = editDefinitions {
        Overrides.deleteWhere { definitionId eq id }
        val removed = Definitions.deleteWhere { Definitions.id eq id }
        pruneUnusedMedia(nowInstant().epochSeconds)
        removed > 0
    }

    internal fun clearOverride(id: Int): Boolean = transaction {
        val removed = Overrides.deleteWhere { Overrides.id eq id }
        pruneUnusedMedia(nowInstant().epochSeconds)
        removed > 0
    }

    internal fun clearOverride(keyword: String, target: TargetAddress): Boolean? = synchronized(indexLock) {
        val id = matchIndex(normalizeKeyword(keyword), target)?.id ?: return@synchronized null
        transaction {
            val removed = Overrides.deleteWhere { (definitionId eq id) and (targetKey eq target.stableValue()) }
            pruneUnusedMedia(nowInstant().epochSeconds)
            removed > 0
        }
    }

    internal fun cleanup(nowEpochSeconds: Long = nowInstant().epochSeconds): Int = transaction {
        // 保留空记录证明这个会话保存过内容，避免向从未保存的会话发送过期提示。
        val removed = Overrides.update({ (Overrides.expiresAtEpochSeconds lessEq nowEpochSeconds) and (Overrides.batches neq emptyList()) }) {
            it[batches] = emptyList()
            it[editorId] = ""
        }
        pruneUnusedMedia(nowEpochSeconds)
        removed
    }

    internal fun registerDraft(file: KeywordMediaFile, expiresAtEpochSeconds: Long) = transaction {
        registerMedia(listOf(file))
        Media.update({ Media.sha256 eq file.sha256 }) { it[pendingUntilEpochSeconds] = expiresAtEpochSeconds }
        pruneUnusedMedia(nowInstant().epochSeconds)
        checkQuota()
    }

    internal fun mediaBytesUsed(): Long = transaction { Media.selectAll().sumOf { it[Media.sizeBytes] } }

    internal fun allMediaPaths(): List<Path> = transaction { Media.selectAll().map { Path.of(it[Media.path]) } }

    internal fun mediaFile(hash: String): KeywordMediaFile? {
        if (!KEYWORD_MEDIA_HASH.matches(hash)) return null
        return transaction { mediaRows(setOf(hash)).firstOrNull()?.toMediaFile() }
    }

    private fun definitionRow(id: Int): ResultRow? = Definitions.selectAll().where { Definitions.id eq id }.firstOrNull()

    private fun indexedKeywords(): Map<String, List<IndexedKeyword>> {
        val databasePath = PersistenceManager.currentPath()
        keywordIndex?.takeIf { it.first == databasePath }?.let { return it.second }
        return synchronized(indexLock) {
            keywordIndex?.takeIf { it.first == databasePath }?.second ?: transaction { readIndex() }
                .also { keywordIndex = databasePath to it }
        }
    }

    private fun <T> editDefinitions(action: () -> T): T = synchronized(indexLock) {
        val (result, index) = transaction { action() to readIndex() }
        keywordIndex = PersistenceManager.currentPath() to index
        result
    }

    private fun readIndex(): Map<String, List<IndexedKeyword>> {
        val result = mutableMapOf<String, MutableList<IndexedKeyword>>()
        Definitions.select(Definitions.id, Definitions.normalizedKeyword, Definitions.aliases, Definitions.requireBotMention,
            Definitions.platformId, Definitions.targetKind, Definitions.targetId, Definitions.allowGroups, Definitions.allowPrivateChats, Definitions.memory)
            .forEach { row ->
                val rule = IndexedKeyword(row[Definitions.id].value, row.keywordScope(), row[Definitions.requireBotMention], row[Definitions.memory] != null)
                row.keywordTerms().forEach { result.getOrPut(it, ::mutableListOf).add(rule) }
            }
        result.values.forEach { it.sortByDescending { rule -> rule.scope.specificity } }
        return result
    }

    private fun matchIndex(normalized: String, target: TargetAddress): IndexedKeyword? =
        indexedKeywords()[normalized]?.firstOrNull { it.scope.appliesTo(target.platformId.value, target.kind, target.externalId) }

    private fun matchingDefinition(id: Int, normalized: String, target: TargetAddress): KeywordResponseDefinition? =
        definitionRow(id)?.takeIf {
            normalized in it.keywordTerms() && it.keywordScope().appliesTo(target.platformId.value, target.kind, target.externalId)
        }?.toDefinition()

    private fun registerMedia(files: List<KeywordMediaFile>) {
        files.distinctBy { it.sha256 }.forEach { file ->
            Media.insertIgnore {
                it[sha256] = file.sha256
                it[path] = file.path.toString()
                it[sizeBytes] = file.sizeBytes
                it[contentType] = file.contentType
            }
        }
    }

    private fun checkQuota() {
        require(Media.selectAll().sumOf { it[Media.sizeBytes] } <= MEDIA_QUOTA_BYTES) { "关键词图片库已达到 1024 MB 上限，请先清理旧图片" }
    }

    private fun mediaRows(hashes: Set<String>): List<ResultRow> = if (hashes.isEmpty()) emptyList() else
        Media.selectAll().where { Media.sha256 inList hashes }.toList()

    private fun consumeDrafts(batches: List<MessageBatch>) {
        val hashes = imageHashes(batches).distinct()
        if (hashes.isNotEmpty()) Media.update({ Media.sha256 inList hashes }) { it[pendingUntilEpochSeconds] = null }
    }

    private fun requireMedia(batches: List<MessageBatch>, now: Long, newHashes: Set<String> = emptySet()) {
        val hashes = imageHashes(batches).toSet()
        val rows = mediaRows(hashes)
        require(rows.size == hashes.size) { "关键词图片已失效，请重新上传" }
        val expiredDrafts = rows.filter {
            val pending = it[Media.pendingUntilEpochSeconds]
            pending != null && pending <= now && it[Media.sha256] !in newHashes
        }.map { it[Media.sha256] }
        if (expiredDrafts.isNotEmpty()) {
            require(referencedHashes(now).containsAll(expiredDrafts)) { "关键词图片已失效，请重新上传" }
        }
    }

    private fun referencedHashes(now: Long): Set<String> = buildSet {
        Definitions.selectAll().forEach { addAll(imageHashes(it[Definitions.defaultBatches])) }
        Overrides.select(Overrides.batches).where { Overrides.expiresAtEpochSeconds greater now }
            .forEach { addAll(imageHashes(it[Overrides.batches])) }
    }

    private fun pruneUnusedMedia(now: Long) {
        val referenced = referencedHashes(now)
        val orphaned = Media.selectAll().filter {
            it[Media.sha256] !in referenced && (it[Media.pendingUntilEpochSeconds] ?: 0) <= now
        }.map { it[Media.sha256] }
        orphaned.chunked(500).forEach { hashes -> Media.deleteWhere { sha256 inList hashes } }
        Media.update({ Media.pendingUntilEpochSeconds lessEq now }) { it[pendingUntilEpochSeconds] = null }
    }

    private fun imageHashes(batches: List<MessageBatch>): List<String> = batches.flatMap { it.content }.mapNotNull { item ->
        when (item) {
            is MessageContent.Text -> null
            is MessageContent.Image -> item.image.uri.removePrefix(KEYWORD_MEDIA_PREFIX).also { hash ->
                require(item.image.uri.startsWith(KEYWORD_MEDIA_PREFIX) && KEYWORD_MEDIA_HASH.matches(hash)) { "请先上传关键词图片" }
            }
            else -> throw IllegalArgumentException("关键词内容只支持文字和图片")
        }
    }

    private fun validateRequest(request: KeywordResponseUpdateRequest, keyword: String, platform: String, targetId: String) {
        require(keyword.isNotEmpty() && keyword.length <= 160) { "关键词必须为 1 至 160 个字符" }
        require(platform.length <= 80 && targetId.length <= 160) { "平台或目标 ID 长度超出限制" }
        require(request.allowGroups || request.allowPrivateChats) { "请选择适用的会话类型" }
        require(request.targetKind?.let { !it.supportsKeywordMemory || request.allowGroups } != false &&
            (request.targetKind != TargetKind.USER || request.allowPrivateChats)) { "目标类型与适用会话不一致" }
        val memory = request.memory
        if (memory == null) {
            require(request.defaultBatches.any { batch -> batch.content.any { it !is MessageContent.Text || it.fallbackText.isNotBlank() } }) {
                "静态关键词需要设置固定回复"
            }
            return
        }
        require(memory.expiredText.length <= 1000) { "过期提示不能超过 1000 个字符" }
        when (val expiry = memory.expiry) {
            is KeywordMemoryExpiry.AfterSave -> require(expiry.seconds in 1..MAX_TTL_SECONDS) { "记忆有效时长无效" }
            is KeywordMemoryExpiry.Weekly -> {
                require(expiry.dayOfWeek in 1..7) { "请选择有效的到期星期" }
                require(expiry.time.length == 5 && runCatching { LocalTime.parse(expiry.time) }.isSuccess) { "请输入有效的到期时间（HH:mm）" }
                require(runCatching { ZoneId.of(expiry.zoneId) }.isSuccess) { "请输入有效的到期时区，例如 Asia/Shanghai" }
            }
        }
    }
}

private val MAX_TTL_SECONDS = java.time.Instant.MAX.epochSecond / 2

private fun ResultRow.keywordTerms(): List<String> = listOf(this[Definitions.normalizedKeyword]) + this[Definitions.aliases].orEmpty().map(::normalizeKeyword)

private fun ResultRow.keywordScope(): KeywordScope = KeywordScope(
    this[Definitions.platformId], this[Definitions.targetKind].takeUnless { it == ALL }?.let(TargetKind::valueOf),
    this[Definitions.targetId], this[Definitions.allowGroups], this[Definitions.allowPrivateChats],
)

private fun KeywordResponseDefinition.scope(): KeywordScope = KeywordScope(platformId, targetKind, targetId, allowGroups, allowPrivateChats)

private fun ResultRow.toDefinition(): KeywordResponseDefinition = KeywordResponseDefinition(
    id = this[Definitions.id].value,
    keyword = this[Definitions.keyword],
    aliases = this[Definitions.aliases].orEmpty(),
    requireBotMention = this[Definitions.requireBotMention],
    platformId = this[Definitions.platformId],
    targetKind = this[Definitions.targetKind].takeUnless { it == ALL }?.let(TargetKind::valueOf),
    targetId = this[Definitions.targetId],
    allowGroups = this[Definitions.allowGroups],
    allowPrivateChats = this[Definitions.allowPrivateChats],
    defaultBatches = this[Definitions.defaultBatches],
    memory = this[Definitions.memory],
    updatedAtEpochSeconds = this[Definitions.updatedAt].epochSeconds,
)

private fun ResultRow.toOverride(): KeywordResponseOverride = KeywordResponseOverride(
    id = this[Overrides.id].value,
    definitionId = this[Overrides.definitionId],
    platformId = this[Overrides.platformId],
    targetKind = this[Overrides.targetKind],
    targetId = this[Overrides.targetId],
    editorId = this[Overrides.editorId],
    batches = this[Overrides.batches],
    updatedAtEpochSeconds = this[Overrides.updatedAt].epochSeconds,
    expiresAtEpochSeconds = this[Overrides.expiresAtEpochSeconds],
)

private fun ResultRow.toMediaFile(): KeywordMediaFile = KeywordMediaFile(
    this[Media.sha256], Path.of(this[Media.path]), this[Media.sizeBytes], this[Media.contentType],
)
