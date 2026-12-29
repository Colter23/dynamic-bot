package top.colter.dynamic

import com.fasterxml.jackson.annotation.JsonIgnore
import com.fasterxml.jackson.annotation.JsonInclude
import kotlin.math.roundToLong
import top.colter.dynamic.core.command.CommandPermissionRule
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.event.SystemNotificationSeverity
import top.colter.dynamic.core.link.LinkVideoQuality
import top.colter.dynamic.core.plugin.MessageSinkRoutingPolicy
import top.colter.dynamic.data.DynamicReplyConfig
import top.colter.dynamic.data.KeywordMemoryConfig

public data class MainDynamicConfig(
    val templates: PushTemplates = PushTemplates(),
    val dynamicReplies: DynamicReplyConfig = DynamicReplyConfig(),
    val keywordMemory: KeywordMemoryConfig = KeywordMemoryConfig(),
    val command: CommandConfig = CommandConfig(),
    val subscription: SubscriptionConfig = SubscriptionConfig(),
    val linkParsing: LinkParsingConfig = LinkParsingConfig(),
    val imageCache: ImageCacheConfig = ImageCacheConfig(),
    val mediaDelivery: MediaDeliveryConfig = MediaDeliveryConfig(),
    val notifications: NotificationConfig = NotificationConfig(),
    val messageRouting: MessageRoutingConfig = MessageRoutingConfig(),
    val delivery: DeliveryConfig = DeliveryConfig(),
    val draw: DrawSettings = DrawSettings(),
    val plugin: PluginConfig = PluginConfig(),
    val pluginCatalog: PluginCatalogConfig = PluginCatalogConfig(),
    val network: NetworkConfig = NetworkConfig(),
    val webAdmin: WebAdminConfig = WebAdminConfig(),
) {
    public companion object {
        public const val CONFIG_ID: String = "main"
    }
}

public data class PushTemplates(
    val platforms: List<PlatformTemplates> = emptyList(),
    @get:JsonInclude(JsonInclude.Include.NON_EMPTY)
    val defaults: Map<String, Map<String, String>> = emptyMap(),
) {
    public fun find(platformId: String, purpose: String, type: String): String? {
        val normalizedPlatform = platformId.trim().lowercase()
        if (normalizedPlatform.isEmpty()) return null
        val platform = platforms.firstOrNull { it.platformId.trim().lowercase() == normalizedPlatform } ?: return null
        return platform.templates.lookup(purpose, type)
    }

    public fun common(purpose: String, type: String): String? = defaults.lookup(purpose, type)

    private fun Map<String, Map<String, String>>.lookup(purpose: String, type: String): String? {
        val normalizedPurpose = purpose.trim().lowercase()
        val normalizedType = type.trim().lowercase()
        val byPurpose = entries.firstOrNull { it.key.trim().lowercase() == normalizedPurpose }?.value ?: return null
        return byPurpose.entries.firstOrNull { it.key.trim().lowercase() == normalizedType }?.value
            ?.takeIf { it.isNotBlank() }
    }

    public companion object {
        public const val DEFAULT_DYNAMIC_TEMPLATE: String = "{draw}\n{name}@动态\n{link}"
        public const val DEFAULT_LIVE_STARTED_TEMPLATE: String = "{draw}\n{name}@直播\n{title}\n{link}"
        public const val DEFAULT_LIVE_ENDED_TEMPLATE: String = "{name} 直播结束啦!\n直播时长：{duration}"
        public const val DEFAULT_LINK_TEMPLATE: String = "{draw}"

        public fun of(platformId: String, purpose: String, type: String, template: String): PushTemplates =
            forPlatform(platformId, Triple(purpose, type, template))

        public fun forPlatform(platformId: String, vararg entries: Triple<String, String, String>): PushTemplates {
            val grouped = linkedMapOf<String, LinkedHashMap<String, String>>()
            entries.forEach { (purpose, type, template) ->
                if (template.isNotBlank()) {
                    grouped.getOrPut(purpose.trim().lowercase()) { linkedMapOf() }[type.trim().lowercase()] = template
                }
            }
            return if (grouped.isEmpty()) PushTemplates() else PushTemplates(
                platforms = listOf(PlatformTemplates(platformId.trim().lowercase(), grouped)),
            )
        }
    }
}

public data class PlatformTemplates(
    val platformId: String = "",
    val templates: Map<String, Map<String, String>> = emptyMap(),
)

public data class WebAdminConfig(
    val enabled: Boolean = true,
    val host: String = "127.0.0.1",
    val port: Int = 2233,
    val token: String = "",
    val logBufferCapacity: Int = 1_000,
)

public data class PluginCatalogConfig(
    val url: String = DEFAULT_URL,
    val cacheSeconds: Long = 600,
    val downloadTimeoutSeconds: Double = 60.0,
    val maxDownloadMegabytes: Double = 200.0,
) {
    @get:JsonIgnore
    public val maxDownloadBytes: Long
        get() = megabytesToBytes(maxDownloadMegabytes)

    public companion object {
        public const val DEFAULT_URL: String =
            "https://raw.githubusercontent.com/Colter23/dynamic-bot/main/plugins/catalog.json"
    }
}

public data class PluginConfig(
    val hookTimeoutSeconds: Long = DEFAULT_HOOK_TIMEOUT_SECONDS,
) {
    public companion object {
        public const val DEFAULT_HOOK_TIMEOUT_SECONDS: Long = 60
    }
}

public data class NetworkConfig(
    val proxy: NetworkProxyConfig = NetworkProxyConfig(),
)

public data class NetworkProxyConfig(
    val enabled: Boolean = false,
    val type: NetworkProxyType = NetworkProxyType.HTTP,
    val host: String = "",
    val port: Int = 7890,
)

public enum class NetworkProxyType {
    HTTP,
    SOCKS,
}

public data class SubscriptionConfig(
    val autoFollowPublisherOnSubscribe: Boolean = true,
    val unfollowWhenNoSubscribers: Boolean = false,
)

public data class LinkParsingConfig(
    val autoParseEnabled: Boolean = true,
    val fallbackTriggerMode: LinkParseTriggerMode = LinkParseTriggerMode.MENTION_ONLY,
    val maxLinksPerMessage: Int = 1,
    val autoDedupeTtlSeconds: Double = 60.0,
    val progressReply: LinkParseProgressReplyConfig = LinkParseProgressReplyConfig(),
    val videoDownload: LinkVideoDownloadConfig = LinkVideoDownloadConfig(),
    val platformCardLinksEnabled: Boolean = false,
)

public enum class LinkParseTriggerMode {
    DISABLED,
    MENTION_ONLY,
    ALWAYS,
}

public data class LinkParseProgressReplyConfig(
    val text: String = "链接解析中，请稍候...",
    val recallOnComplete: Boolean = true,
)

public data class LinkVideoDownloadConfig(
    val maxDurationSeconds: Long = 300,
    val maxFileMegabytes: Double = 0.0,
    val quality: LinkVideoQuality = LinkVideoQuality.P720,
    val ffmpegPath: String = "",
    val cacheRoot: String = "data/videos",
    val timeoutSeconds: Double = 600.0,
    val maxConcurrentDownloads: Int = 1,
    val cleanupMaxIdleDays: Long = 7,
    val prompts: LinkVideoDownloadPromptConfig = LinkVideoDownloadPromptConfig(),
) {
    @get:JsonIgnore
    public val maxFileBytes: Long
        get() = megabytesToBytes(maxFileMegabytes)
}

public data class LinkVideoDownloadPromptConfig(
    val downloading: String = "视频下载中，请稍候...",
    val failed: String = "视频下载或推送未完成：{reason}。",
)

public data class ImageCacheConfig(
    val sourceRoot: String = "data/images/source",
    val renderedRoot: String = "data/images/draw",
    val downloadTimeoutSeconds: Double = 10.0,
    val maxImageMegabytes: Double = 20.0,
    val maxConcurrentDownloads: Int = 8,
    val memoryMaxMegabytes: Double = 128.0,
    val memoryMaxEntries: Int = 512,
    val cleanupCron: String = "0 4 * * *",
    val sourceCleanup: ImageCleanupConfig = ImageCleanupConfig(),
    val renderedCleanup: ImageCleanupConfig = ImageCleanupConfig(),
) {
    @get:JsonIgnore
    public val maxImageBytes: Long
        get() = megabytesToBytes(maxImageMegabytes)

    @get:JsonIgnore
    public val memoryMaxBytes: Long
        get() = megabytesToBytes(memoryMaxMegabytes)
}

public data class ImageCleanupConfig(
    val enabled: Boolean = true,
    val maxIdleDays: Long = 30,
)

public data class MediaDeliveryConfig(
    val defaultProfileId: String = "auto",
    val profiles: List<MediaDeliveryProfile> = listOf(MediaDeliveryProfile()),
)

public data class MediaDeliveryProfile(
    val id: String = "auto",
    val name: String = "自动",
    val type: MediaDeliveryType = MediaDeliveryType.AUTO,
    val localFile: MediaDeliveryLocalFileConfig = MediaDeliveryLocalFileConfig(),
    val signedUrl: MediaDeliverySignedUrlConfig = MediaDeliverySignedUrlConfig(),
    val base64Fallback: MediaDeliveryBase64FallbackConfig = MediaDeliveryBase64FallbackConfig(),
    val auto: MediaDeliveryAutoConfig = MediaDeliveryAutoConfig(),
)

public data class MediaDeliveryLocalFileConfig(
    val pathMappings: List<MediaDeliveryPathMapping> = emptyList(),
)

public data class MediaDeliverySignedUrlConfig(
    val publicBaseUrl: String = "",
    val ttlSeconds: Int = 1_800,
    val signingSecret: String = "",
)

public data class MediaDeliveryBase64FallbackConfig(
    val maxMegabytes: Double = 8.0,
) {
    @get:JsonIgnore
    public val maxBytes: Long
        get() = megabytesToBytes(maxMegabytes)
}

public data class MediaDeliveryAutoConfig(
    val probeCacheMinutes: Int = 30,
    val failedProbeCacheMinutes: Int = 5,
)

public data class MediaDeliveryPathMapping(
    val botRoot: String = "",
    val clientRoot: String = "",
    val enabled: Boolean = true,
)

public enum class MediaDeliveryType {
    AUTO,
    LOCAL_FILE,
    SIGNED_URL,
    BASE64,
}

public data class NotificationConfig(
    val enabled: Boolean = true,
    val minSeverity: SystemNotificationSeverity = SystemNotificationSeverity.WARN,
    val dedupeSeconds: Int = 300,
    val routeMonitorIntervalSeconds: Int = 30,
    val routeUnavailableNotifyDelaySeconds: Int = 120,
    val adminTargets: List<NotificationTargetConfig> = emptyList(),
)

public data class NotificationTargetConfig(
    val platformId: String = "",
    val targetKind: TargetKind = TargetKind.USER,
    val externalId: String = "",
    val scopeId: String? = null,
    val threadId: String? = null,
    val accountId: String? = null,
    val name: String = "",
    val enabled: Boolean = true,
)

public data class DeliveryConfig(
    val maxAttempts: Int = 3,
    val retryDelaySeconds: Double = 30.0,
    val dispatchConcurrency: Int = 4,
    val lockTtlSeconds: Double = 120.0,
    val historyRetentionDays: Long = 30,
    val cleanupCron: String = "30 4 * * *",
)

public data class MessageRoutingConfig(
    val defaultPolicy: MessageSinkRoutingPolicy = MessageSinkRoutingPolicy(),
    val platformPolicies: List<MessagePlatformRoutingPolicy> = emptyList(),
) {
    public fun policyFor(platformId: String): MessageSinkRoutingPolicy {
        val normalized = platformId.trim().lowercase()
        return platformPolicies
            .firstOrNull { it.platformId.trim().lowercase() == normalized }
            ?.policy
            ?: defaultPolicy
    }
}

public data class MessagePlatformRoutingPolicy(
    val platformId: String,
    val policy: MessageSinkRoutingPolicy = MessageSinkRoutingPolicy(),
)

public const val DRAW_BASE_WIDTH: Int = 1000
public const val DRAW_SCALE_MIN: Double = 0.32
public const val DRAW_SCALE_MAX: Double = 4.0

public data class DrawSettings(
    val layout: String = "default",
    val outputFormat: DrawOutputFormat = DrawOutputFormat.PNG,
    val themeColors: String = "#FE65A6",
    val autoTheme: Boolean = true,
    val ornament: DrawOrnament = DrawOrnament.LOGO,
    val scale: Double = 1.0,
    val font: DrawFontSettings = DrawFontSettings(),
    val platformLayouts: Map<String, String> = emptyMap(),
)

public data class DrawFontSettings(
    val text: String = "",
    val emoji: String = "",
    val typography: DrawTypographySettings = DrawTypographySettings(),
)

public data class DrawTypographySettings(
    val autoNormalize: Boolean = true,
    val lineHeightScale: Double = 1.0,
    val letterSpacingEm: Double = 0.0,
)

public enum class DrawOutputFormat {
    WEBP,
    PNG,
}

public enum class DrawOrnament {
    LOGO,
    QRCODE,
    NONE,
}

public data class CommandConfig(
    val prefix: String = "/db",
    val receiveMode: CommandReceiveMode = CommandReceiveMode.PRIMARY_OR_MENTIONED,
    val requirePermissionRule: Boolean = true,
    val permissions: List<CommandPermissionRule> = emptyList(),
)

public enum class CommandReceiveMode {
    ANY,
    PRIMARY_OR_MENTIONED,
    MENTIONED_ONLY,
}

private const val BYTES_PER_MEGABYTE: Long = 1024L * 1024L

private fun megabytesToBytes(megabytes: Double): Long {
    if (megabytes <= 0.0) return 0L
    return (megabytes * BYTES_PER_MEGABYTE.toDouble())
        .roundToLong()
        .coerceAtLeast(1L)
}
