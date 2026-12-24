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
        val slot = slotResolver(pid, normalizedPurpose, normalizedType)
        val knownFields = MessageTemplateEngine.knownFields + slot?.extraFields?.map { it.key }.orEmpty()

        templates.find(pid, normalizedPurpose, normalizedType)?.let {
            return SelectedTemplate(it, "平台配置", pid, normalizedPurpose, normalizedType, knownFields, slot)
        }
        if (slot != null && slot.loaded) {
            val source = if (slot.pluginDeclared) "插件默认" else "内置默认"
            return SelectedTemplate(slot.defaultTemplate, source, pid, normalizedPurpose, normalizedType, knownFields, slot)
        }
        // 插件未单独申请 manual_query 时，自动复用同平台的 subscription 模板。
        if (normalizedPurpose == TemplatePurposes.MANUAL_QUERY && slot == null) {
            val subSlot = slotResolver(pid, TemplatePurposes.SUBSCRIPTION, normalizedType)
            val subKnown = knownFields + subSlot?.extraFields?.map { it.key }.orEmpty()
            val subTemplate = templates.find(pid, TemplatePurposes.SUBSCRIPTION, normalizedType)
                ?: subSlot?.defaultTemplate
                ?: templates.legacyDefaults[TemplatePurposes.SUBSCRIPTION]?.get(normalizedType)?.takeIf { it.isNotBlank() }
                ?: TemplateCatalog.defaultTemplateFor(TemplatePurposes.SUBSCRIPTION, normalizedType)
            return SelectedTemplate(subTemplate, "复用订阅推送", pid, normalizedPurpose, normalizedType, subKnown, subSlot)
        }
        templates.legacyDefaults[normalizedPurpose]?.get(normalizedType)?.takeIf { it.isNotBlank() }?.let {
            return SelectedTemplate(it, "迁移默认", pid, normalizedPurpose, normalizedType, knownFields, slot)
        }
        return SelectedTemplate(
            template = TemplateCatalog.defaultTemplateFor(normalizedPurpose, normalizedType),
            source = "内置默认",
            platformId = pid,
            purpose = normalizedPurpose,
            type = normalizedType,
            knownFields = knownFields,
            slot = slot,
        )
    }
}
