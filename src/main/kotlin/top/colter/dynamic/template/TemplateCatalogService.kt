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
    private val pluginRevision: () -> Long = { 0L },
    private val configProvider: () -> MainDynamicConfig = { MainDynamicConfig() },
) {
    public fun describe(
        sinks: List<TemplateSinkDto> = emptyList(),
        formats: List<TemplateFormatDto> = emptyList(),
    ): TemplateCatalogDto {
        val catalog = active()
        val platforms = catalog.platforms.toMutableList()
        val slots = catalog.slots.values.toMutableList()
        // 已停用或不再声明的条目只用于后台维护，不参与运行时能力判断。
        configProvider().templates.platforms.forEach { entry ->
            val pid = entry.platformId.trim().lowercase()
            if (platforms.none { it.id == pid }) platforms += TemplatePlatformDto(pid, pid, loaded = false)
            entry.templates.forEach { (purposeId, types) ->
                val purpose = purposeId.trim().lowercase()
                types.forEach typeLoop@{ (typeId, value) ->
                    val type = typeId.trim().lowercase()
                    if (value.isBlank() || Triple(pid, purpose, type) in catalog.slots) return@typeLoop
                    slots += TemplateCatalog.builtinSlot(pid, purpose, type).copy(loaded = false)
                }
            }
        }
        val purposeOrder = TemplateCatalog.BUILTIN_PURPOSE_ORDER.withIndex().associate { (i, id) -> id to i }
        val purposes = slots
            .distinctBy { it.purpose }
            .map { TemplatePurposeDto(it.purpose, it.purposeLabel) }
            .sortedWith(compareBy<TemplatePurposeDto>({ purposeOrder[it.id] ?: Int.MAX_VALUE }, { it.id }))
        return TemplateCatalogDto(
            fields = TemplateCatalog.fields,
            purposes = purposes,
            platforms = platforms.sortedBy { it.id },
            slots = slots,
            commonSlots = TemplateCatalog.BUILTIN_PURPOSE_ORDER.flatMap { purpose ->
                TemplateCatalog.builtinTypesFor(purpose).map { type -> TemplateCatalog.builtinSlot("", purpose, type) }
            },
            sinks = sinks,
            formats = formats,
        )
    }

    public fun findSlot(platformId: String, purpose: String, type: String): TemplateSlotDto? {
        val pid = platformId.trim().lowercase()
        val normalizedPurpose = purpose.trim().lowercase()
        val normalizedType = type.trim().lowercase()
        return active().slots[Triple(pid, normalizedPurpose, normalizedType)]
    }

    private data class Catalog(
        val revision: Long,
        val platforms: List<TemplatePlatformDto>,
        val slots: Map<Triple<String, String, String>, TemplateSlotDto>,
    )

    @Volatile private var cached: Catalog? = null

    private fun active(): Catalog {
        val revision = pluginRevision()
        cached?.takeIf { it.revision == revision }?.let { return it }
        return synchronized(this) {
            cached?.takeIf { it.revision == pluginRevision() } ?: collect(pluginRevision()).also { cached = it }
        }
    }

    private fun collect(revision: Long): Catalog {
        data class PlatformMeta(
            val id: String,
            var name: String = id,
            var pluginId: String? = null,
            var hasLookupName: Boolean = false,
            var hasPublisherSource: Boolean = false,
            var hasLiveSource: Boolean = false,
            var hasLinkResolver: Boolean = false,
            var hasLatestUpdate: Boolean = false,
        )

        val platforms = linkedMapOf<String, PlatformMeta>()
        fun touch(rawPlatformId: String, pluginId: String? = null, pluginName: String? = null): PlatformMeta {
            val id = rawPlatformId.trim().lowercase()
            val meta = platforms.getOrPut(id) { PlatformMeta(id = id) }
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
            val entries = runCatching { provider.messageTemplates }.getOrElse { error ->
                catalogLogger.warn(error) { "读取插件消息模板声明失败：pluginId=${handle.info.descriptor.id}" }
                emptyList()
            }
            val slotMap = declaredSlots.getOrPut(meta.id) { linkedMapOf() }
            entries.forEach slotLoop@{ slot ->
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
                val key = "$purpose::$type"
                if (key in slotMap) {
                    catalogLogger.warn { "忽略重复模板：platform=${meta.id}，key=$key，pluginId=${handle.info.descriptor.id}" }
                    return@slotLoop
                }
                slotMap[key] = TemplateSlotDto(
                    platformId = meta.id,
                    purpose = purpose,
                    purposeLabel = TemplateCatalog.purposeLabel(purpose),
                    type = type,
                    label = slot.label,
                    description = slot.description,
                    defaultTemplate = slot.defaultTemplate,
                    pluginDeclared = true,
                    allowMentionAll = slot.allowMentionAll && purpose == TemplatePurposes.SUBSCRIPTION,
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

        val index = linkedMapOf<Triple<String, String, String>, TemplateSlotDto>()
        platforms.values.sortedBy { it.id }.forEach { meta ->
            val inferred = TemplateCatalog.builtinSlotsFor(
                meta.id, meta.hasPublisherSource, meta.hasLiveSource, meta.hasLinkResolver, meta.hasLatestUpdate,
            )
            (inferred + declaredSlots[meta.id]?.values.orEmpty()).forEach { slot ->
                index[Triple(slot.platformId, slot.purpose, slot.type)] = slot
            }
        }
        return Catalog(revision, platforms.values.map { TemplatePlatformDto(it.id, it.name, it.pluginId) }, index)
    }
}
