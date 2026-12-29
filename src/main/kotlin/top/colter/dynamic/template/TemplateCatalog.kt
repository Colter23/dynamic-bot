package top.colter.dynamic.template

import kotlinx.serialization.Serializable
import top.colter.dynamic.PushTemplates
import top.colter.dynamic.core.plugin.MessageButtonLimits
import top.colter.dynamic.core.plugin.MessageFormatPreviewMode
import top.colter.dynamic.core.plugin.MessageTemplateFieldGroup
import top.colter.dynamic.core.plugin.MessageTemplateSyntax
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes

@Serializable
public data class TemplateFieldDto(
    val key: String,
    val label: String,
    val group: String = "content",
    val dependency: String? = null,
    val description: String = "",
    val sampleValue: String = "",
)

@Serializable
public data class TemplatePurposeDto(
    val id: String,
    val label: String,
)

@Serializable
public data class TemplatePlatformDto(
    val id: String,
    val name: String,
    val pluginId: String? = null,
    val loaded: Boolean = true,
)

@Serializable
public data class TemplateSlotDto(
    val platformId: String,
    val purpose: String,
    val purposeLabel: String,
    val type: String,
    val label: String,
    val description: String = "",
    val defaultTemplate: String,
    val pluginDeclared: Boolean = false,
    val allowMentionAll: Boolean = false,
    val fields: List<String> = emptyList(),
    val extraFields: List<TemplateFieldDto> = emptyList(),
    val sampleValues: Map<String, String> = emptyMap(),
    val loaded: Boolean = true,
)

@Serializable
public data class TemplateCatalogDto(
    val fields: List<TemplateFieldDto>,
    val purposes: List<TemplatePurposeDto> = emptyList(),
    val platforms: List<TemplatePlatformDto> = emptyList(),
    val slots: List<TemplateSlotDto> = emptyList(),
    val commonSlots: List<TemplateSlotDto> = emptyList(),
    val sinks: List<TemplateSinkDto> = emptyList(),
    val formats: List<TemplateFormatDto> = emptyList(),
)

@Serializable
public data class TemplateSinkDto(val id: String, val name: String)

@Serializable
public data class TemplateFormatSnippetDto(val label: String, val snippet: String, val description: String = "")

@Serializable
public data class TemplateFormatDto(
    val id: String,
    val label: String,
    val description: String = "",
    val placeholder: String = "",
    val previewMode: String = MessageFormatPreviewMode.PLAIN.name,
    val allowMentionAll: Boolean = false,
    val snippets: List<TemplateFormatSnippetDto> = emptyList(),
    val providerPluginIds: List<String> = emptyList(),
    val supportedSinkIds: List<String> = emptyList(),
    val supportedSinkNames: List<String> = emptyList(),
    val buttonLimits: MessageButtonLimits? = null,
    val syntax: MessageTemplateSyntax = MessageTemplateSyntax.PLAIN,
    val supportsVideo: Boolean = true,
    val automaticRichText: Boolean? = null,
)

public object TemplateCatalog {
    public val BUILTIN_PURPOSE_ORDER: List<String> = listOf(
        TemplatePurposes.SUBSCRIPTION,
        TemplatePurposes.LINK_PARSING,
        TemplatePurposes.MANUAL_QUERY,
    )

    public val fields: List<TemplateFieldDto> = listOf(
        TemplateFieldDto("draw", "绘图", "media", "draw", sampleValue = "【绘图】"),
        TemplateFieldDto("images", "动态图片", "media", sampleValue = "【图片 1】\n【图片 2】"),
        TemplateFieldDto("cover", "封面", "media", sampleValue = "【封面图】"),
        TemplateFieldDto("video", "视频（仅链接解析可下载）", "media", "video", sampleValue = "【视频文件】"),
        TemplateFieldDto("name", "发布者名称", "identity", sampleValue = "示例发布者"),
        TemplateFieldDto("uid", "发布者 ID", "identity", sampleValue = "000000000"),
        TemplateFieldDto("id", "内容 ID", "identity", sampleValue = "987654321"),
        TemplateFieldDto("did", "动态 ID", "identity", sampleValue = "987654321"),
        TemplateFieldDto("rid", "直播间 ID", "identity", sampleValue = "230001"),
        TemplateFieldDto("kind", "内容类型", "identity", sampleValue = "内容"),
        TemplateFieldDto("atAll", "@全体（仅已启用的订阅群，不能放入合并转发）", "identity", sampleValue = "@全体"),
        TemplateFieldDto("title", "标题", "content", sampleValue = "示例标题"),
        TemplateFieldDto("content", "正文 / 描述", "content", sampleValue = "这里是示例正文内容。"),
        TemplateFieldDto("time", "发布时间", "content", sampleValue = "2026年06月16日 20:30:00"),
        TemplateFieldDto("area", "直播分区", "content", sampleValue = "科技 / 编程"),
        TemplateFieldDto("startTime", "开播时间", "content", sampleValue = "2026年06月16日 20:30:00"),
        TemplateFieldDto("endTime", "下播时间", "content", sampleValue = "2026年06月16日 22:04:00"),
        TemplateFieldDto("duration", "时长", "content", sampleValue = "1h 34m"),
        TemplateFieldDto("size", "视频大小", "content", "video", sampleValue = "18.5 MB"),
        TemplateFieldDto("link", "主链接", "content", sampleValue = "https://example.com/post"),
        TemplateFieldDto("url", "主链接（别名）", "content", sampleValue = "https://example.com/post"),
        TemplateFieldDto("links", "附加链接", "content", sampleValue = "https://example.com/detail"),
        TemplateFieldDto("stats", "统计数据", "stats", sampleValue = "12.3万播放 / 456弹幕 / 789点赞"),
        TemplateFieldDto("play", "播放", "stats", sampleValue = "12.3万"),
        TemplateFieldDto("danmaku", "弹幕", "stats", sampleValue = "456"),
        TemplateFieldDto("like", "点赞", "stats", sampleValue = "789"),
        TemplateFieldDto("coin", "投币", "stats", sampleValue = "123"),
        TemplateFieldDto("favorite", "收藏", "stats", sampleValue = "234"),
        TemplateFieldDto("comment", "评论", "stats", sampleValue = "56"),
        TemplateFieldDto("share", "分享", "stats", sampleValue = "18"),
        TemplateFieldDto("repost", "转发", "stats", sampleValue = "32"),
        TemplateFieldDto("online", "人气", "stats", sampleValue = "1.2万"),
        TemplateFieldDto("follow", "关注", "stats", sampleValue = "5.6万"),
    )

    public fun groupId(group: MessageTemplateFieldGroup): String = group.name.lowercase()

    public fun purposeLabel(purpose: String, customLabel: String = ""): String = when (purpose.trim().lowercase()) {
        TemplatePurposes.SUBSCRIPTION -> "订阅推送"
        TemplatePurposes.LINK_PARSING -> "链接解析"
        TemplatePurposes.MANUAL_QUERY -> "最新动态查询"
        else -> customLabel.trim().ifBlank { purpose.trim() }
    }

    public fun builtinTypeLabel(type: String): String? = when (type.trim().lowercase()) {
        TemplateTypes.DYNAMIC -> "动态"
        TemplateTypes.LIVE_STARTED -> "开播"
        TemplateTypes.LIVE_ENDED -> "下播"
        TemplateTypes.VIDEO -> "视频"
        TemplateTypes.LIVE -> "直播间"
        TemplateTypes.USER -> "用户"
        TemplateTypes.LINK -> "其他链接"
        else -> null
    }

    public fun builtinTypesFor(purpose: String): List<String> = when (purpose.trim().lowercase()) {
        TemplatePurposes.SUBSCRIPTION -> listOf(TemplateTypes.DYNAMIC, TemplateTypes.LIVE_STARTED, TemplateTypes.LIVE_ENDED)
        TemplatePurposes.LINK_PARSING -> listOf(
            TemplateTypes.DYNAMIC,
            TemplateTypes.VIDEO,
            TemplateTypes.LIVE,
            TemplateTypes.USER,
            TemplateTypes.LINK,
        )
        TemplatePurposes.MANUAL_QUERY -> listOf(TemplateTypes.DYNAMIC)
        else -> emptyList()
    }

    public fun defaultTemplateFor(purpose: String, type: String): String {
        val normalizedPurpose = purpose.trim().lowercase()
        val normalizedType = type.trim().lowercase()
        if (normalizedPurpose == TemplatePurposes.LINK_PARSING && normalizedType != TemplateTypes.DYNAMIC) {
            return PushTemplates.DEFAULT_LINK_TEMPLATE
        }
        return when (normalizedType) {
            TemplateTypes.LIVE_STARTED -> PushTemplates.DEFAULT_LIVE_STARTED_TEMPLATE
            TemplateTypes.LIVE_ENDED -> PushTemplates.DEFAULT_LIVE_ENDED_TEMPLATE
            TemplateTypes.DYNAMIC -> PushTemplates.DEFAULT_DYNAMIC_TEMPLATE
            else -> PushTemplates.DEFAULT_LINK_TEMPLATE
        }
    }

    public fun defaultFieldsFor(purpose: String, type: String): List<String> {
        val normalizedPurpose = purpose.trim().lowercase()
        val normalizedType = type.trim().lowercase()
        val common = listOf("name", "uid", "id", "link", "url")
        if (normalizedPurpose == TemplatePurposes.LINK_PARSING) {
            val base = common + listOf("draw", "cover", "title", "content", "kind", "time", "stats", "duration")
            return when (normalizedType) {
                TemplateTypes.VIDEO -> base + listOf("video", "size")
                TemplateTypes.DYNAMIC -> common + listOf("draw", "did", "title", "time", "content", "images", "links", "cover", "video", "size")
                else -> base
            }
        }
        val withAtAll = if (normalizedPurpose == TemplatePurposes.SUBSCRIPTION) common + "atAll" else common
        return when (normalizedType) {
            TemplateTypes.LIVE_STARTED -> withAtAll + listOf("draw", "rid", "time", "title", "area", "cover")
            TemplateTypes.LIVE_ENDED -> withAtAll + listOf("rid", "title", "area", "startTime", "endTime", "duration")
            else -> withAtAll + listOf("draw", "did", "title", "time", "content", "images", "links", "video", "size")
        }
    }

    internal fun builtinSlot(platformId: String, purpose: String, type: String): TemplateSlotDto =
        TemplateSlotDto(
            platformId = platformId,
            purpose = purpose,
            purposeLabel = purposeLabel(purpose),
            type = type,
            label = builtinTypeLabel(type) ?: type,
            defaultTemplate = defaultTemplateFor(purpose, type),
            pluginDeclared = false,
            allowMentionAll = purpose == TemplatePurposes.SUBSCRIPTION,
            fields = defaultFieldsFor(purpose, type),
            loaded = true,
        )

    public fun builtinSlotsFor(
        platformId: String,
        hasPublisherSource: Boolean,
        hasLiveSource: Boolean,
        hasLinkResolver: Boolean,
        hasLatestUpdate: Boolean,
    ): List<TemplateSlotDto> {
        val pid = platformId.trim().lowercase()
        val slots = mutableListOf<TemplateSlotDto>()
        fun addSlot(purpose: String, type: String) {
            slots += builtinSlot(pid, purpose, type)
        }
        if (hasPublisherSource) addSlot(TemplatePurposes.SUBSCRIPTION, TemplateTypes.DYNAMIC)
        if (hasLiveSource) {
            addSlot(TemplatePurposes.SUBSCRIPTION, TemplateTypes.LIVE_STARTED)
            addSlot(TemplatePurposes.SUBSCRIPTION, TemplateTypes.LIVE_ENDED)
        }
        if (hasLinkResolver) {
            builtinTypesFor(TemplatePurposes.LINK_PARSING).forEach { type ->
                addSlot(TemplatePurposes.LINK_PARSING, type)
            }
        }
        if (hasLatestUpdate) addSlot(TemplatePurposes.MANUAL_QUERY, TemplateTypes.DYNAMIC)
        return slots
    }

    public fun describe(): TemplateCatalogDto = TemplateCatalogDto(fields = fields)
}
