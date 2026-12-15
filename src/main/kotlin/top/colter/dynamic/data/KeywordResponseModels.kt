package top.colter.dynamic.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.TargetKind

@Serializable
public sealed interface KeywordMemoryExpiry {
    @Serializable
    @SerialName("AFTER_SAVE")
    public data class AfterSave(val seconds: Long = 7L * 24 * 60 * 60) : KeywordMemoryExpiry

    @Serializable
    @SerialName("WEEKLY")
    public data class Weekly(
        val dayOfWeek: Int = 1,
        val time: String = "00:00",
        val zoneId: String = "Asia/Shanghai",
    ) : KeywordMemoryExpiry
}

internal fun KeywordMemoryExpiry.expiresAt(savedAt: Long): Long = when (this) {
    is KeywordMemoryExpiry.AfterSave -> savedAt + seconds
    is KeywordMemoryExpiry.Weekly -> {
        val zone = ZoneId.of(zoneId)
        val timeOfDay = LocalTime.parse(time)
        val date = Instant.ofEpochSecond(savedAt).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.nextOrSame(DayOfWeek.of(dayOfWeek)))
        val next = date.atTime(timeOfDay).atZone(zone).toEpochSecond()
        if (next > savedAt) next else date.plusWeeks(1).atTime(timeOfDay).atZone(zone).toEpochSecond()
    }
}

@Serializable
public data class KeywordMemoryPolicy(
    val expiry: KeywordMemoryExpiry = KeywordMemoryExpiry.AfterSave(),
    val allowAllMembersToUpdate: Boolean = false,
    val expiredText: String = "",
)

internal val TargetKind.supportsKeywordMemory: Boolean
    get() = this == TargetKind.GROUP || this == TargetKind.CHANNEL || this == TargetKind.THREAD

internal fun normalizeKeyword(value: String): String = value.trim().replace(ASCII_UPPERCASE) { it.value.lowercase() }

private val ASCII_UPPERCASE = Regex("[A-Z]")

public data class KeywordMemoryConfig(val prefixes: List<String> = listOf("记忆")) {
    private val lookupPrefixes = prefixes.map(::normalizeKeyword).filter(String::isNotBlank).sortedByDescending(String::length)

    internal fun keywordFrom(text: String): String? {
        val maxPrefixLength = lookupPrefixes.firstOrNull()?.length ?: return null
        val start = text.take(maxPrefixLength).replace(ASCII_UPPERCASE) { it.value.lowercase() }
        val prefix = lookupPrefixes.firstOrNull(start::startsWith) ?: return null
        return text.substring(prefix.length).trim().takeIf { it.length in 1..160 }
    }
}

@Serializable
public data class KeywordResponseDefinition(
    val id: Int = 0,
    val keyword: String,
    val aliases: List<String> = emptyList(),
    val requireBotMention: Boolean = false,
    val platformId: String = "*",
    val targetKind: TargetKind? = null,
    val targetId: String = "*",
    val allowGroups: Boolean = true,
    val allowPrivateChats: Boolean = true,
    val defaultBatches: List<MessageBatch> = emptyList(),
    // null 表示静态关键词，只有动态关键词持有群内记忆策略。
    val memory: KeywordMemoryPolicy? = null,
    val updatedAtEpochSeconds: Long = 0,
)

@Serializable
public data class KeywordResponseOverride(
    val id: Int,
    val definitionId: Int,
    val platformId: String,
    val targetKind: TargetKind,
    val targetId: String,
    val editorId: String,
    val batches: List<MessageBatch>,
    val updatedAtEpochSeconds: Long,
    val expiresAtEpochSeconds: Long,
)

@Serializable
public data class KeywordResponseView(
    val definition: KeywordResponseDefinition,
    val overrideCount: Int = 0,
)

@Serializable
public data class KeywordResponseUpdateRequest(
    val id: Int = 0,
    val keyword: String,
    val aliases: List<String> = emptyList(),
    val requireBotMention: Boolean = false,
    val platformId: String = "*",
    val targetKind: TargetKind? = null,
    val targetId: String = "*",
    val allowGroups: Boolean = true,
    val allowPrivateChats: Boolean = true,
    val defaultBatches: List<MessageBatch> = emptyList(),
    val memory: KeywordMemoryPolicy? = null,
)

@Serializable
public data class KeywordResponseOverrideView(
    val override: KeywordResponseOverride,
    val keyword: String,
    val expired: Boolean = false,
    val suspended: Boolean = false,
)

@Serializable
public data class DynamicReplyConfig(
    val textTriggers: List<String> = listOf("原文"),
    val imageTriggers: List<String> = listOf("原图"),
    val textTemplate: String = "{content}",
    val imageTemplate: String = "{images}",
    val platforms: List<DynamicReplyPlatformTemplates> = emptyList(),
)

@Serializable
public data class DynamicReplyPlatformTemplates(
    val platformId: String,
    val textTemplate: String = "",
    val imageTemplate: String = "",
)
