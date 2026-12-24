package top.colter.dynamic

import top.colter.dynamic.core.config.ConfigApplyResult
import top.colter.dynamic.core.config.ConfigFieldOption
import top.colter.dynamic.core.config.ConfigFieldSpec
import top.colter.dynamic.core.config.ConfigFieldType
import top.colter.dynamic.core.config.ConfigFieldVisibility
import top.colter.dynamic.core.config.ConfigFormSpec
import top.colter.dynamic.core.config.ConfigMigration
import top.colter.dynamic.core.config.ConfigNumberKind
import top.colter.dynamic.core.config.ConfigService
import top.colter.dynamic.config.YamlConfigService
import top.colter.dynamic.core.data.CommandRole
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.event.SystemNotificationSeverity
import top.colter.dynamic.core.link.LinkVideoQuality
import top.colter.dynamic.core.plugin.MessageSinkRoutingStrategy
import top.colter.dynamic.admin.AdminLogBuffer
import top.colter.dynamic.draw.DrawLayoutRegistry
import top.colter.dynamic.draw.DrawThemeFactory
import top.colter.dynamic.listener.PushTemplateRenderer
import top.colter.dynamic.template.MessageTemplateEngine
import top.colter.dynamic.command.CommandParser
import top.colter.dynamic.data.normalizeKeyword
import top.colter.dynamic.core.plugin.TemplatePurposes
import top.colter.dynamic.core.plugin.TemplateTypes
import top.colter.dynamic.template.TemplateSlotDto

public class MainConfigStore(
    private val configService: ConfigService = YamlConfigService(),
    private val defaultConfigProvider: () -> MainDynamicConfig = { MainDynamicConfig() },
) {
    @Volatile
    private var currentConfig: MainDynamicConfig? = null

    /** 串行化配置写入，避免读改写互相覆盖。 */
    private val configLock: Any = Any()

    public fun loadOrCreate(adminTokenProvider: () -> String): MainDynamicConfig {
        return loadOrCreate(
            adminTokenProvider = adminTokenProvider,
            secretProvider = adminTokenProvider,
        )
    }

    public fun loadOrCreate(
        adminTokenProvider: () -> String,
        secretProvider: () -> String,
        defaultConfigProvider: () -> MainDynamicConfig = this.defaultConfigProvider,
    ): MainDynamicConfig {
        val loaded = configService.loadOrCreate(
            MainDynamicConfig.CONFIG_ID,
            MainDynamicConfig::class,
            MainConfigForms.migrations,
        ) {
            defaultConfigProvider()
        }
        val withToken = if (loaded.webAdmin.enabled && loaded.webAdmin.token.isBlank()) {
            loaded.copy(webAdmin = loaded.webAdmin.copy(token = adminTokenProvider()))
        } else {
            loaded
        }
        val withSecrets = withToken.withGeneratedMediaDeliverySecrets(secretProvider)
        if (withSecrets != loaded) {
            configService.save(MainDynamicConfig.CONFIG_ID, withSecrets)
        }
        AdminLogBuffer.configureCapacity(withSecrets.webAdmin.logBufferCapacity)
        currentConfig = withSecrets
        return withSecrets
    }

    public fun current(): MainDynamicConfig {
        return currentConfig ?: loadOrCreate(adminTokenProvider = { "" }, secretProvider = { "" })
    }

    public fun save(next: MainDynamicConfig): ConfigApplyResult {
        return synchronized(configLock) {
            saveLocked(next)
        }
    }

    /**
     * 原子地"读取-修改-写回"主配置。
     *
     * 命令授权等场景只改一个字段，如果各自读写整份配置，会与后台保存配置互相覆盖。
     * transform 返回同一实例表示无需改动。
     */
    public fun update(transform: (MainDynamicConfig) -> MainDynamicConfig): ConfigApplyResult {
        return synchronized(configLock) {
            saveLocked(transform(current()))
        }
    }

    private fun saveLocked(next: MainDynamicConfig): ConfigApplyResult {
        val previous = current()
        MainConfigForms.validate(next)
        val changed = previous != next
        if (!changed) {
            return ConfigApplyResult(changed = false, message = "主配置未变化")
        }

        configService.save(MainDynamicConfig.CONFIG_ID, next)
        AdminLogBuffer.configureCapacity(next.webAdmin.logBufferCapacity)
        currentConfig = next

        val restartTargets = MainConfigForms.restartTargets(previous, next)
        return ConfigApplyResult(
            changed = true,
            restartRequired = restartTargets.isNotEmpty(),
            restartTargets = restartTargets,
            message = if (restartTargets.isEmpty()) {
                "主配置已保存并生效"
            } else {
                "主配置已保存，${restartTargets.joinToString("、")} 需要重启"
            },
        )
    }

    public fun formSpec(): ConfigFormSpec = MainConfigForms.formSpec

    /** 将旧全局模板一次性下发到当前已加载且支持对应槽位的平台，然后清空 legacyDefaults。 */
    public fun applyLegacyTemplates(slots: List<TemplateSlotDto>): ConfigApplyResult {
        if (current().templates.legacyDefaults.isEmpty() || slots.isEmpty()) {
            return ConfigApplyResult(changed = false, message = "无需应用历史模板")
        }
        return update { config ->
            val legacy = config.templates.legacyDefaults
            if (legacy.isEmpty()) return@update config
            val platformMap = linkedMapOf<String, LinkedHashMap<String, LinkedHashMap<String, String>>>()
            config.templates.platforms.forEach { entry ->
                val pid = entry.platformId.trim().lowercase()
                if (pid.isEmpty()) return@forEach
                val purposeMap = platformMap.getOrPut(pid) { linkedMapOf() }
                entry.templates.forEach { (purpose, types) ->
                    val typeMap = purposeMap.getOrPut(purpose.trim().lowercase()) { linkedMapOf() }
                    types.forEach { (type, value) ->
                        if (value.isNotBlank()) typeMap[type.trim().lowercase()] = value
                    }
                }
            }
            slots.filter { it.loaded }.forEach { slot ->
                val pid = slot.platformId.trim().lowercase()
                val purpose = slot.purpose.trim().lowercase()
                val type = slot.type.trim().lowercase()
                val legacyValue = legacy[purpose]?.get(type)?.takeIf { it.isNotBlank() } ?: return@forEach
                val existing = platformMap[pid]?.get(purpose)?.get(type)
                if (existing.isNullOrBlank()) {
                    platformMap.getOrPut(pid) { linkedMapOf() }
                        .getOrPut(purpose) { linkedMapOf() }[type] = legacyValue
                }
            }
            val nextPlatforms = platformMap.entries
                .map { (pid, purposes) ->
                    val cleaned = purposes.entries
                        .filter { it.value.isNotEmpty() }
                        .associateTo(linkedMapOf()) { it.key to it.value.toMap() }
                    PlatformTemplates(platformId = pid, templates = cleaned)
                }
                .filter { it.templates.isNotEmpty() }
            config.copy(
                templates = PushTemplates(
                    platforms = nextPlatforms,
                    legacyDefaults = emptyMap(),
                ),
            )
        }
    }
}

private fun MainDynamicConfig.withGeneratedMediaDeliverySecrets(secretProvider: () -> String): MainDynamicConfig {
    var changed = false
    val profiles = mediaDelivery.profiles.map { profile ->
        if (profile.signedUrl.signingSecret.isNotBlank()) {
            profile
        } else {
            val secret = secretProvider().takeIf { it.isNotBlank() } ?: return@map profile
            changed = true
            profile.copy(signedUrl = profile.signedUrl.copy(signingSecret = secret))
        }
    }
    return if (changed) {
        copy(mediaDelivery = mediaDelivery.copy(profiles = profiles))
    } else {
        this
    }
}

public object MainConfigForms {
    public val migrations: List<ConfigMigration> = listOf(
        ConfigMigration(
            id = "main-unified-message-templates",
            description = "统一模板配置；动态链接使用完整模板，下播模板支持拆分消息",
        ) {
            if (contains("linkParsing.templates")) {
                val old = (get("linkParsing.templates.message") as? String)?.takeIf { it.isNotBlank() } ?: "{draw}"
                listOf("video", "live", "user", "link").forEach { kind ->
                    if (!contains("templates.$kind")) set("templates.$kind", old)
                }
                if (old.trim() != "{draw}" && !contains("templates.linkParsing.dynamic")) {
                    set("templates.linkParsing.dynamic", old)
                }
                remove("linkParsing.templates")
            }
        },
        ConfigMigration(
            id = "main-plugin-scoped-message-templates",
            description = "将写死的 7 字段全局/平台模板迁移为按来源平台与用途独立存储的结构",
        ) {
            val legacyTopKeys = listOf("dynamic", "liveStarted", "liveEnded", "video", "live", "user", "link", "linkParsing", "manualQuery")
            val rawPlatforms = (get("templates.platforms") as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
            val hasLegacyTop = legacyTopKeys.any { contains("templates.$it") }
            val hasLegacyPlatform = rawPlatforms.any { entry ->
                entry.containsKey("base") || entry.containsKey("linkParsing") || entry.containsKey("manualQuery")
            }
            if (!hasLegacyTop && !hasLegacyPlatform) return@ConfigMigration

            val keyMap = linkedMapOf(
                "dynamic" to TemplateTypes.DYNAMIC,
                "liveStarted" to TemplateTypes.LIVE_STARTED,
                "liveEnded" to TemplateTypes.LIVE_ENDED,
                "video" to TemplateTypes.VIDEO,
                "live" to TemplateTypes.LIVE,
                "user" to TemplateTypes.USER,
                "link" to TemplateTypes.LINK,
            )
            fun text(value: Any?): String? = (value as? String)?.takeIf { it.isNotBlank() }
            fun mapOf(value: Any?): Map<String, Any?> = (value as? Map<*, *>)?.entries
                ?.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }
                ?.toMap()
                .orEmpty()

            val globalBase = keyMap.keys.associateWith { key -> text(get("templates.$key")) }
            val rawGlobalLink = mapOf(get("templates.linkParsing"))
            val rawGlobalManual = mapOf(get("templates.manualQuery"))
            val globalLink = keyMap.keys.associateWith { key -> text(rawGlobalLink[key]) }
            val globalManual = keyMap.keys.associateWith { key -> text(rawGlobalManual[key]) }

            val defaultSub = mapOf(
                TemplateTypes.DYNAMIC to PushTemplates.DEFAULT_DYNAMIC_TEMPLATE,
                TemplateTypes.LIVE_STARTED to PushTemplates.DEFAULT_LIVE_STARTED_TEMPLATE,
                TemplateTypes.LIVE_ENDED to PushTemplates.DEFAULT_LIVE_ENDED_TEMPLATE,
            )
            val legacyDefaults = linkedMapOf<String, LinkedHashMap<String, String>>()
            fun putLegacyDefault(purpose: String, type: String, value: String?) {
                if (!value.isNullOrBlank()) {
                    legacyDefaults.getOrPut(purpose) { linkedMapOf() }[type] = value
                }
            }
            // subscription
            listOf("dynamic", "liveStarted", "liveEnded").forEach { oldKey ->
                val type = keyMap.getValue(oldKey)
                val value = globalBase[oldKey]
                if (!value.isNullOrBlank() && value != defaultSub[type]) {
                    putLegacyDefault(TemplatePurposes.SUBSCRIPTION, type, value)
                }
            }
            // link_parsing
            listOf("dynamic", "video", "live", "user", "link").forEach { oldKey ->
                val type = keyMap.getValue(oldKey)
                val value = globalLink[oldKey] ?: globalBase[oldKey]
                val isDefault = if (oldKey == "dynamic") {
                    value == PushTemplates.DEFAULT_DYNAMIC_TEMPLATE || value == PushTemplates.DEFAULT_LINK_TEMPLATE
                } else {
                    value == PushTemplates.DEFAULT_LINK_TEMPLATE
                }
                if (!value.isNullOrBlank() && !isDefault) {
                    putLegacyDefault(TemplatePurposes.LINK_PARSING, type, value)
                }
            }
            // manual_query
            val globalManualDynamic = globalManual["dynamic"] ?: globalBase["dynamic"]
            if (!globalManualDynamic.isNullOrBlank() && globalManualDynamic != PushTemplates.DEFAULT_DYNAMIC_TEMPLATE) {
                putLegacyDefault(TemplatePurposes.MANUAL_QUERY, TemplateTypes.DYNAMIC, globalManualDynamic)
            }

            val migratedPlatforms = mutableListOf<Map<String, Any>>()
            rawPlatforms.forEach { raw ->
                val pid = (raw["platformId"] as? String)?.trim()?.lowercase().orEmpty()
                if (pid.isEmpty()) return@forEach
                val alreadyMigrated = raw.containsKey("templates") && !raw.containsKey("base") && !raw.containsKey("linkParsing") && !raw.containsKey("manualQuery")
                if (alreadyMigrated) {
                    val existing = linkedMapOf<String, Map<String, String>>()
                    mapOf(raw["templates"]).forEach { (purpose, typesRaw) ->
                        val typeMap = linkedMapOf<String, String>()
                        mapOf(typesRaw).forEach { (type, value) ->
                            text(value)?.let { typeMap[type.trim().lowercase()] = it }
                        }
                        if (typeMap.isNotEmpty()) existing[purpose.trim().lowercase()] = typeMap
                    }
                    if (existing.isNotEmpty()) {
                        migratedPlatforms += mapOf("platformId" to pid, "templates" to existing)
                    }
                    return@forEach
                }
                val baseMap = mapOf(raw["base"])
                val linkMap = mapOf(raw["linkParsing"])
                val manualMap = mapOf(raw["manualQuery"])
                val scoped = linkedMapOf<String, LinkedHashMap<String, String>>()
                fun putScoped(purpose: String, type: String, value: String?) {
                    if (!value.isNullOrBlank()) {
                        scoped.getOrPut(purpose) { linkedMapOf() }[type] = value
                    }
                }
                listOf("dynamic", "liveStarted", "liveEnded").forEach { oldKey ->
                    putScoped(TemplatePurposes.SUBSCRIPTION, keyMap.getValue(oldKey), text(baseMap[oldKey]))
                }
                listOf("dynamic", "video", "live", "user", "link").forEach { oldKey ->
                    val effective = text(linkMap[oldKey]) ?: globalLink[oldKey] ?: text(baseMap[oldKey])
                    val explicitPlatform = text(linkMap[oldKey]) != null || text(baseMap[oldKey]) != null
                    if (explicitPlatform && !effective.isNullOrBlank()) {
                        putScoped(TemplatePurposes.LINK_PARSING, keyMap.getValue(oldKey), effective)
                    }
                }
                val effectiveManual = text(manualMap["dynamic"]) ?: globalManual["dynamic"] ?: text(baseMap["dynamic"])
                val explicitManual = text(manualMap["dynamic"]) != null || text(baseMap["dynamic"]) != null
                if (explicitManual && !effectiveManual.isNullOrBlank()) {
                    putScoped(TemplatePurposes.MANUAL_QUERY, TemplateTypes.DYNAMIC, effectiveManual)
                }
                if (scoped.isNotEmpty()) {
                    migratedPlatforms += mapOf("platformId" to pid, "templates" to scoped)
                }
            }

            legacyTopKeys.forEach { remove("templates.$it") }
            set("templates.platforms", migratedPlatforms)
            if (legacyDefaults.isNotEmpty()) {
                set("templates.legacyDefaults", legacyDefaults)
            } else {
                remove("templates.legacyDefaults")
            }
        },
        ConfigMigration(
            id = "main-draw-width-to-scale",
            description = "draw.width 改为 draw.scale，并按 1000dp 基准宽度换算",
        ) {
            val width = (get("draw.width") as? Number)?.toDouble()
            if (width != null && !contains("draw.scale")) {
                set("draw.scale", width / DRAW_BASE_WIDTH)
            }
            remove("draw.width")
        },
    )

    public val formSpec: ConfigFormSpec
        get() = ConfigFormSpec(
            title = "主配置",
            description = "主项目的模板、命令、订阅、链接解析、图片缓存、绘图和 Web 后台设置。",
            fields = listOf(
                ConfigFieldSpec(
                    path = "templates",
                    label = "消息模板",
                    type = ConfigFieldType.JSON,
                    section = "消息模板",
                    description = "",
                    component = "MESSAGE_TEMPLATES",
                ),
                ConfigFieldSpec(
                    path = "dynamicReplies",
                    label = "动态引用回复",
                    type = ConfigFieldType.JSON,
                    section = "命令",
                    description = "触发词只对引用 Bot 动态推送或动态链接解析结果的消息生效，每行一个，留空关闭对应动作。\n" +
                        "原文模板使用 {content}，原图模板使用 {images}。两者都可使用 {name}（发布者）、{link}（链接）和 {time}（发布时间）。来源平台模板留空时继承全局模板。",
                    component = "DYNAMIC_REPLIES",
                ),
                ConfigFieldSpec(
                    path = "keywordMemory.prefixes",
                    label = "关键词记忆前缀",
                    type = ConfigFieldType.JSON,
                    section = "命令",
                    description = "每行一个前缀。默认格式为「记忆 本周直播表」，中间空格可省略，且需要引用要保存的消息。\n" +
                        "清空前缀只停止接收新的记忆更新，不影响已保存的内容。",
                    component = "TEXT_LIST",
                ),
                ConfigFieldSpec(
                    path = "command.prefix",
                    label = "命令前缀",
                    type = ConfigFieldType.TEXT,
                    section = "命令",
                    description = "聊天中触发 Bot 命令的开头文字。\n例如填写 /db，用户发送 /db help 时会被识别为命令。",
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "command.receiveMode",
                    label = "命令接收策略",
                    type = ConfigFieldType.SELECT,
                    section = "命令",
                    description = "决定哪个 Bot 响应聊天命令。\n当同一个群或频道接入多个 Bot 时，用它避免多个 Bot 同时回复。",
                    options = commandReceiveModeOptions(),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "command.requirePermissionRule",
                    label = "只允许规则内用户",
                    type = ConfigFieldType.BOOLEAN,
                    section = "命令",
                    description = "控制没有规则的用户能否使用命令。\n开启后必须先配置权限规则；关闭后没有命中的用户会按普通用户处理。",
                ),
                ConfigFieldSpec(
                    path = "command.permissions",
                    label = "权限规则",
                    type = ConfigFieldType.JSON,
                    section = "命令",
                    description = "给指定用户或目标分配命令权限。\n可按命令、平台、群或用户、发送者匹配；* 表示全部，命中多条时使用最高权限。",
                    component = "COMMAND_PERMISSION_TABLE",
                ),
                ConfigFieldSpec(
                    path = "subscription.autoFollowPublisherOnSubscribe",
                    label = "订阅时自动关注发布者",
                    type = ConfigFieldType.BOOLEAN,
                    section = "订阅",
                    description = "添加订阅时自动关注发布者。\n关闭后只保存订阅关系，不会让来源平台插件主动关注对方。",
                ),
                ConfigFieldSpec(
                    path = "subscription.unfollowWhenNoSubscribers",
                    label = "无订阅目标时自动取消关注",
                    type = ConfigFieldType.BOOLEAN,
                    section = "订阅",
                    description = "没人订阅时自动取消关注发布者。\n用于减少来源平台的关注列表；关闭后即使没人订阅也保留关注。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.autoParseEnabled",
                    label = "解析链接开关",
                    type = ConfigFieldType.BOOLEAN,
                    section = "链接解析",
                    description = "自动处理聊天中的支持链接。\n开启后，群聊或私聊里出现支持的链接时，会按当前目标发送解析结果。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.platformCardLinksEnabled",
                    label = "解析平台卡片链接",
                    type = ConfigFieldType.BOOLEAN,
                    section = "链接解析",
                    description = "允许 QQ 小程序等平台卡片中的跳转链接参与解析。\n仍受解析总开关、目标触发方式和多 Bot 路由规则限制。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.fallbackTriggerMode",
                    label = "默认链接解析方式",
                    type = ConfigFieldType.SELECT,
                    section = "链接解析",
                    description = "没有单独设置时怎么触发链接解析。\n可选择不解析、必须 @Bot，或看到支持链接就解析。",
                    options = listOf(
                        ConfigFieldOption(LinkParseTriggerMode.DISABLED.name, "不解析"),
                        ConfigFieldOption(LinkParseTriggerMode.MENTION_ONLY.name, "必须 @bot"),
                        ConfigFieldOption(LinkParseTriggerMode.ALWAYS.name, "匹配链接即解析"),
                    ),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.maxLinksPerMessage",
                    label = "单条消息链接上限",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "一条消息里最多解析几个链接。\n超过数量的链接会被忽略，避免一条消息触发太多转发。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.autoDedupeTtlSeconds",
                    label = "链接去重时间（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "防止同一个链接短时间重复转发。\n只对“匹配链接即解析”模式生效；设为 0 表示不去重。",
                    min = 0,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.progressReply.text",
                    label = "解析中提示文字",
                    type = ConfigFieldType.TEXT,
                    section = "链接解析",
                    description = "解析耗时时先发一条提示。\n留空表示不发送解析中提示。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.progressReply.recallOnComplete",
                    label = "完成后撤回提示",
                    type = ConfigFieldType.BOOLEAN,
                    section = "链接解析",
                    description = "完成后自动撤回解析中提示。\n如果目标平台不支持撤回，会自动忽略，不影响解析结果发送。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.maxDurationSeconds",
                    label = "最大视频时长（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "链接解析模板包含 {video} 时，只下载不超过这个时长的视频。\n设为 0 表示不限制时长（此时时长未知的视频也会尝试下载）；设置了上限时，时长未知的视频会被跳过。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.maxFileMegabytes",
                    label = "视频大小上限（MB）",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "链接解析模板包含 {video} 时，只下载不超过这个大小的视频。\n设为 0 表示不限制大小；支持小数，例如 0.5 表示 0.5 MB。",
                    min = 0,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.quality",
                    label = "视频画质",
                    type = ConfigFieldType.SELECT,
                    section = "链接解析",
                    description = "链接解析模板包含 {video} 时使用的视频画质。\n固定档位表示最高不超过该画质；画质越高文件越大，也可能需要登录、大会员或 ffmpeg。",
                    options = linkVideoQualityOptions(),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.ffmpegPath",
                    label = "ffmpeg 程序路径",
                    type = ConfigFieldType.TEXT,
                    section = "链接解析",
                    description = "用于合并视频和音频的 ffmpeg 程序。\n留空时会从项目目录自动查找；找不到时会退回为普通链接预览。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.cacheRoot",
                    label = "视频缓存目录",
                    type = ConfigFieldType.TEXT,
                    section = "链接解析",
                    description = "保存已下载视频文件的目录。\n后续清理任务会按缓存规则删除旧文件。",
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.timeoutSeconds",
                    label = "视频下载超时（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "单个视频最多下载多久。\n超过时间会停止下载，并退回为普通链接预览。",
                    min = 1,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.maxConcurrentDownloads",
                    label = "同时下载视频数",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "同一时间最多下载几个视频。\n调大可以更快处理多个链接，但会增加网络和磁盘压力。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.cleanupMaxIdleDays",
                    label = "视频缓存保留天数",
                    type = ConfigFieldType.NUMBER,
                    section = "链接解析",
                    description = "视频文件多久没被使用后可以清理。\n设为 0 表示下次清理任务运行时即可删除。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.prompts.downloading",
                    label = "下载中提示",
                    type = ConfigFieldType.TEXT,
                    section = "链接解析",
                    description = "开始下载视频时单独发送的提示。\n可使用 {title}、{id}、{link}；留空则不发送。",
                ),
                ConfigFieldSpec(
                    path = "linkParsing.videoDownload.prompts.failed",
                    label = "下载或推送失败提示",
                    type = ConfigFieldType.TEXT,
                    section = "链接解析",
                    description = "视频无法下载或无法继续推送时单独发送的提示。\n可使用 {reason}、{title}、{id}、{link}；留空则不发送。",
                ),
                ConfigFieldSpec(
                    path = "imageCache.sourceRoot",
                    label = "原图缓存目录",
                    type = ConfigFieldType.TEXT,
                    section = "图片缓存",
                    description = "保存头像、封面和动态原图的目录。\n这些图片会被 Web 预览和绘图流程复用。",
                    required = true,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.renderedRoot",
                    label = "渲染图片目录",
                    type = ConfigFieldType.TEXT,
                    section = "图片缓存",
                    description = "保存绘制完成图片的目录。\n消息发送时会从这里读取最终图片。",
                    required = true,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.downloadTimeoutSeconds",
                    label = "图片下载超时（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "图片缓存",
                    description = "单张远程图片最多下载多久。\n支持小数，例如 0.5 表示 0.5 秒。",
                    min = 0,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.maxImageMegabytes",
                    label = "单张图片上限（MB）",
                    type = ConfigFieldType.NUMBER,
                    section = "图片缓存",
                    description = "允许读取或下载的单张图片最大大小。\n支持小数，例如 0.5 表示 0.5 MB。",
                    min = 0,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.maxConcurrentDownloads",
                    label = "图片并发下载数",
                    type = ConfigFieldType.NUMBER,
                    section = "图片缓存",
                    description = "同一条动态最多同时下载几张图。\n调大可能更快，但也会增加网络和内存压力。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.cleanupCron",
                    label = "图片清理计划",
                    type = ConfigFieldType.TEXT,
                    section = "图片缓存",
                    description = "图片缓存清理任务的运行时间。\n使用 Cron 表达式，默认每天凌晨 4 点执行。",
                    required = true,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.sourceCleanup.enabled",
                    label = "清理原图缓存",
                    type = ConfigFieldType.BOOLEAN,
                    section = "图片缓存",
                    description = "定期删除长时间没用过的原图。\n关闭后原图缓存只会继续累积，需手动清理。",
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.sourceCleanup.maxIdleDays",
                    label = "原图保留天数",
                    type = ConfigFieldType.NUMBER,
                    section = "图片缓存",
                    description = "原图多久没被使用后可以清理。\n设为 0 表示下次清理任务运行时即可删除。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.renderedCleanup.enabled",
                    label = "清理渲染图片",
                    type = ConfigFieldType.BOOLEAN,
                    section = "图片缓存",
                    description = "定期删除长时间没用过的绘制图片。\n关闭后渲染结果会一直保留，直到手动清理。",
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "imageCache.renderedCleanup.maxIdleDays",
                    label = "渲染图片保留天数",
                    type = ConfigFieldType.NUMBER,
                    section = "图片缓存",
                    description = "渲染图片多久没被使用后可以清理。\n设为 0 表示下次清理任务运行时即可删除。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "mediaDelivery.defaultProfileId",
                    label = "默认媒体交付 profile",
                    type = ConfigFieldType.TEXT,
                    section = "媒体交付",
                    description = "消息出口未指定媒体交付 profile 时使用的默认 profile ID。",
                    component = "HIDDEN",
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "mediaDelivery.profiles",
                    label = "媒体发送配置",
                    type = ConfigFieldType.JSON,
                    section = "媒体交付",
                    description = "统一配置图片、视频等媒体如何交给消息平台。\n默认推荐自动：优先本地路径，其次自动签名链接，最后才用 Base64 兜底。",
                    component = "MEDIA_DELIVERY_PROFILES",
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "notifications.enabled",
                    label = "启用系统通知",
                    type = ConfigFieldType.BOOLEAN,
                    section = "系统通知",
                    description = "把运行期重要异常发给管理员。\n启动阶段的插件加载失败不会主动通知，正常运行后出现异常才会通知。",
                ),
                ConfigFieldSpec(
                    path = "notifications.minSeverity",
                    label = "系统通知最低级别",
                    type = ConfigFieldType.SELECT,
                    section = "系统通知",
                    description = "只发送不低于这个级别的通知到管理员。\n不建议设置的太低，因为可能会经常推送。大部分错误是WARN，少部分是ERROR。",
                    options = notificationSeverityOptions(),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "notifications.dedupeSeconds",
                    label = "系统通知去重（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "系统通知",
                    description = "同类通知多久内只发一次。\n设为 0 表示不去重，可能会收到较多重复提醒。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "notifications.routeMonitorIntervalSeconds",
                    label = "Bot 状态检查间隔（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "系统通知",
                    description = "定期检查消息出口账号是否可用。\n用于发现 Bot 掉线和恢复，间隔太短会增加检查频率。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "notifications.routeUnavailableNotifyDelaySeconds",
                    label = "Bot 掉线通知确认时间（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "系统通知",
                    description = "消息出口账号持续不可用超过这个时间后才通知管理员。\n用于过滤 OneBot 客户端定时重启或短暂网络抖动。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "notifications.adminTargets",
                    label = "系统通知目标",
                    type = ConfigFieldType.JSON,
                    section = "系统通知",
                    description = "接收系统通知的管理员目标。\n可以添加多个用户或群，重要异常会按通知级别发送到这里。",
                    component = "NOTIFICATION_TARGET_TABLE",
                    metadata = mapOf(
                        "example" to """
                            [
                              {"platformId":"qq","targetKind":"USER","externalId":"123456","name":"管理员"},
                              {"platformId":"qq","targetKind":"GROUP","externalId":"654321","accountId":"10001","name":"运维群"}
                            ]
                        """.trimIndent(),
                    ),
                ),
                ConfigFieldSpec(
                    path = "delivery.maxAttempts",
                    label = "最多投递次数",
                    type = ConfigFieldType.NUMBER,
                    section = "消息投递",
                    description = "一条消息失败后最多再试几次。\n达到上限后会标记为最终失败，并出现在消息记录里。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "delivery.retryDelaySeconds",
                    label = "投递重试间隔（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "消息投递",
                    description = "发送失败后隔多久再试。\n支持小数，例如 0.5 表示 0.5 秒。",
                    min = 0,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "delivery.dispatchConcurrency",
                    label = "投递并发数",
                    type = ConfigFieldType.NUMBER,
                    section = "消息投递",
                    description = "同一时间最多发送几条消息。\n调大可以提高吞吐，但也可能增加平台限流风险。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "delivery.lockTtlSeconds",
                    label = "投递占用超时（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "消息投递",
                    description = "发送任务卡住多久后重新放回队列。\n用于处理进程中断或发送线程异常退出的情况。",
                    min = 0,
                ),
                ConfigFieldSpec(
                    path = "delivery.historyRetentionDays",
                    label = "消息记录保留天数",
                    type = ConfigFieldType.NUMBER,
                    section = "消息投递",
                    description = "消息记录保留多久。\n成功或最终失败的记录超过天数后会被清理；0 表示下次清理时删除所有终态记录。",
                    min = 0,
                    numberKind = ConfigNumberKind.INTEGER,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "delivery.cleanupCron",
                    label = "消息记录清理计划",
                    type = ConfigFieldType.TEXT,
                    section = "消息投递",
                    description = "消息记录清理任务的运行时间。\n使用 Cron 表达式，默认每天凌晨 4:30 执行。",
                    required = true,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "messageRouting.defaultPolicy.strategy",
                    label = "多 Bot 账号路由策略",
                    type = ConfigFieldType.SELECT,
                    section = "消息路由",
                    description = "多个Bot账号应该如何发送消息。",
                    options = messageRoutingStrategyOptions(),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "messageRouting.defaultPolicy.primaryAccountId",
                    label = "默认主 Bot 账号",
                    type = ConfigFieldType.TEXT,
                    section = "消息路由",
                    description = "优先使用的 Bot 账号。\n留空时使用当前平台第一个可用账号；轮询也会从它开始。",
                ),
                ConfigFieldSpec(
                    path = "messageRouting.defaultPolicy.failureCooldownSeconds",
                    label = "路由失败冷却（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "消息路由",
                    description = "发送路线失败后多久内先跳过这个 Bot。\n用于临时避开不可用账号，等待它恢复。",
                    min = 1,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "messageRouting.platformPolicies",
                    label = "平台路由策略",
                    type = ConfigFieldType.JSON,
                    section = "消息路由",
                    description = "给不同消息平台单独设置账号选择方式。\n未配置的平台会使用多 Bot 账号路由策略。",
                    component = "MESSAGE_ROUTING_POLICY_TABLE",
                    metadata = mapOf(
                        "example" to """
                            [
                              {"platformId":"qq","policy":{"strategy":"PRIMARY_BACKUP","primaryAccountId":"123456","failureCooldownSeconds":60}}
                            ]
                        """.trimIndent(),
                    ),
                ),
                ConfigFieldSpec(
                    path = "draw.layout",
                    label = "布局套装",
                    type = ConfigFieldType.SELECT,
                    section = "绘图",
                    description = "选择动态图片的整体版式。\n会影响内容排列、边距和视觉风格。",
                    options = DrawLayoutRegistry.options(),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "draw.outputFormat",
                    label = "渲染图片格式",
                    type = ConfigFieldType.SELECT,
                    section = "绘图",
                    description = "推荐使用 WebP，可明显减少图片大小。\n如果目标平台或客户端无法发送 WebP，可以切回 PNG。",
                    options = listOf(
                        ConfigFieldOption(DrawOutputFormat.WEBP.name, "WebP（推荐）"),
                        ConfigFieldOption(DrawOutputFormat.PNG.name, "PNG（兼容）"),
                    ),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "draw.themeColors",
                    label = "全局主题色",
                    type = ConfigFieldType.TEXT,
                    section = "绘图",
                    description = "动态图片默认使用的主题色。\n多个颜色用英文分号分隔，例如 #FE65A6;#BFFAFF。",
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "draw.autoTheme",
                    label = "自动获取主题色",
                    type = ConfigFieldType.BOOLEAN,
                    section = "绘图",
                    description = "优先从头像或图片里取颜色。\n提取失败时会退回使用全局主题色。",
                ),
                ConfigFieldSpec(
                    path = "draw.ornament",
                    label = "头部装饰",
                    type = ConfigFieldType.SELECT,
                    section = "绘图",
                    description = "可以显示平台标识、二维码，或不显示装饰。\n星笺、映刊布局优先把二维码放在媒体信息旁，普通图文放在作者栏。声场布局将二维码放在右下角。中继站布局在视频、直播标题旁显示二维码，其他动态放在作者栏。",
                    options = DrawOrnament.entries.map { ConfigFieldOption(it.name, it.name) },
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "draw.scale",
                    label = "绘图倍率",
                    type = ConfigFieldType.NUMBER,
                    section = "绘图",
                    description = "生成动态图片的整体缩放倍率。\n默认 1.0 表示 1000dp 基准宽度；例如 1.5 会生成约 1500px 宽的图片，并同步放大文字、间距和媒体内容。可填写 $DRAW_SCALE_MIN 到 $DRAW_SCALE_MAX 之间的小数。",
                    max = DRAW_SCALE_MAX.toLong(),
                ),
                ConfigFieldSpec(
                    path = "draw.font.text",
                    label = "正文字体",
                    type = ConfigFieldType.TEXT,
                    section = "绘图",
                    description = "正文使用的字体。\n可以按顺序填写多个字体，用英文分号分隔；支持绝对路径、相对路径、字体文件名和字体家族名。\n同时会自动加载 data/fonts 里的字体作为回退；留空时使用内置字体作为主字体。",
                ),
                ConfigFieldSpec(
                    path = "draw.font.emoji",
                    label = "Emoji 字体",
                    type = ConfigFieldType.TEXT,
                    section = "绘图",
                    description = "文本中 Unicode Emoji 使用的字体。\n可以按顺序填写多个字体，用英文分号分隔；支持绝对路径、相对路径、字体文件名和字体家族名。\ndata/fonts 中只有文件名包含 emoji 的字体会自动作为回退；留空时使用内置 Emoji 字体。\n不属于 Emoji 的特殊装饰字符仍依赖正文字体回退。",
                ),
                ConfigFieldSpec(
                    path = "draw.font.typography.autoNormalize",
                    label = "自动统一行高",
                    type = ConfigFieldType.BOOLEAN,
                    section = "绘图",
                    description = "让不同字体的行高尽量接近统一体验。\n默认开启；关闭后完全使用字体自身的默认行高。",
                ),
                ConfigFieldSpec(
                    path = "draw.font.typography.lineHeightScale",
                    label = "行高微调系数",
                    type = ConfigFieldType.NUMBER,
                    section = "绘图",
                    description = "在自动统一行高的基础上再做整体微调。\n1 表示不额外缩放，0.95 更紧凑，1.05 更宽松。",
                ),
                ConfigFieldSpec(
                    path = "draw.font.typography.letterSpacingEm",
                    label = "字间距偏移（em）",
                    type = ConfigFieldType.NUMBER,
                    section = "绘图",
                    description = "给正文统一加一点字间距修正。\n一般保持 0 即可；正数更松，负数更紧。",
                ),
                ConfigFieldSpec(
                    path = "pluginCatalog.url",
                    label = "插件目录地址",
                    type = ConfigFieldType.TEXT,
                    section = "插件目录",
                    description = "插件下载页面使用的目录地址。\n必须使用 https://；留空表示关闭插件下载与更新功能。",
                ),
                ConfigFieldSpec(
                    path = "pluginCatalog.downloadTimeoutSeconds",
                    label = "插件下载超时（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "插件目录",
                    description = "下载插件和插件目录时最多等待多久。\n支持小数，例如 0.5 表示 0.5 秒。",
                ),
                ConfigFieldSpec(
                    path = "plugin.hookTimeoutSeconds",
                    label = "插件启动钩子超时（秒）",
                    type = ConfigFieldType.NUMBER,
                    section = "插件目录",
                    description = "插件 start/stop 钩子执行的最大等待时间。\n默认 60 秒；仅支持整数。来源平台插件启动时要访问平台 API，网络慢或冷启动时可适当调大，避免插件被判定启动失败。",
                    numberKind = ConfigNumberKind.INTEGER,
                    min = 1,
                    max = 3_600,
                    restartRequired = true,
                    restartTarget = "主程序",
                ),
                ConfigFieldSpec(
                    path = "network.proxy.enabled",
                    label = "启用网络代理",
                    type = ConfigFieldType.BOOLEAN,
                    section = "网络",
                    description = "让主项目内置的网络下载走代理。\n当前用于插件目录与插件 Jar 下载；关闭后使用系统默认直连或 JVM 代理设置。",
                ),
                ConfigFieldSpec(
                    path = "network.proxy.type",
                    label = "代理类型",
                    type = ConfigFieldType.SELECT,
                    section = "网络",
                    description = "代理协议类型。\nHTTP 适合常见 HTTP/HTTPS 代理；SOCKS 适合 SOCKS5 代理。",
                    options = networkProxyTypeOptions(),
                    required = true,
                ),
                ConfigFieldSpec(
                    path = "network.proxy.host",
                    label = "代理主机",
                    type = ConfigFieldType.TEXT,
                    section = "网络",
                    description = "代理服务器地址。\n例如 127.0.0.1、host.docker.internal 或局域网代理地址。",
                ),
                ConfigFieldSpec(
                    path = "network.proxy.port",
                    label = "代理端口",
                    type = ConfigFieldType.NUMBER,
                    section = "网络",
                    description = "代理服务器端口。\n例如 7890、7897 或 1080。",
                    min = 1,
                    max = 65_535,
                    numberKind = ConfigNumberKind.INTEGER,
                ),
                ConfigFieldSpec(
                    path = "webAdmin.enabled",
                    label = "启用 Web 后台",
                    type = ConfigFieldType.BOOLEAN,
                    section = "Web 后台",
                    description = "控制是否启动内置运维台。\n关闭后需要重启主程序才会停止 Web 后台。",
                    restartRequired = true,
                    restartTarget = "Web 后台",
                ),
                ConfigFieldSpec(
                    path = "webAdmin.host",
                    label = "Web 后台监听地址",
                    type = ConfigFieldType.TEXT,
                    section = "Web 后台",
                    description = "Web 后台监听的网络地址。\n本机使用通常填 127.0.0.1；对外开放时请确认网络安全。",
                    required = true,
                    restartRequired = true,
                    restartTarget = "Web 后台",
                ),
                ConfigFieldSpec(
                    path = "webAdmin.port",
                    label = "Web 后台端口",
                    type = ConfigFieldType.NUMBER,
                    section = "Web 后台",
                    description = "Web 后台使用的端口。\n访问地址为 http://监听地址:端口/admin。",
                    min = 1,
                    max = 65_535,
                    numberKind = ConfigNumberKind.INTEGER,
                    restartRequired = true,
                    restartTarget = "Web 后台",
                ),
                ConfigFieldSpec(
                    path = "webAdmin.token",
                    label = "Web 后台令牌",
                    type = ConfigFieldType.SECRET,
                    section = "Web 后台",
                    description = "登录 Web 后台使用的访问令牌。\n留空时首次启动会自动生成，并在控制台显示一次。",
                    secret = true,
                ),
            )
                .map { it.withMainConfigPresentation() }
                .orderedMainConfigFields(),
        )

    private val advancedMainConfigPaths = setOf(
        "command.receiveMode",
        "subscription.unfollowWhenNoSubscribers",
        "notifications.minSeverity",
        "notifications.dedupeSeconds",
        "notifications.routeMonitorIntervalSeconds",
        "notifications.routeUnavailableNotifyDelaySeconds",
        "draw.scale",
        "draw.font.text",
        "draw.font.emoji",
        "draw.font.typography.autoNormalize",
        "draw.font.typography.lineHeightScale",
        "draw.font.typography.letterSpacingEm",
        "linkParsing.maxLinksPerMessage",
        "linkParsing.autoDedupeTtlSeconds",
        "linkParsing.progressReply.text",
        "linkParsing.progressReply.recallOnComplete",
        "linkParsing.videoDownload.quality",
        "linkParsing.videoDownload.maxDurationSeconds",
        "linkParsing.videoDownload.maxFileMegabytes",
        "linkParsing.videoDownload.ffmpegPath",
        "linkParsing.videoDownload.cacheRoot",
        "linkParsing.videoDownload.timeoutSeconds",
        "linkParsing.videoDownload.maxConcurrentDownloads",
        "linkParsing.videoDownload.cleanupMaxIdleDays",
        "linkParsing.videoDownload.prompts.downloading",
        "linkParsing.videoDownload.prompts.failed",
        "messageRouting.platformPolicies",
        "messageRouting.defaultPolicy.failureCooldownSeconds",
        "delivery.maxAttempts",
        "delivery.retryDelaySeconds",
        "delivery.dispatchConcurrency",
        "delivery.lockTtlSeconds",
        "delivery.historyRetentionDays",
        "delivery.cleanupCron",
        "webAdmin.enabled",
        "imageCache.sourceRoot",
        "imageCache.renderedRoot",
        "imageCache.downloadTimeoutSeconds",
        "imageCache.maxImageMegabytes",
        "imageCache.maxConcurrentDownloads",
        "imageCache.cleanupCron",
        "imageCache.sourceCleanup.enabled",
        "imageCache.sourceCleanup.maxIdleDays",
        "imageCache.renderedCleanup.enabled",
        "imageCache.renderedCleanup.maxIdleDays",
        "pluginCatalog.url",
        "pluginCatalog.downloadTimeoutSeconds",
        "plugin.hookTimeoutSeconds",
        "network.proxy.enabled",
        "network.proxy.type",
        "network.proxy.host",
        "network.proxy.port",
    )

    private fun ConfigFieldSpec.withMainConfigPresentation(): ConfigFieldSpec {
        val groupedSection = when {
            path.startsWith("command.") || path.startsWith("keywordMemory.") || path == "dynamicReplies" ||
                path.startsWith("subscription.") ||
                path.startsWith("notifications.") -> "基础设置"
            (path == "templates" || path.startsWith("templates.")) ||
                path.startsWith("draw.") -> "推送内容"
            path.startsWith("linkParsing.") -> "链接解析"
            path.startsWith("messageRouting.") ||
                path.startsWith("mediaDelivery.") ||
                path.startsWith("delivery.") -> "发送与媒体"
            path.startsWith("webAdmin.") ||
                path.startsWith("imageCache.") ||
                path.startsWith("pluginCatalog.") ||
                path.startsWith("plugin.") ||
                path.startsWith("network.") -> "系统维护"
            else -> section
        }
        return copy(section = groupedSection, advanced = path in advancedMainConfigPaths)
    }

    private fun List<ConfigFieldSpec>.orderedMainConfigFields(): List<ConfigFieldSpec> {
        val sectionOrder = listOf(
            "基础设置",
            "推送内容",
            "链接解析",
            "发送与媒体",
            "系统维护",
        )
        val fieldOrder = listOf(
            "command.prefix",
            "keywordMemory.prefixes",
            "command.permissions",
            "command.requirePermissionRule",
            "subscription.autoFollowPublisherOnSubscribe",
            "notifications.enabled",
            "notifications.adminTargets",
            "command.receiveMode",
            "subscription.unfollowWhenNoSubscribers",
            "notifications.minSeverity",
            "notifications.dedupeSeconds",
            "notifications.routeMonitorIntervalSeconds",
            "notifications.routeUnavailableNotifyDelaySeconds",
            "templates",
            "draw.layout",
            "draw.outputFormat",
            "draw.themeColors",
            "draw.autoTheme",
            "draw.ornament",
            "draw.scale",
            "draw.font.text",
            "draw.font.emoji",
            "draw.font.typography.autoNormalize",
            "draw.font.typography.lineHeightScale",
            "draw.font.typography.letterSpacingEm",
            "linkParsing.autoParseEnabled",
            "linkParsing.fallbackTriggerMode",
            "linkParsing.maxLinksPerMessage",
            "linkParsing.autoDedupeTtlSeconds",
            "linkParsing.progressReply.text",
            "linkParsing.progressReply.recallOnComplete",
            "linkParsing.videoDownload.quality",
            "linkParsing.videoDownload.maxDurationSeconds",
            "linkParsing.videoDownload.maxFileMegabytes",
            "linkParsing.videoDownload.ffmpegPath",
            "linkParsing.videoDownload.cacheRoot",
            "linkParsing.videoDownload.timeoutSeconds",
            "linkParsing.videoDownload.maxConcurrentDownloads",
            "linkParsing.videoDownload.cleanupMaxIdleDays",
            "linkParsing.videoDownload.prompts.downloading",
            "linkParsing.videoDownload.prompts.failed",
            "mediaDelivery.profiles",
            "mediaDelivery.defaultProfileId",
            "messageRouting.defaultPolicy.strategy",
            "messageRouting.defaultPolicy.primaryAccountId",
            "messageRouting.platformPolicies",
            "messageRouting.defaultPolicy.failureCooldownSeconds",
            "delivery.maxAttempts",
            "delivery.retryDelaySeconds",
            "delivery.dispatchConcurrency",
            "delivery.lockTtlSeconds",
            "delivery.historyRetentionDays",
            "delivery.cleanupCron",
            "webAdmin.host",
            "webAdmin.port",
            "webAdmin.token",
            "pluginCatalog.url",
            "pluginCatalog.downloadTimeoutSeconds",
            "plugin.hookTimeoutSeconds",
            "network.proxy.enabled",
            "network.proxy.type",
            "network.proxy.host",
            "network.proxy.port",
            "webAdmin.enabled",
            "imageCache.sourceRoot",
            "imageCache.renderedRoot",
            "imageCache.downloadTimeoutSeconds",
            "imageCache.maxImageMegabytes",
            "imageCache.maxConcurrentDownloads",
            "imageCache.cleanupCron",
            "imageCache.sourceCleanup.enabled",
            "imageCache.sourceCleanup.maxIdleDays",
            "imageCache.renderedCleanup.enabled",
            "imageCache.renderedCleanup.maxIdleDays",
        )
        fun sectionRank(field: ConfigFieldSpec): Int {
            val index = sectionOrder.indexOf(field.section)
            return if (index >= 0) index else sectionOrder.size
        }
        fun fieldRank(field: ConfigFieldSpec): Int {
            val index = fieldOrder.indexOf(field.path)
            return if (index >= 0) index else fieldOrder.size
        }
        return withIndex()
            .sortedWith(compareBy<IndexedValue<ConfigFieldSpec>>(
                { sectionRank(it.value) },
                { fieldRank(it.value) },
                { it.index },
            ))
            .map { it.value }
    }

    public fun validate(config: MainDynamicConfig) {
        require(config.command.prefix.isNotBlank()) { "命令前缀不能为空" }
        val memoryPrefixes = config.keywordMemory.prefixes.map(::normalizeKeyword)
        require(memoryPrefixes.size <= 20 && memoryPrefixes.all { it.length in 1..40 && it.none(Char::isISOControl) }) {
            "最多允许 20 个记忆前缀，每个为 1 至 40 个字符"
        }
        require(memoryPrefixes.distinct().size == memoryPrefixes.size) { "关键词记忆前缀不能重复" }
        require(memoryPrefixes.none { CommandParser.parse(it, config.command.prefix) != null }) { "关键词记忆前缀不能使用命令前缀" }
        val dynamicTriggers = config.dynamicReplies.textTriggers + config.dynamicReplies.imageTriggers
        require(dynamicTriggers.all { it.trim().length in 1..160 && CommandParser.parse(it, config.command.prefix) == null }) {
            "动态原文或原图触发词必须为 1 至 160 个字符，且不能使用命令前缀"
        }
        require(dynamicTriggers.map(::normalizeKeyword).distinct().size == dynamicTriggers.size) {
            "动态原文与原图触发词不能重复"
        }
        val platformTemplates = config.dynamicReplies.platforms.map { it.platformId.trim().lowercase() }
        require(platformTemplates.none(String::isBlank) && platformTemplates.distinct().size == platformTemplates.size) {
            "动态回复模板的平台不能为空或重复"
        }
        (listOf(config.dynamicReplies.textTemplate, config.dynamicReplies.imageTemplate) + config.dynamicReplies.platforms.flatMap { listOf(it.textTemplate, it.imageTemplate) })
            .filter(String::isNotBlank)
            .forEach(MessageTemplateEngine::compile)
        config.command.permissions.forEachIndexed { index, rule ->
            require(rule.commandPath.isNotBlank()) { "command.permissions[$index].commandPath 不能为空" }
            require(rule.platformId.isNotBlank()) { "command.permissions[$index].platformId 不能为空" }
            require(rule.targetId.isNotBlank()) { "command.permissions[$index].targetId 不能为空" }
            require(rule.scopeId.isNotBlank()) { "command.permissions[$index].scopeId 不能为空" }
            require(rule.threadId.isNotBlank()) { "command.permissions[$index].threadId 不能为空" }
            require(rule.botAccountId.isNotBlank()) { "command.permissions[$index].botAccountId 不能为空" }
            require(rule.senderId.isNotBlank()) { "command.permissions[$index].senderId 不能为空" }
            require(rule.role != CommandRole.NONE) {
                "command.permissions[$index].role 不能为 NONE"
            }
            require(rule.senderId != "*" || rule.role != CommandRole.ADMIN) {
                "command.permissions[$index] 不能把全部发送者直接设为管理员"
            }
        }
        require(config.linkParsing.maxLinksPerMessage >= 1) { "单条消息最大解析链接数至少为 1" }
        require(config.linkParsing.autoDedupeTtlSeconds >= 0.0) { "自动去重时间窗口不能为负数" }
        require(config.templates.platforms.all { it.platformId.isNotBlank() }) { "模板来源平台不能为空" }
        require(config.templates.platforms.map { it.platformId.trim().lowercase() }.distinct().size == config.templates.platforms.size) {
            "模板来源平台不能重复"
        }
        config.templates.platforms.forEach { platform ->
            platform.templates.forEach { (purpose, types) ->
                val normalizedPurpose = purpose.trim().lowercase()
                require(TemplatePurposes.isValidId(normalizedPurpose)) { "模板用途 ID 不合法：$purpose" }
                types.forEach { (type, value) ->
                    val normalizedType = type.trim().lowercase()
                    require(TemplateTypes.isValidId(normalizedType)) { "模板类型 ID 不合法：$type" }
                    if (value.isNotBlank()) MessageTemplateEngine.compile(value)
                }
            }
        }
        config.templates.legacyDefaults.forEach { (purpose, types) ->
            require(TemplatePurposes.isValidId(purpose.trim().lowercase())) { "历史模板用途 ID 不合法：$purpose" }
            types.forEach { (type, value) ->
                require(TemplateTypes.isValidId(type.trim().lowercase())) { "历史模板类型 ID 不合法：$type" }
                if (value.isNotBlank()) MessageTemplateEngine.compile(value)
            }
        }
        val videoDownload = config.linkParsing.videoDownload
        require(videoDownload.maxDurationSeconds >= 0) { "视频最大时长不能为负数" }
        require(videoDownload.maxFileMegabytes.isFiniteNumber()) { "视频最大大小必须是有效数字" }
        require(videoDownload.maxFileMegabytes >= 0.0) { "视频最大大小不能为负数" }
        require(videoDownload.cacheRoot.isNotBlank()) { "视频缓存目录不能为空" }
        require(videoDownload.timeoutSeconds > 0.0) { "视频下载超时必须大于 0 秒" }
        require(videoDownload.maxConcurrentDownloads >= 1) { "视频下载并发数至少为 1" }
        require(videoDownload.cleanupMaxIdleDays >= 0) { "视频缓存最大闲置天数不能为负数" }
        require(config.imageCache.sourceRoot.isNotBlank()) { "原图缓存目录不能为空" }
        require(config.imageCache.renderedRoot.isNotBlank()) { "渲染图片目录不能为空" }
        require(config.imageCache.downloadTimeoutSeconds > 0.0) { "图片下载超时必须大于 0 秒" }
        require(config.imageCache.maxImageMegabytes.isFiniteNumber()) { "单张图片大小上限必须是有效数字" }
        require(config.imageCache.maxImageMegabytes > 0.0) { "单张图片大小上限必须大于 0 MB" }
        require(config.imageCache.maxConcurrentDownloads >= 1) { "最大并发下载数至少为 1" }
        require(config.imageCache.memoryMaxMegabytes.isFiniteNumber()) { "图片内存缓存上限必须是有效数字" }
        require(config.imageCache.memoryMaxMegabytes >= 0.0) { "图片内存缓存上限不能为负数" }
        require(config.imageCache.memoryMaxEntries >= 0) { "图片内存缓存最大条数不能为负数" }
        require(config.imageCache.cleanupCron.isNotBlank()) { "清理任务 Cron 不能为空" }
        require(config.imageCache.sourceCleanup.maxIdleDays >= 0) { "原图最大闲置天数不能为负数" }
        require(config.imageCache.renderedCleanup.maxIdleDays >= 0) { "渲染图片最大闲置天数不能为负数" }
        validateMediaDelivery(config)
        require(config.notifications.dedupeSeconds >= 0) { "通知去重时间不能为负数" }
        require(config.notifications.routeMonitorIntervalSeconds >= 1) { "Bot 状态检查间隔至少为 1 秒" }
        require(config.notifications.routeUnavailableNotifyDelaySeconds >= 0) { "Bot 掉线通知确认时间不能为负数" }
        val notificationTargetKeys = config.notifications.adminTargets
            .filter { it.enabled }
            .mapIndexed { index, target ->
                require(target.platformId.isNotBlank()) { "notifications.adminTargets[$index].platformId 不能为空" }
                require(target.externalId.isNotBlank()) { "notifications.adminTargets[$index].externalId 不能为空" }
                TargetAddress.of(
                    platformId = target.platformId,
                    kind = target.targetKind,
                    externalId = target.externalId,
                    scopeId = target.scopeId,
                    threadId = target.threadId,
                    accountId = target.accountId,
                ).stableValue()
            }
        val duplicatedNotificationTargets = notificationTargetKeys.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        require(duplicatedNotificationTargets.isEmpty()) {
            "通知目标不能重复"
        }
        require(config.delivery.maxAttempts >= 1) { "最大投递尝试次数至少为 1" }
        require(config.delivery.retryDelaySeconds > 0.0) { "投递重试间隔必须大于 0 秒" }
        require(config.delivery.dispatchConcurrency >= 1) { "投递并发数至少为 1" }
        require(config.delivery.lockTtlSeconds > 0.0) { "投递锁超时必须大于 0 秒" }
        require(config.delivery.historyRetentionDays >= 0) { "消息记录保留天数不能为负数" }
        require(config.delivery.cleanupCron.isNotBlank()) { "消息记录清理 Cron 不能为空" }
        require(config.messageRouting.defaultPolicy.failureCooldownSeconds >= 1) { "默认失败冷却秒数至少为 1" }
        val routePlatformIds = config.messageRouting.platformPolicies.map { it.platformId.trim().lowercase() }
        require(routePlatformIds.none { it.isBlank() }) { "按平台路由策略的平台 ID 不能为空" }
        val duplicatedRoutePlatforms = routePlatformIds.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        require(duplicatedRoutePlatforms.isEmpty()) {
            "按平台路由策略的平台 ID 不能重复：${duplicatedRoutePlatforms.joinToString(",")}"
        }
        config.messageRouting.platformPolicies.forEachIndexed { index, platformPolicy ->
            require(platformPolicy.policy.failureCooldownSeconds >= 1) {
                "messageRouting.platformPolicies[$index].policy.failureCooldownSeconds 至少为 1"
            }
        }
        require(config.draw.layout.isNotBlank()) { "绘图布局不能为空" }
        require(DrawLayoutRegistry.hasSuite(config.draw.layout)) {
            "绘图布局必须是 ${DrawLayoutRegistry.options().joinToString("|") { it.value }} 之一"
        }
        DrawThemeFactory.parseThemeColors(config.draw.themeColors)
        require(config.draw.scale.isFiniteNumber()) { "绘图倍率必须是有效数字" }
        require(config.draw.scale >= DRAW_SCALE_MIN) { "绘图倍率至少为 $DRAW_SCALE_MIN" }
        require(config.draw.scale <= DRAW_SCALE_MAX) { "绘图倍率不能大于 $DRAW_SCALE_MAX" }
        require(config.draw.scale.toFloat().isFinite()) { "绘图倍率过大" }
        require(config.draw.font.typography.lineHeightScale.isFiniteNumber()) { "行高微调系数必须是有效数字" }
        require(config.draw.font.typography.lineHeightScale in 0.75..1.5) {
            "行高微调系数必须在 0.75 到 1.5 之间"
        }
        require(config.draw.font.typography.letterSpacingEm.isFiniteNumber()) { "字间距偏移必须是有效数字" }
        require(config.draw.font.typography.letterSpacingEm in -0.08..0.08) {
            "字间距偏移必须在 -0.08 到 0.08 之间"
        }
        val catalogUrl = config.pluginCatalog.url.trim()
        if (catalogUrl.isNotBlank()) {
            require(catalogUrl.startsWith("https://", ignoreCase = true)) { "插件列表地址必须使用 https://" }
        }
        require(config.pluginCatalog.cacheSeconds >= 0) { "插件列表缓存时间不能为负数" }
        require(config.pluginCatalog.downloadTimeoutSeconds > 0.0) { "插件下载超时必须大于 0 秒" }
        require(config.pluginCatalog.maxDownloadMegabytes.isFiniteNumber()) { "插件最大下载大小必须是有效数字" }
        require(config.pluginCatalog.maxDownloadMegabytes > 0.0) { "插件最大下载大小必须大于 0 MB" }
        require(config.plugin.hookTimeoutSeconds in 1L..3600L) { "插件启动钩子超时必须为 1 到 3600 秒" }
        val proxy = config.network.proxy
        if (proxy.enabled) {
            require(proxy.host.isNotBlank()) { "启用网络代理时代理主机不能为空" }
            require(proxy.port in 1..65_535) { "网络代理端口必须在 1 到 65535 之间" }
        }
        require(config.webAdmin.port in 1..65_535) { "Web 后台端口必须在 1 到 65535 之间" }
        require(config.webAdmin.host.isNotBlank()) { "Web 后台监听地址不能为空" }
        require(config.webAdmin.logBufferCapacity in 100..AdminLogBuffer.MAX_CAPACITY) {
            "日志缓冲容量必须在 100 到 ${AdminLogBuffer.MAX_CAPACITY} 之间"
        }
        if (config.webAdmin.enabled) {
            require(config.webAdmin.token.isNotBlank()) { "启用 Web 后台时 token 不能为空" }
        }
    }

    private fun validateMediaDelivery(config: MainDynamicConfig) {
        val delivery = config.mediaDelivery
        val defaultProfileId = delivery.defaultProfileId.trim()
        require(defaultProfileId.isNotBlank()) { "默认媒体交付 profile ID 不能为空" }
        require(delivery.profiles.isNotEmpty()) { "至少需要配置一个媒体交付 profile" }

        val profileIds = delivery.profiles.map { it.id.trim() }
        require(profileIds.none { it.isBlank() }) { "媒体交付 profile ID 不能为空" }
        val duplicatedProfileIds = profileIds.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        require(duplicatedProfileIds.isEmpty()) {
            "媒体交付 profile ID 不能重复：${duplicatedProfileIds.joinToString(",")}"
        }
        require(defaultProfileId in profileIds) { "默认媒体交付 profile 不存在：$defaultProfileId" }

        delivery.profiles.forEachIndexed { index, profile ->
            require(profile.signedUrl.ttlSeconds >= 1) {
                "mediaDelivery.profiles[$index].signedUrl.ttlSeconds 至少为 1"
            }
            require(profile.base64Fallback.maxMegabytes.isFiniteNumber()) {
                "mediaDelivery.profiles[$index].base64Fallback.maxMegabytes 必须是有效数字"
            }
            require(profile.base64Fallback.maxMegabytes >= 0.0) {
                "mediaDelivery.profiles[$index].base64Fallback.maxMegabytes 不能为负数"
            }
            require(profile.auto.probeCacheMinutes >= 1) {
                "mediaDelivery.profiles[$index].auto.probeCacheMinutes 至少为 1"
            }
            require(profile.auto.failedProbeCacheMinutes >= 1) {
                "mediaDelivery.profiles[$index].auto.failedProbeCacheMinutes 至少为 1"
            }
            val baseUrl = profile.signedUrl.publicBaseUrl.trim()
            if (profile.type == MediaDeliveryType.SIGNED_URL) {
                require(baseUrl.isNotBlank()) {
                    "媒体交付 profile ${profile.id} 使用外部访问时必须填写访问地址"
                }
                require(baseUrl.startsWith("http://", ignoreCase = true) ||
                    baseUrl.startsWith("https://", ignoreCase = true)) {
                    "媒体交付 profile ${profile.id} 的外部访问地址必须以 http:// 或 https:// 开头"
                }
                require(config.webAdmin.enabled) {
                    "媒体交付 profile ${profile.id} 使用外部访问地址时需要启用 Web 后台服务"
                }
                require(profile.signedUrl.signingSecret.isNotBlank()) {
                    "媒体交付 profile ${profile.id} 的签名密钥不能为空"
                }
            }
            if (profile.type == MediaDeliveryType.LOCAL_FILE) {
                profile.localFile.pathMappings.forEachIndexed { mappingIndex, mapping ->
                    if (mapping.enabled) {
                        require(mapping.botRoot.isNotBlank()) {
                            "mediaDelivery.profiles[$index].localFile.pathMappings[$mappingIndex].botRoot 不能为空"
                        }
                        require(mapping.clientRoot.isNotBlank()) {
                            "mediaDelivery.profiles[$index].localFile.pathMappings[$mappingIndex].clientRoot 不能为空"
                        }
                    }
                }
            }
        }
    }

    public fun restartTargets(previous: MainDynamicConfig, next: MainDynamicConfig): List<String> {
        val targets = linkedSetOf<String>()
        if (previous.webAdmin.enabled != next.webAdmin.enabled ||
            previous.webAdmin.host != next.webAdmin.host ||
            previous.webAdmin.port != next.webAdmin.port
        ) {
            targets += "Web 后台"
        }
        if (previous.imageCache != next.imageCache) {
            targets += "主程序"
        }
        if (previous.linkParsing.videoDownload.cacheRoot != next.linkParsing.videoDownload.cacheRoot ||
            previous.linkParsing.videoDownload.cleanupMaxIdleDays != next.linkParsing.videoDownload.cleanupMaxIdleDays
        ) {
            targets += "主程序"
        }
        if (previous.delivery.retryDelaySeconds != next.delivery.retryDelaySeconds ||
            previous.delivery.historyRetentionDays != next.delivery.historyRetentionDays ||
            previous.delivery.cleanupCron != next.delivery.cleanupCron
        ) {
            targets += "主程序"
        }
        if (previous.notifications.routeMonitorIntervalSeconds != next.notifications.routeMonitorIntervalSeconds) {
            targets += "主程序"
        }
        if (previous.plugin != next.plugin) {
            targets += "主程序"
        }
        return targets.toList()
    }

    public fun commandRoleOptions(): List<ConfigFieldOption> {
        return CommandRole.entries.filter { it != CommandRole.NONE }.map {
            ConfigFieldOption(
                value = it.name,
                label = when (it) {
                    CommandRole.USER -> "普通用户"
                    CommandRole.MANAGER -> "目标管理员"
                    CommandRole.ADMIN -> "系统管理员"
                    CommandRole.NONE -> "无权限"
                },
            )
        }
    }

    public fun commandReceiveModeOptions(): List<ConfigFieldOption> {
        return listOf(
            ConfigFieldOption(CommandReceiveMode.PRIMARY_OR_MENTIONED.name, "主 Bot 或被 @ 的 Bot"),
            ConfigFieldOption(CommandReceiveMode.MENTIONED_ONLY.name, "必须 @ 当前 Bot"),
            ConfigFieldOption(CommandReceiveMode.ANY.name, "所有 Bot 都处理"),
        )
    }

    public fun chatTypeOptions(): List<ConfigFieldOption> {
        return listOf(TargetKind.GROUP, TargetKind.USER, TargetKind.CHANNEL)
            .map { ConfigFieldOption(it.name, it.name) }
    }

    public fun messageRoutingStrategyOptions(): List<ConfigFieldOption> {
        return listOf(
            ConfigFieldOption(MessageSinkRoutingStrategy.ROUND_ROBIN.name, "轮询分担"),
            ConfigFieldOption(MessageSinkRoutingStrategy.PRIMARY_BACKUP.name, "主备切换"),
        )
    }

    public fun notificationSeverityOptions(): List<ConfigFieldOption> {
        return listOf(
            ConfigFieldOption(SystemNotificationSeverity.INFO.name, "INFO 信息"),
            ConfigFieldOption(SystemNotificationSeverity.WARN.name, "WARN 警告"),
            ConfigFieldOption(SystemNotificationSeverity.ERROR.name, "ERROR 错误"),
            ConfigFieldOption(SystemNotificationSeverity.CRITICAL.name, "CRITICAL 严重"),
        )
    }

    public fun linkVideoQualityOptions(): List<ConfigFieldOption> {
        return listOf(
            ConfigFieldOption(LinkVideoQuality.AUTO_LOWEST.name, "自动最低"),
            ConfigFieldOption(LinkVideoQuality.P240.name, "最高 240P"),
            ConfigFieldOption(LinkVideoQuality.P360.name, "最高 360P"),
            ConfigFieldOption(LinkVideoQuality.P480.name, "最高 480P"),
            ConfigFieldOption(LinkVideoQuality.P720.name, "最高 720P"),
            ConfigFieldOption(LinkVideoQuality.P720_60.name, "最高 720P60"),
            ConfigFieldOption(LinkVideoQuality.P1080.name, "最高 1080P"),
            ConfigFieldOption(LinkVideoQuality.P1080_PLUS.name, "最高 1080P+"),
            ConfigFieldOption(LinkVideoQuality.P1080_60.name, "最高 1080P60"),
            ConfigFieldOption(LinkVideoQuality.P4K.name, "最高 4K"),
            ConfigFieldOption(LinkVideoQuality.HDR.name, "最高 HDR"),
            ConfigFieldOption(LinkVideoQuality.DOLBY.name, "最高 杜比视界"),
            ConfigFieldOption(LinkVideoQuality.P8K.name, "最高 8K"),
            ConfigFieldOption(LinkVideoQuality.AUTO_HIGHEST.name, "自动最高"),
        )
    }

    public fun networkProxyTypeOptions(): List<ConfigFieldOption> {
        return listOf(
            ConfigFieldOption(NetworkProxyType.HTTP.name, "HTTP"),
            ConfigFieldOption(NetworkProxyType.SOCKS.name, "SOCKS"),
        )
    }

    private fun Double.isFiniteNumber(): Boolean {
        return !isNaN() && !isInfinite()
    }
}
