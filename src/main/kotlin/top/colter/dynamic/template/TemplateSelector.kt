package top.colter.dynamic.template

import top.colter.dynamic.PushTemplates
import top.colter.dynamic.core.data.SourceEventType
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.event.SourceUpdateDeliveryMode
import top.colter.dynamic.core.link.LinkKinds
import top.colter.dynamic.core.link.LinkResolution
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes

public data class SelectedTemplate(
    val template: String,
    val source: String,
    val platformId: String,
    val purpose: String,
    val type: String,
    val knownFields: Set<String> = MessageTemplateEngine.knownFields,
    val slot: TemplateSlotDto? = null,
)

public object TemplateSelector {
    public fun purposeOf(mode: SourceUpdateDeliveryMode): String = when (mode) {
        SourceUpdateDeliveryMode.SUBSCRIPTION -> TemplatePurposes.SUBSCRIPTION
        SourceUpdateDeliveryMode.LINK_PREVIEW -> TemplatePurposes.LINK_PARSING
        SourceUpdateDeliveryMode.MANUAL_QUERY -> TemplatePurposes.MANUAL_QUERY
    }

    public fun typeOf(update: SourceUpdate): String {
        update.templateType?.trim()?.lowercase()?.takeIf { TemplateTypes.isValidId(it) }?.let { return it }
        return when (update.eventType) {
            SourceEventType.LIVE_STARTED -> TemplateTypes.LIVE_STARTED
            SourceEventType.LIVE_ENDED -> TemplateTypes.LIVE_ENDED
            else -> TemplateTypes.DYNAMIC
        }
    }

    public fun typeOf(resolution: LinkResolution): String = when (resolution) {
        is LinkResolution.Dynamic -> {
            resolution.templateType?.trim()?.lowercase()?.takeIf { TemplateTypes.isValidId(it) }
                ?: resolution.parsedLink.kind.trim().lowercase()
                    .takeIf { it.isNotBlank() && it != LinkKinds.DYNAMIC && TemplateTypes.isValidId(it) }
                ?: typeOf(resolution.update)
        }
        is LinkResolution.Preview -> {
            resolution.templateType?.trim()?.lowercase()?.takeIf { TemplateTypes.isValidId(it) }
                ?: resolution.preview.kind.trim().lowercase().takeIf { TemplateTypes.isValidId(it) }
                ?: TemplateTypes.LINK
        }
        else -> TemplateTypes.LINK
    }

    public fun select(
        templates: PushTemplates,
        platformId: String,
        purpose: String,
        type: String,
        slotResolver: (platformId: String, purpose: String, type: String) -> TemplateSlotDto? = { _, _, _ -> null },
    ): SelectedTemplate {
        val pid = platformId.trim().lowercase()
        val normalizedPurpose = purpose.trim().lowercase()
        val normalizedType = type.trim().lowercase()
        fun selectFor(targetPurpose: String): SelectedTemplate {
            val slot = slotResolver(pid, targetPurpose, normalizedType)?.takeIf { it.loaded }
            val platform = templates.find(pid, targetPurpose, normalizedType)
            val common = templates.common(targetPurpose, normalizedType)
            if (targetPurpose == TemplatePurposes.MANUAL_QUERY && platform == null && common == null && slot?.pluginDeclared != true) {
                return selectFor(TemplatePurposes.SUBSCRIPTION).copy(purpose = targetPurpose, source = "复用订阅推送")
            }
            val source = when {
                platform != null -> "平台配置"
                common != null -> "通用模板"
                slot?.pluginDeclared == true -> "插件默认"
                else -> "内置默认"
            }
            return SelectedTemplate(
                template = platform ?: common ?: slot?.defaultTemplate ?: TemplateCatalog.defaultTemplateFor(targetPurpose, normalizedType),
                source = source,
                platformId = pid,
                purpose = targetPurpose,
                type = normalizedType,
                knownFields = MessageTemplateEngine.knownFields + slot?.extraFields.orEmpty().map { it.key },
                slot = slot,
            )
        }
        return selectFor(normalizedPurpose)
    }
}
