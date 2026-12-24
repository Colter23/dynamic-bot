package top.colter.dynamic.template

import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.data.PlatformCapability
import top.colter.dynamic.core.link.LinkResolver
import top.colter.dynamic.core.plugin.MessageTemplateProvider
import top.colter.dynamic.core.plugin.PublisherLatestUpdateProvider
import top.colter.dynamic.core.plugin.PublisherLookupPlugin
import top.colter.dynamic.core.plugin.PublisherSourcePlugin
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes
import top.colter.dynamic.core.tools.loggerFor
import top.colter.dynamic.plugin.PluginHandle

private val catalogLogger = loggerFor<TemplateCatalogService>()

/** 汇总插件申报的模板槽位、老插件按能力推导的槽位，以及配置中保留的离线条目。 */
public class TemplateCatalogService(
    private val templateProviderHandles: () -> List<PluginHandle<MessageTemplateProvider>> = { emptyList() },
    private val publisherLookupHandles: () -> List<PluginHandle<PublisherLookupPlugin>> = { emptyList() },
    private val publisherSourceHandles: () -> List<PluginHandle<PublisherSourcePlugin>> = { emptyList() },
    private val linkResolverHandles: () -> List<PluginHandle<LinkResolver>> = { emptyList() },
    private val latestUpdateHandles: () -> List<PluginHandle<PublisherLatestUpdateProvider>> = { emptyList() },
    private val configProvider: () -> MainDynamicConfig = { MainDynamicConfig() },
) {
    public fun describe(
        sinks: List<TemplateSinkDto> = emptyList(),
        formats: List<TemplateFormatDto> = emptyList(),
    ): TemplateCatalogDto {
        val (platforms, slots) = collect()
        val purposeOrder = TemplateCatalog.BUILTIN_PURPOSE_ORDER.withIndex().associate { (i, id) -> id to i }
        val purposes = slots
            .distinctBy { it.purpose }
            .map { TemplatePurposeDto(it.purpose, it.purposeLabel) }
            .sortedWith(compareBy<TemplatePurposeDto>({ purposeOrder[it.id] ?: Int.MAX_VALUE }, { it.id }))
        return TemplateCatalogDto(
            fields = TemplateCatalog.fields,
            purposes = purposes,
            platforms = platforms,
            slots = slots,
            sinks = sinks,
            formats = formats,
        )
    }

    public fun findSlot(platformId: String, purpose: String, type: String): TemplateSlotDto? {
        val pid = platformId.trim().lowercase()
        val normalizedPurpose = purpose.trim().lowercase()
        val normalizedType = type.trim().lowercase()
        return collect().second.firstOrNull {
            it.platformId == pid && it.purpose == normalizedPurpose && it.type == normalizedType
        }
    }

    private fun collect(): Pair<List<TemplatePlatformDto>, List<TemplateSlotDto>> {
        data class PlatformMeta(
            val id: String,
            var name: String = id,
            var pluginId: String? = null,
            var loaded: Boolean = false,
            var hasLookupName: Boolean = false,
            var hasPublisherSource: Boolean = false,
            var hasLiveSource: Boolean = false,
            var hasLinkResolver: Boolean = false,
            var hasLatestUpdate: Boolean = false,
            var hasTemplateProvider: Boolean = false,
        )

        val platforms = linkedMapOf<String, PlatformMeta>()
        fun touch(rawPlatformId: String, pluginId: String? = null, pluginName: String? = null, loaded: Boolean = true): PlatformMeta {
            val id = rawPlatformId.trim().lowercase()
            val meta = platforms.getOrPut(id) { PlatformMeta(id = id) }
            if (loaded) meta.loaded = true
            if (meta.pluginId == null && !pluginId.isNullOrBlank()) meta.pluginId = pluginId
            if (!meta.hasLookupName && !pluginName.isNullOrBlank() && meta.name == meta.id) {
                meta.name = pluginName
            }
            return meta
        }

        val declaredSlots = linkedMapOf<String, LinkedHashMap<String, TemplateSlotDto>>()
        templateProviderHandles().forEach { handle ->
            val provider = handle.instance
            val meta = touch(provider.platformId.value, handle.info.descriptor.id, handle.info.descriptor.name)
            meta.hasTemplateProvider = true
            val entries = runCatching { provider.messageTemplates }.getOrElse { error ->
                catalogLogger.warn(error) { "读取插件消息模板声明失败：pluginId=${handle.info.descriptor.id}" }
                emptyList()
            }
            val slotMap = declaredSlots.getOrPut(meta.id) { linkedMapOf() }
            entries.forEach { slot ->
                val purpose = slot.purpose.trim().lowercase()
                val type = slot.type.trim().lowercase()
                val extraDtos = slot.extraFields.map { field ->
                    TemplateFieldDto(
                        key = field.key,
                        label = field.label,
                        group = TemplateCatalog.groupId(field.group),
                        dependency = field.dependency,
                        description = field.description,
                        sampleValue = field.sampleValue,
                    )
                }
                val mergedFields = (slot.fields + extraDtos.map { it.key }).distinct()
                val isDeclaredExtension = !TemplatePurposes.isBuiltin(purpose) || type !in TemplateCatalog.builtinTypesFor(purpose)
                slotMap["$purpose::$type"] = TemplateSlotDto(
                    platformId = meta.id,
                    purpose = purpose,
                    purposeLabel = TemplateCatalog.purposeLabel(purpose, slot.purposeLabel),
                    type = type,
                    label = slot.label,
                    description = slot.description,
                    defaultTemplate = slot.defaultTemplate,
                    pluginDeclared = isDeclaredExtension,
                    allowMentionAll = slot.allowMentionAll,
                    fields = mergedFields,
                    extraFields = extraDtos,
                    sampleValues = slot.sampleValues,
                    loaded = true,
                )
            }
        }

        publisherLookupHandles().forEach { handle ->
            val plugin = handle.instance
            val meta = touch(plugin.platformId.value, handle.info.descriptor.id, handle.info.descriptor.name)
            val displayName = plugin.platformDescriptor.displayName.trim()
            if (displayName.isNotEmpty()) {
                meta.name = displayName
                meta.hasLookupName = true
            }
            if (PlatformCapability.PUBLISHER_SOURCE in plugin.platformDescriptor.capabilities) meta.hasPublisherSource = true
            if (PlatformCapability.LIVE_SOURCE in plugin.platformDescriptor.capabilities) meta.hasLiveSource = true
            if (PlatformCapability.LINK_RESOLVER in plugin.platformDescriptor.capabilities) meta.hasLinkResolver = true
        }
        publisherSourceHandles().forEach { handle ->
            touch(handle.instance.platformId.value, handle.info.descriptor.id, handle.info.descriptor.name).hasPublisherSource = true
        }
        linkResolverHandles().forEach { handle ->
            touch(handle.instance.platformId.value, handle.info.descriptor.id, handle.info.descriptor.name).hasLinkResolver = true
        }
        latestUpdateHandles().forEach { handle ->
            touch(handle.instance.platformId.value, handle.info.descriptor.id, handle.info.descriptor.name).hasLatestUpdate = true
        }

        val slotIndex = linkedMapOf<String, TemplateSlotDto>()
        val purposeOrder = TemplateCatalog.BUILTIN_PURPOSE_ORDER.withIndex().associate { (i, id) -> id to i }

        platforms.values.sortedBy { it.id }.forEach { meta ->
            val platformSlots = if (meta.hasTemplateProvider) {
                declaredSlots[meta.id]?.values.orEmpty().toList()
            } else {
                TemplateCatalog.builtinSlotsFor(
                    platformId = meta.id,
                    hasPublisherSource = meta.hasPublisherSource,
                    hasLiveSource = meta.hasLiveSource,
                    hasLinkResolver = meta.hasLinkResolver,
                    hasLatestUpdate = meta.hasLatestUpdate,
                )
            }
            platformSlots.forEach { slot ->
                slotIndex["${slot.platformId}::${slot.purpose}::${slot.type}"] = slot
            }
        }

        // 保留配置中已保存但当前无活跃插件或声明的条目，确保停用/卸载不丢配置。
        configProvider().templates.platforms.forEach { configured ->
            val pid = configured.platformId.trim().lowercase()
            if (pid.isEmpty()) return@forEach
            val meta = touch(pid, loaded = false)
            configured.templates.forEach { (rawPurpose, types) ->
                val purpose = rawPurpose.trim().lowercase()
                if (!TemplatePurposes.isValidId(purpose)) return@forEach
                types.forEach { (rawType, value) ->
                    val type = rawType.trim().lowercase()
                    if (value.isBlank() || !TemplateTypes.isValidId(type)) return@forEach
                    val key = "$pid::$purpose::$type"
                    if (key !in slotIndex) {
                        slotIndex[key] = TemplateSlotDto(
                            platformId = pid,
                            purpose = purpose,
                            purposeLabel = TemplateCatalog.purposeLabel(purpose),
                            type = type,
                            label = TemplateCatalog.builtinTypeLabel(type) ?: type,
                            defaultTemplate = TemplateCatalog.defaultTemplateFor(purpose, type),
                            pluginDeclared = !TemplatePurposes.isBuiltin(purpose) || type !in TemplateCatalog.builtinTypesFor(purpose),
                            allowMentionAll = purpose == TemplatePurposes.SUBSCRIPTION,
                            fields = TemplateCatalog.defaultFieldsFor(purpose, type),
                            loaded = meta.loaded,
                        )
                    }
                }
            }
        }

        val sortedPlatforms = platforms.values
            .sortedBy { it.id }
            .map { TemplatePlatformDto(id = it.id, name = it.name, pluginId = it.pluginId, loaded = it.loaded) }
        val sortedSlots = slotIndex.values.sortedWith(
            compareBy<TemplateSlotDto>(
                { it.platformId },
                { purposeOrder[it.purpose] ?: Int.MAX_VALUE },
                { it.purpose },
            ),
        )
        return sortedPlatforms to sortedSlots
    }
}
