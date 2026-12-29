package top.colter.dynamic.admin

import top.colter.dynamic.template.TemplateCatalogDto
import top.colter.dynamic.template.TemplateCatalogService
import top.colter.dynamic.template.TemplateSinkDto
import top.colter.dynamic.template.TemplateFormatDto
import top.colter.dynamic.template.TemplateFormatSnippetDto
import top.colter.dynamic.core.plugin.MessageFormatDescriptor
import top.colter.dynamic.core.plugin.MessageButtonLimits
import top.colter.dynamic.core.plugin.MessageFormatProvider
import top.colter.dynamic.util.displayValue

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.MainConfigForms
import top.colter.dynamic.LinkParseTriggerMode
import top.colter.dynamic.core.config.ConfigApplyResult
import top.colter.dynamic.core.config.ConfigService
import top.colter.dynamic.core.config.ConfigFormSpec
import top.colter.dynamic.core.config.ConfigurablePlugin
import top.colter.dynamic.config.YamlConfigService
import top.colter.dynamic.command.CommandBootstrapService
import top.colter.dynamic.command.CommandBootstrapSnapshot
import top.colter.dynamic.command.CommandBootstrapStatus
import top.colter.dynamic.command.CommandRegistry
import top.colter.dynamic.core.data.DeliveryStatus
import top.colter.dynamic.core.data.DynamicBlockKind
import top.colter.dynamic.core.data.DynamicFilterAction
import top.colter.dynamic.core.data.DynamicFilterRule
import top.colter.dynamic.core.data.EntityState
import top.colter.dynamic.core.data.FilterCondition
import top.colter.dynamic.core.data.IncomingMessageRecordPolicyType
import top.colter.dynamic.core.data.IncomingProcessingResult
import top.colter.dynamic.core.data.IncomingProcessingStage
import top.colter.dynamic.core.data.Message
import top.colter.dynamic.core.data.MessageDelivery
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageImportance
import top.colter.dynamic.core.data.MessageRecordPolicyType
import top.colter.dynamic.core.data.MessageVisibility
import top.colter.dynamic.core.data.OutboundMessageKind
import top.colter.dynamic.core.data.PlatformCapability
import top.colter.dynamic.core.data.PlatformId
import top.colter.dynamic.core.data.Publisher
import top.colter.dynamic.core.data.PublisherInfo
import top.colter.dynamic.core.data.PublisherKey
import top.colter.dynamic.core.data.PublisherKind
import top.colter.dynamic.core.data.PublisherLiveStatus
import top.colter.dynamic.core.data.SourceCursor
import top.colter.dynamic.core.data.Subscriber
import top.colter.dynamic.core.data.SubscriberState
import top.colter.dynamic.core.data.Subscription
import top.colter.dynamic.core.data.SubscriptionEventKind
import top.colter.dynamic.core.data.SubscriptionPolicy
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.core.data.TextMatchMode
import top.colter.dynamic.core.data.coreJson
import top.colter.dynamic.core.data.policyType
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.core.event.SubscriptionChangedEvent
import top.colter.dynamic.core.event.SubscriptionChangeType
import top.colter.dynamic.core.link.LinkResolver
import top.colter.dynamic.link.normalizeLinkParseResolverPlatformId
import top.colter.dynamic.message.OutboundMessageService
import top.colter.dynamic.message.RENDER_VARIANT_MANUAL_FORWARD
import top.colter.dynamic.core.plugin.AccountRoutedMessageSinkPlugin
import top.colter.dynamic.core.plugin.FollowActionStatus
import top.colter.dynamic.core.plugin.MessageSinkPlugin
import top.colter.dynamic.core.plugin.MessageTargetCandidate
import top.colter.dynamic.core.plugin.MessageTargetSource
import top.colter.dynamic.plugin.PluginHandle
import top.colter.dynamic.plugin.PluginAdminPageInfo
import top.colter.dynamic.plugin.PluginInfo
import top.colter.dynamic.plugin.PluginManager
import top.colter.dynamic.plugin.PluginReloadResult
import top.colter.dynamic.plugin.PluginScanResult
import top.colter.dynamic.plugin.PluginState
import top.colter.dynamic.plugin.PluginTaskInfo
import top.colter.dynamic.core.plugin.PublisherBatchLookupPlugin
import top.colter.dynamic.core.plugin.PublisherFollowPlugin
import top.colter.dynamic.core.plugin.PublisherLookupPlugin
import top.colter.dynamic.core.plugin.PublisherLoginProvider
import top.colter.dynamic.core.plugin.PublisherLoginResult
import top.colter.dynamic.core.plugin.PublisherLoginStatus
import top.colter.dynamic.core.plugin.PublisherLoginMethod
import top.colter.dynamic.core.plugin.PluginDescriptor
import top.colter.dynamic.core.task.TaskSchedule
import top.colter.dynamic.core.task.TaskScheduler
import top.colter.dynamic.core.task.TaskSnapshot
import top.colter.dynamic.core.task.TaskStatus
import top.colter.dynamic.draw.DefaultPublisherThemeInitializer
import top.colter.dynamic.draw.DrawLayoutRegistry
import top.colter.dynamic.draw.resolveDrawLayout
import top.colter.dynamic.draw.DrawThemePalette
import top.colter.dynamic.draw.DrawThemeFactory
import top.colter.dynamic.draw.PublisherDrawThemeService
import top.colter.dynamic.draw.PublisherThemeInitializer
import top.colter.dynamic.repository.DynamicFilterRuleRepository
import top.colter.dynamic.repository.KeywordResponseRepository
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.data.KeywordResponseDefinition
import top.colter.dynamic.command.CommandParser
import top.colter.dynamic.media.KeywordResponseMediaService
import top.colter.dynamic.repository.KEYWORD_MEDIA_PREFIX
import top.colter.dynamic.repository.IncomingMessageAuditRecord
import top.colter.dynamic.repository.IncomingMessageAuditRepository
import top.colter.dynamic.repository.IncomingMessageAuditWithProcessing
import top.colter.dynamic.repository.IncomingProcessingAuditRecord
import top.colter.dynamic.repository.LinkParseTargetConfigRepository
import top.colter.dynamic.repository.MessageDeliveryHealth
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.MessageDeliveryResultFilter
import top.colter.dynamic.repository.PublisherDrawLayoutRepository
import top.colter.dynamic.repository.PublisherDrawTheme
import top.colter.dynamic.repository.PublisherDrawThemeRepository
import top.colter.dynamic.repository.PersistenceManager
import top.colter.dynamic.repository.PublisherLiveRecord
import top.colter.dynamic.repository.PublisherLiveRecordRepository
import top.colter.dynamic.repository.PublisherLiveStatusRepository
import top.colter.dynamic.repository.PublisherRepository
import top.colter.dynamic.repository.SubscriberRepository
import top.colter.dynamic.repository.SourceCursorRepository
import top.colter.dynamic.repository.SubscriptionRepository
import top.colter.dynamic.repository.SubscriptionMutationResult
import top.colter.dynamic.repository.UpsertResult
import top.colter.dynamic.repository.targetDisplayName
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import top.colter.dynamic.core.tools.nowInstant
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.encodeToJsonElement
import top.colter.dynamic.plugin.PluginCapability
import top.colter.dynamic.core.tools.loggerFor

private val logger = loggerFor<AdminService>()

/**
 * 主程序版本，供后台“关于”页展示。
 *
 * 版本号由构建写入 jar manifest 的 `Implementation-Version`；从 IDE 或测试直接跑 class 文件时
 * 该属性为 null，回退为 `dev`。这样前端不需要硬编码版本号，避免发版后忘记同步。
 */
private val APP_VERSION: String = AdminService::class.java.`package`
    ?.implementationVersion
    ?.takeIf { it.isNotBlank() }
    ?: "dev"

private val legacySubscriptionYamlMapper: ObjectMapper = ObjectMapper(YAMLFactory()).registerKotlinModule()

public class AdminService(
    private val pluginProvider: () -> List<PluginInfo>,
    private val messageSinkProvider: () -> List<PluginHandle<MessageSinkPlugin>> = { emptyList() },
    private val publisherLoginProvider: () -> List<PluginHandle<PublisherLoginProvider>> = { emptyList() },
    private val publisherLookupProvider: () -> List<PluginHandle<PublisherLookupPlugin>> = { emptyList() },
    private val linkResolverProvider: () -> List<PluginHandle<LinkResolver>> = { emptyList() },
    private val publisherLookupResolver: (String) -> PublisherLookupPlugin?,
    private val publisherFollowResolver: (String) -> PublisherFollowPlugin?,
    private val configurablePluginProvider: () -> List<PluginHandle<ConfigurablePlugin<*>>> = { emptyList() },
    private val pluginAdminPageProvider: () -> List<PluginAdminPageInfo> = { emptyList() },
    private val configProvider: () -> MainDynamicConfig,
    private val mainConfigUpdater: (MainDynamicConfig) -> ConfigApplyResult = {
        throw IllegalStateException("主配置编辑未初始化")
    },
    private val configService: ConfigService = YamlConfigService(),
    private val commandRegistry: CommandRegistry = CommandRegistry(),
    private val eventBus: EventBus = EventBus(),
    private val outboundMessageService: OutboundMessageService = OutboundMessageService(),
    private val pluginReloader: (String) -> PluginReloadResult = {
        throw IllegalStateException("插件重载功能未配置")
    },
    private val pluginStarter: (String) -> Unit = {
        throw IllegalStateException("插件启动功能未配置")
    },
    private val pluginStopper: (String) -> Unit = {
        throw IllegalStateException("插件停止功能未配置")
    },
    private val pluginScanner: () -> PluginScanResult = {
        throw IllegalStateException("插件扫描功能未配置")
    },
    private val mainTaskScheduler: TaskScheduler? = null,
    private val pluginTaskProvider: () -> List<PluginTaskInfo> = { emptyList() },
    private val pluginTaskResolver: (String, String) -> PluginTaskInfo? = { _, _ -> null },
    private val pluginTaskStarter: (String, String) -> Boolean = { _, _ -> false },
    private val pluginTaskStopper: suspend (String, String) -> Boolean = { _, _ -> false },
    private val pluginTaskRestarter: suspend (String, String) -> Boolean = { _, _ -> false },
    private val pluginCatalogService: PluginCatalogService? = null,
    private val startedAtEpochMillis: Long = System.currentTimeMillis(),
    private val databasePathProvider: () -> String? = { PersistenceManager.currentPath() },
    private val publisherDrawThemeService: PublisherDrawThemeService = PublisherDrawThemeService(),
    private val publisherThemeInitializer: PublisherThemeInitializer = DefaultPublisherThemeInitializer(configProvider = configProvider),
    private val commandBootstrapService: CommandBootstrapService? = null,
    private val keywordResponseMediaService: KeywordResponseMediaService = KeywordResponseMediaService(configProvider),
    private val messageFormatProvider: () -> List<PluginHandle<MessageFormatProvider>> = { emptyList() },
    private val templateCatalogService: TemplateCatalogService = TemplateCatalogService(configProvider = configProvider),
) {
    private val loginStateCache: ConcurrentHashMap<String, CachedLoginState> = ConcurrentHashMap()
    private val publisherCandidateCacheLock = Any()
    private val publisherCandidateCache = LinkedHashMap<String, CachedPublisherCandidate>()
    private val publisherSearchCacheLock = Any()
    private val publisherSearchCache = LinkedHashMap<String, CachedPublisherSearchCandidates>()
    private val subscriberTargetCandidateCacheLock = Any()
    private val subscriberTargetCandidateCache = LinkedHashMap<String, CachedMessageTargetCandidate>()

    public fun keywordResponses(): KeywordResponseListDto {
        val (definitions, overrides) = KeywordResponseRepository.findAll()
        return KeywordResponseListDto(definitions, overrides, KeywordResponseRepository.mediaBytesUsed(), KeywordResponseRepository.MEDIA_QUOTA_BYTES)
    }

    public fun saveKeywordResponse(request: KeywordResponseUpdateRequest): KeywordResponseDefinition {
        val commandPrefix = configProvider().command.prefix
        require((listOf(request.keyword) + request.aliases).none { CommandParser.parse(it, commandPrefix) != null }) {
            "关键词和别名不能使用命令前缀"
        }
        return keywordResponseMediaService.saveDefinition(request)
    }

    public fun deleteKeywordResponse(id: Int): ActionResultResponse {
        val deleted = keywordResponseMediaService.deleteDefinition(id)
        return ActionResultResponse(deleted, if (deleted) "关键词已删除" else "关键词不存在")
    }

    public fun deleteKeywordResponseOverride(id: Int): ActionResultResponse {
        val deleted = keywordResponseMediaService.clearOverride(id)
        return ActionResultResponse(deleted, if (deleted) "会话覆盖已清除" else "会话覆盖不存在")
    }

    public fun keywordImageMaxBytes(): Long = keywordResponseMediaService.imageMaxBytes()

    public suspend fun keywordImage(uri: String): AdminMediaResult {
        val (bytes, contentType) = keywordResponseMediaService.readImage(uri)
        return AdminMediaResult(bytes, io.ktor.http.ContentType.parse(contentType))
    }

    public suspend fun storeKeywordImage(bytes: ByteArray): KeywordResponseMediaUploadResponse {
        val file = keywordResponseMediaService.upload(bytes)
        return KeywordResponseMediaUploadResponse("$KEYWORD_MEDIA_PREFIX${file.sha256}", file.contentType, file.sizeBytes)
    }

    public constructor(
        pluginManager: PluginManager,
        configProvider: () -> MainDynamicConfig,
        mainConfigUpdater: (MainDynamicConfig) -> ConfigApplyResult = {
            throw IllegalStateException("主配置编辑未初始化")
        },
        configService: ConfigService = YamlConfigService(),
        commandRegistry: CommandRegistry = CommandRegistry(),
        eventBus: EventBus = EventBus(),
        outboundMessageService: OutboundMessageService = OutboundMessageService(),
        mainTaskScheduler: TaskScheduler? = null,
        startedAtEpochMillis: Long = System.currentTimeMillis(),
        commandBootstrapService: CommandBootstrapService? = null,
        keywordResponseMediaService: KeywordResponseMediaService = KeywordResponseMediaService(configProvider),
        templateCatalogService: TemplateCatalogService = TemplateCatalogService(
            templateProviderHandles = { pluginManager.getMessageTemplateProviders() },
            publisherLookupHandles = { pluginManager.getPublisherLookupPlugins() },
            publisherSourceHandles = { pluginManager.getPublisherSourcePlugins() },
            linkResolverHandles = { pluginManager.getLinkResolverPlugins(activeOnly = true) },
            latestUpdateHandles = { pluginManager.getPublisherLatestUpdateProviders() },
            pluginRevision = { pluginManager.templateCatalogRevision },
            configProvider = configProvider,
        ),
    ) : this(
        pluginProvider = { pluginManager.getAllPlugins() },
        messageSinkProvider = { pluginManager.getMessageSinkPlugins() },
        publisherLoginProvider = { pluginManager.getPublisherLoginProviders() },
        publisherLookupProvider = { pluginManager.getPublisherLookupPlugins() },
        linkResolverProvider = { pluginManager.getLinkResolverPlugins(activeOnly = false) },
        publisherLookupResolver = { platformId -> pluginManager.findPublisherLookupPlugin(platformId) },
        publisherFollowResolver = { platformId -> pluginManager.findPublisherFollowPlugin(platformId) },
        configurablePluginProvider = { pluginManager.getConfigurablePlugins() },
        pluginAdminPageProvider = { pluginManager.getPluginAdminPages() },
        configProvider = configProvider,
        mainConfigUpdater = mainConfigUpdater,
        configService = configService,
        commandRegistry = commandRegistry,
        eventBus = eventBus,
        outboundMessageService = outboundMessageService,
        pluginReloader = pluginManager::reloadPlugin,
        pluginStarter = pluginManager::startPlugin,
        pluginStopper = pluginManager::stopPlugin,
        pluginScanner = pluginManager::scanAndLoadNewPlugins,
        mainTaskScheduler = mainTaskScheduler,
        pluginTaskProvider = pluginManager::getPluginTasks,
        pluginTaskResolver = pluginManager::getPluginTask,
        pluginTaskStarter = pluginManager::startPluginTask,
        pluginTaskStopper = pluginManager::stopPluginTask,
        pluginTaskRestarter = pluginManager::restartPluginTask,
        pluginCatalogService = PluginCatalogService(
            configProvider = { configProvider().pluginCatalog },
            pluginProvider = { pluginManager.getAllPlugins() },
            pluginDirPathProvider = { pluginManager.pluginDirPath },
            pluginInstaller = pluginManager::installOrUpdatePluginJar,
            proxyConfigProvider = { configProvider().network.proxy },
        ),
        startedAtEpochMillis = startedAtEpochMillis,
        commandBootstrapService = commandBootstrapService,
        keywordResponseMediaService = keywordResponseMediaService,
        messageFormatProvider = { pluginManager.getMessageFormatProviders() },
        templateCatalogService = templateCatalogService,
    )

    public suspend fun dashboard(): DashboardResponse {
        val pluginDtos = plugins()
        val deliveryHealthWindowSeconds = DASHBOARD_DELIVERY_HEALTH_WINDOW_SECONDS
        val deliveryStatusCounts = MessageDeliveryRepository.countsByStatus(includeInternalRecords = false)
        val deliveryHealth = MessageDeliveryRepository.healthSummary(
            recentWindowSeconds = deliveryHealthWindowSeconds,
            includeInternalRecords = false,
            statusCounts = deliveryStatusCounts,
        )
        val recentCutoffEpochSeconds = (System.currentTimeMillis() / 1_000 - deliveryHealthWindowSeconds).coerceAtLeast(0)
        return DashboardResponse(
            generatedAtEpochMillis = System.currentTimeMillis(),
            system = systemStatus(),
            commandCount = commandRegistry.listCommands().size,
            publisherCount = PublisherRepository.countAll().toInt(),
            subscriberCount = SubscriberRepository.countAll().toInt(),
            subscriptionCount = SubscriptionRepository.countAll(),
            pluginStateCounts = pluginDtos
                .groupingBy { it.state }
                .eachCount()
                .toStateCounts(pluginDtos.size.toLong()),
            deliveryStatusCounts = deliveryStatusCounts.map { (status, count) -> StateCountDto(status.name, count) },
            deliveryHealth = deliveryHealth.toDto(),
            plugins = pluginDtos,
            platformLogins = platformLogins(),
            recentLogs = AdminLogBuffer.snapshot(level = "WARN,ERROR", limit = 24).entries
                .filter { it.timestampEpochMillis >= recentCutoffEpochSeconds * 1_000 }
                .takeLast(8)
                .map { it.toDto() },
            recentDeliveries = deliveries(
                status = "FAILED",
                limit = 8,
                updatedSinceEpochSeconds = recentCutoffEpochSeconds,
            ),
            commandBootstrapStatus = commandBootstrapService?.snapshot()?.status?.name,
        )
    }

    public fun commandBootstrap(): CommandBootstrapDto {
        val service = commandBootstrapService
            ?: throw IllegalStateException("命令引导服务不可用")
        return service.snapshot().toDto()
    }

    private fun CommandBootstrapSnapshot.toDto(): CommandBootstrapDto {
        return CommandBootstrapDto(
            status = status.name,
            code = code,
            expiresAtEpochSeconds = expiresAtEpochSeconds,
            remainingSeconds = remainingSeconds,
            recentAttempts = recentAttempts,
            lastAttemptAtEpochSeconds = lastAttemptAtEpochSeconds,
            admins = admins.map { CommandAdminAccountDto(platformId = it.platformId, senderId = it.senderId) },
        )
    }

    public fun rotateCommandBootstrap(): CommandBootstrapDto {
        val service = commandBootstrapService
            ?: throw IllegalStateException("命令引导服务不可用")
        if (service.snapshot().status == CommandBootstrapStatus.CLAIMED) {
            throw IllegalStateException("命令系统已初始化，无需重新生成验证码")
        }
        logger.info { "后台重新生成命令系统验证码" }
        return service.rotate().toDto()
    }

    public fun systemStatus(): SystemStatusDto {
        val runtime = Runtime.getRuntime()
        val totalMemory = runtime.totalMemory()
        val freeMemory = runtime.freeMemory()
        val config = configProvider()
        return SystemStatusDto(
            version = APP_VERSION,
            startedAtEpochMillis = startedAtEpochMillis,
            uptimeMs = (System.currentTimeMillis() - startedAtEpochMillis).coerceAtLeast(0),
            javaVersion = System.getProperty("java.version") ?: "",
            osName = System.getProperty("os.name") ?: "",
            availableProcessors = runtime.availableProcessors(),
            usedMemoryBytes = totalMemory - freeMemory,
            freeMemoryBytes = freeMemory,
            totalMemoryBytes = totalMemory,
            maxMemoryBytes = runtime.maxMemory(),
            databasePath = databasePathProvider(),
            mainConfigPath = configService.resolvePath(MainDynamicConfig.CONFIG_ID).toString(),
            webAdminEnabled = config.webAdmin.enabled,
            webAdminHost = config.webAdmin.host,
            webAdminPort = config.webAdmin.port,
        )
    }

    public fun tasks(): TaskListResponse {
        val taskDtos = currentTaskDtos()
        return TaskListResponse(
            generatedAtEpochMillis = System.currentTimeMillis(),
            tasks = taskDtos,
            statusCounts = taskDtos
                .groupingBy { it.status }
                .eachCount()
                .toStateCounts(taskDtos.size.toLong()),
        )
    }

    public suspend fun startTask(ownerType: String, ownerId: String, taskId: String): TaskOperationResponse {
        return operateTask(ownerType, ownerId, taskId, "恢复") { normalizedType, normalizedOwner, id ->
            when (normalizedType) {
                TASK_OWNER_MAIN -> mainTaskScheduler?.start(id) ?: false
                TASK_OWNER_PLUGIN -> pluginTaskStarter(normalizedOwner, id)
                else -> false
            }
        }
    }

    public suspend fun stopTask(ownerType: String, ownerId: String, taskId: String): TaskOperationResponse {
        return operateTask(ownerType, ownerId, taskId, "停止") { normalizedType, normalizedOwner, id ->
            when (normalizedType) {
                TASK_OWNER_MAIN -> mainTaskScheduler?.stop(id) ?: false
                TASK_OWNER_PLUGIN -> pluginTaskStopper(normalizedOwner, id)
                else -> false
            }
        }
    }

    public suspend fun restartTask(ownerType: String, ownerId: String, taskId: String): TaskOperationResponse {
        return operateTask(ownerType, ownerId, taskId, "重启") { normalizedType, normalizedOwner, id ->
            when (normalizedType) {
                TASK_OWNER_MAIN -> mainTaskScheduler?.restart(id) ?: false
                TASK_OWNER_PLUGIN -> pluginTaskRestarter(normalizedOwner, id)
                else -> false
            }
        }
    }

    public fun logs(
        since: Long? = null,
        level: String? = null,
        logger: String? = null,
        query: String? = null,
        limit: Int? = null,
    ): AdminLogResponse {
        val snapshot = AdminLogBuffer.snapshot(
            since = since,
            level = level,
            logger = logger,
            query = query,
            limit = limit ?: 300,
        )
        return AdminLogResponse(
            entries = snapshot.entries.map { it.toDto() },
            nextSince = snapshot.nextSince,
            capacity = snapshot.capacity,
            retainedCount = snapshot.retainedCount,
        )
    }

    public fun deliveries(
        status: String? = null,
        platformId: String? = null,
        targetKind: String? = null,
        targetId: String? = null,
        messageKind: String? = null,
        messageImportance: String? = null,
        messageVisibility: String? = null,
        messageRecordPolicy: String? = null,
        sinkRouteId: String? = null,
        sinkAccountId: String? = null,
        result: String? = null,
        query: String? = null,
        updatedSinceEpochSeconds: Long? = null,
        limit: Int? = null,
        includeInternal: Boolean = false,
    ): List<MessageDeliveryDto> {
        val deliveryStatus = status
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<DeliveryStatus>(it, "status") }
        val deliveryTargetKind = targetKind
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<TargetKind>(it, "targetKind") }
        val outboundMessageKind = messageKind
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<OutboundMessageKind>(it, "messageKind") }
        val outboundMessageImportance = messageImportance
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<MessageImportance>(it, "messageImportance") }
        val outboundMessageVisibility = messageVisibility
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<MessageVisibility>(it, "messageVisibility") }
        val outboundMessageRecordPolicy = messageRecordPolicy
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<MessageRecordPolicyType>(it, "messageRecordPolicy") }
        val deliveryResultFilter = result
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<MessageDeliveryResultFilter>(it, "result") }
        val includeInternalRecords = includeInternal ||
            outboundMessageKind != null ||
            outboundMessageImportance != null ||
            outboundMessageVisibility != null ||
            outboundMessageRecordPolicy != null
        return MessageDeliveryRepository
            .findRecentWithMessages(
                status = deliveryStatus,
                platformId = platformId,
                targetKind = deliveryTargetKind,
                targetId = targetId,
                messageKind = outboundMessageKind,
                messageImportance = outboundMessageImportance,
                messageVisibility = outboundMessageVisibility,
                messageRecordPolicy = outboundMessageRecordPolicy,
                sinkRouteId = sinkRouteId,
                sinkAccountId = sinkAccountId,
                resultFilter = deliveryResultFilter,
                query = query,
                updatedSinceEpochSeconds = updatedSinceEpochSeconds,
                limit = limit ?: 50,
                includeInternalRecords = includeInternalRecords,
            )
            .map { it.delivery.toDto(message = it.message) }
    }

    public fun delivery(id: Int): MessageDeliveryDetailDto {
        val delivery = MessageDeliveryRepository.findById(id)
            ?: throw NoSuchElementException("消息记录不存在：$id")
        val message = MessageDeliveryRepository.findMessage(delivery.messageId)
        return MessageDeliveryDetailDto(
            delivery = delivery.toDto(message = message),
            message = message?.toJsonElement(),
        )
    }

    public fun incomingMessages(
        recordPolicy: String? = null,
        intent: String? = null,
        platformId: String? = null,
        targetKind: String? = null,
        targetId: String? = null,
        senderId: String? = null,
        sourcePlugin: String? = null,
        traceId: String? = null,
        result: String? = null,
        stage: String? = null,
        commandPath: String? = null,
        query: String? = null,
        includeTrace: Boolean = false,
        limit: Int? = null,
    ): List<IncomingMessageAuditDto> {
        val incomingRecordPolicy = recordPolicy
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<IncomingMessageRecordPolicyType>(it, "recordPolicy") }
        val incomingTargetKind = targetKind
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<TargetKind>(it, "targetKind") }
        val processingResult = result
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<IncomingProcessingResult>(it, "result") }
        val processingStage = stage
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { parseEnum<IncomingProcessingStage>(it, "stage") }
        return IncomingMessageAuditRepository
            .findRecent(
                recordPolicy = incomingRecordPolicy,
                intent = intent,
                platformId = platformId,
                targetKind = incomingTargetKind,
                targetId = targetId,
                senderId = senderId,
                sourcePlugin = sourcePlugin,
                traceId = traceId,
                result = processingResult,
                stage = processingStage,
                commandPath = commandPath,
                query = query,
                includeTrace = includeTrace,
                limit = limit ?: 50,
            )
            .map { it.toDto() }
    }

    public fun incomingMessage(traceId: String): IncomingMessageAuditDetailDto {
        val audit = IncomingMessageAuditRepository.findByTraceId(traceId)
            ?: throw NoSuchElementException("入站审计记录不存在：$traceId")
        val outboundDeliveries = MessageDeliveryRepository
            .findRecentWithMessages(
                query = audit.message.traceId,
                limit = 200,
                includeInternalRecords = true,
            )
            .filter { it.message?.correlationId == audit.message.traceId }
            .map { it.delivery.toDto(message = it.message) }
        return IncomingMessageAuditDetailDto(
            message = audit.toDto(),
            processing = audit.processing.map { it.toDto() },
            outboundDeliveries = outboundDeliveries,
        )
    }

    public suspend fun forwardMessage(request: CreateMessageForwardRequest): MessageForwardResponse {
        val targets = request.targets.map { target ->
            TargetAddress.of(
                platformId = target.platformId,
                kind = parseEnum<TargetKind>(target.targetKind, "targetKind"),
                externalId = target.externalId,
                scopeId = target.scopeId,
                threadId = target.threadId,
                accountId = target.accountId,
            )
        }
        val text = request.text?.trim()?.takeIf { it.isNotBlank() }
        val batches = request.batches?.takeIf { it.isNotEmpty() }
        require((text != null) xor (batches != null)) { "text 和 batches 必须且只能提供一个" }

        val result = if (text != null) {
            outboundMessageService.enqueueText(
                source = "web-admin",
                targets = targets,
                text = text,
                renderVariant = RENDER_VARIANT_MANUAL_FORWARD,
            )
        } else {
            outboundMessageService.enqueueBatches(
                source = "web-admin",
                targets = targets,
                batches = batches.orEmpty(),
                renderVariant = RENDER_VARIANT_MANUAL_FORWARD,
            )
        }
        val newDeliveryIds = result.newDeliveries.mapTo(mutableSetOf()) { it.id }
        return MessageForwardResponse(
            messageId = result.message.id,
            targetCount = result.targetCount,
            newDeliveryCount = result.newDeliveryCount,
            existingDeliveryCount = result.existingDeliveryCount,
            deliveries = (result.newDeliveries + result.existingDeliveries)
                .sortedWith(compareBy<MessageDelivery> { it.target.platformId.value }
                    .thenBy { it.target.kind.name }
                    .thenBy { it.target.externalId })
                .map { delivery -> delivery.toForwardDto(newDelivery = delivery.id in newDeliveryIds) },
        )
    }

    public fun plugins(): List<PluginDto> {
        val catalogById = pluginCatalogService
            ?.cachedCatalog()
            ?.plugins
            ?.associateBy { it.id }
            .orEmpty()
        return pluginProvider()
            .sortedBy { it.descriptor.id }
            .map { it.toDto(catalogById[it.descriptor.id]) }
    }

    public suspend fun pluginCatalog(force: Boolean = false): PluginCatalogResponse {
        return withContext(Dispatchers.IO) {
            requirePluginCatalogService().catalog(force = force)
        }
    }

    public fun pluginAdminPages(): PluginAdminPagesResponse {
        return PluginAdminPagesResponse(
            pages = pluginAdminPageProvider().map { it.toDto() },
        )
    }

    public suspend fun installCatalogPlugin(id: String): PluginCatalogOperationResponse {
        return withContext(Dispatchers.IO) {
            requirePluginCatalogService().install(id)
        }
    }

    public suspend fun updateCatalogPlugin(id: String): PluginCatalogOperationResponse {
        return withContext(Dispatchers.IO) {
            requirePluginCatalogService().update(id)
        }
    }

    /**
     * 重新扫描插件目录并热加载其中尚未加载的插件。
     *
     * 与安装/重载不同，扫描是"尽力而为"：个别插件失败不影响其他插件，因此不抛异常，
     * 由前端根据 [PluginScanResponse.failedPlugins] 提示。
     */
    public fun scanPlugins(): PluginScanResponse {
        val result = pluginScanner()
        return PluginScanResponse(
            loadedPlugins = result.loadedPlugins.sorted(),
            failedPlugins = result.failedPlugins,
            skippedPlugins = result.skippedPlugins.sorted(),
            message = describePluginScan(result),
        )
    }

    private fun describePluginScan(result: PluginScanResult): String {
        val parts = mutableListOf<String>()
        if (result.loadedPlugins.isNotEmpty()) {
            parts += "已热加载 ${result.loadedPlugins.size} 个新插件：${result.loadedPlugins.sorted().joinToString("、")}"
        }
        if (result.skippedPlugins.isNotEmpty()) {
            parts += "跳过 ${result.skippedPlugins.size} 个已在运行的插件"
        }
        if (result.failedPlugins.isNotEmpty()) {
            parts += "失败 ${result.failedPlugins.size} 个：" +
                result.failedPlugins.entries.joinToString("；") { "${it.key}（${it.value}）" }
        }
        // 有失败但没成功时不能再说"未发现新插件"，否则前后矛盾
        if (parts.isEmpty()) parts += "未发现新插件"
        return parts.joinToString("；")
    }

    public fun reloadPlugin(id: String): PluginReloadResponse {
        val pluginId = id.trim()
        require(pluginId.isNotBlank()) { "插件 ID 不能为空" }
        pluginProvider().firstOrNull { it.descriptor.id == pluginId }
            ?: throw NoSuchElementException("未找到插件：$pluginId")

        val result = pluginReloader(pluginId)
        val response = result.toResponse()
        if (!result.success) throw PluginReloadFailedException(response)
        return response
    }

    public fun startPlugin(id: String): PluginLifecycleResponse {
        val pluginId = id.trim()
        require(pluginId.isNotBlank()) { "插件 ID 不能为空" }
        val before = pluginInfoOrThrow(pluginId)
        return when (before.state) {
            PluginState.ACTIVE -> PluginLifecycleResponse(
                changed = false,
                success = true,
                pluginId = pluginId,
                pluginState = before.state.name,
                message = "插件已在运行：$pluginId",
            )
            PluginState.FAILED -> throw IllegalStateException("失败插件需要重载后再启动：$pluginId")
            PluginState.LOADED -> {
                pluginStarter(pluginId)
                val after = pluginInfoOrThrow(pluginId)
                if (after.state != PluginState.ACTIVE) {
                    throw IllegalStateException(after.errorText() ?: "插件启动后状态异常：${after.state.name}")
                }
                PluginLifecycleResponse(
                    changed = true,
                    success = true,
                    pluginId = pluginId,
                    pluginState = after.state.name,
                    message = "插件已启动：$pluginId",
                )
            }
        }
    }

    public fun stopPlugin(id: String): PluginLifecycleResponse {
        val pluginId = id.trim()
        require(pluginId.isNotBlank()) { "插件 ID 不能为空" }
        val before = pluginInfoOrThrow(pluginId)
        return when (before.state) {
            PluginState.LOADED -> PluginLifecycleResponse(
                changed = false,
                success = true,
                pluginId = pluginId,
                pluginState = before.state.name,
                message = "插件已停止：$pluginId",
            )
            PluginState.FAILED -> throw IllegalStateException("失败插件无法执行停止操作：$pluginId")
            PluginState.ACTIVE -> {
                pluginStopper(pluginId)
                val after = pluginInfoOrThrow(pluginId)
                if (after.state == PluginState.FAILED) {
                    throw IllegalStateException(after.errorText() ?: "插件停止失败：$pluginId")
                }
                PluginLifecycleResponse(
                    changed = true,
                    success = true,
                    pluginId = pluginId,
                    pluginState = after.state.name,
                    message = "插件已停止：$pluginId",
                )
            }
        }
    }

    public suspend fun platformLogins(force: Boolean = false): List<PlatformLoginDto> = coroutineScope {
        val handles = publisherLoginProvider()
        val activeCacheKeys = handles
            .map { handle -> "${handle.info.descriptor.id}:${handle.instance.platformId.value}" }
            .toSet()
        loginStateCache.keys.removeIf { it !in activeCacheKeys }
        handles
            .map { handle ->
                async { handle.toPlatformLoginDto(force) }
            }
            .awaitAll()
            .sortedBy { it.platformId }
    }

    public suspend fun targetPlatformAccounts(): List<TargetPlatformAccountDto> = coroutineScope {
        messageSinkProvider()
            .map { handle -> async { handle.toTargetPlatformAccountDtos() } }
            .awaitAll()
            .flatten()
            .sortedWith(
                compareBy<TargetPlatformAccountDto> { it.platformId }
                    .thenBy { it.accountId }
                    .thenBy { it.transportId }
                    .thenBy { it.routeId },
            )
    }

    public fun commands(): List<CommandDto> {
        return commandRegistry.listCommands().map { spec ->
            CommandDto(
                path = spec.path,
                pathText = spec.path.joinToString(" "),
                aliases = spec.aliases,
                description = spec.description,
                usage = spec.usage,
                requiredRole = spec.requiredRole.name,
                category = spec.category,
            )
        }
    }

    private suspend fun PluginHandle<MessageSinkPlugin>.toTargetPlatformAccountDtos(): List<TargetPlatformAccountDto> {
        val routedSink = instance as? AccountRoutedMessageSinkPlugin ?: return emptyList()
        val pluginInfo = info
        val checkedAt = System.currentTimeMillis()
        val routes = if (pluginInfo.state == PluginState.ACTIVE) {
            runCatching {
                withTimeoutOrNull(LOGIN_STATE_TIMEOUT_MS) {
                    routedSink.listMessageSinkRoutes()
                }.orEmpty()
            }.getOrElse {
                logger.warn(it) { "目标平台账号状态读取失败：pluginId=${pluginInfo.descriptor.id}" }
                emptyList()
            }
        } else {
            emptyList()
        }
        return routes.map { route ->
            TargetPlatformAccountDto(
                platformId = route.targetPlatformId.value,
                transportId = route.transportId,
                transportName = route.transportName,
                pluginId = pluginInfo.descriptor.id,
                pluginName = pluginInfo.descriptor.name,
                pluginVersion = pluginInfo.descriptor.version,
                pluginState = pluginInfo.state.name,
                routeId = route.routeId,
                accountId = route.accountId,
                accountName = route.accountName,
                avatarUri = route.accountAvatar?.uri,
                enabled = route.enabled,
                state = route.state.name,
                checkedAtEpochMillis = checkedAt,
            )
        }
    }

    private suspend fun PluginHandle<PublisherLoginProvider>.toPlatformLoginDto(force: Boolean): PlatformLoginDto {
        val pluginInfo = this.info
        val plugin = this.instance
        val cacheKey = "${pluginInfo.descriptor.id}:${plugin.platformId.value}"
        val loginState = if (pluginInfo.state == PluginState.ACTIVE) {
            cachedLoginState(cacheKey, plugin, force)
        } else {
            CachedLoginState(
                result = PublisherLoginResult(
                    status = PublisherLoginStatus.FAILED,
                    message = "插件未运行：${pluginInfo.state.name}",
                ),
                checkedAtEpochMillis = System.currentTimeMillis(),
            )
        }
        return PlatformLoginDto(
            platformId = plugin.platformId.value,
            pluginId = pluginInfo.descriptor.id,
            pluginName = pluginInfo.descriptor.name,
            pluginVersion = pluginInfo.descriptor.version,
            pluginState = pluginInfo.state.name,
            supportedLoginMethods = plugin.supportedLoginMethods.map { it.name }.sorted(),
            status = loginState.result.status.name,
            message = loginState.result.message,
            checkedAtEpochMillis = loginState.checkedAtEpochMillis,
            actions = plugin.loginActions(pluginInfo.state),
            account = loginState.result.account?.toDto(),
        )
    }

    private suspend fun cachedLoginState(
        cacheKey: String,
        plugin: PublisherLoginProvider,
        force: Boolean,
    ): CachedLoginState {
        val now = System.currentTimeMillis()
        if (!force) {
            loginStateCache[cacheKey]
                ?.takeIf { now - it.checkedAtEpochMillis <= LOGIN_STATE_CACHE_TTL_MS }
                ?.let { return it }
        }

        val result = try {
            withTimeoutOrNull(LOGIN_STATE_TIMEOUT_MS) {
                plugin.checkLoginState()
            } ?: PublisherLoginResult(
                status = PublisherLoginStatus.FAILED,
                message = "登录状态检查超时",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PublisherLoginResult(
                status = PublisherLoginStatus.FAILED,
                message = e.message ?: "登录状态检查失败",
            )
        }
        val checked = CachedLoginState(result, System.currentTimeMillis())
        loginStateCache[cacheKey] = checked
        return checked
    }

    private fun PublisherLoginProvider.loginActions(pluginState: PluginState): List<PlatformLoginActionDto> {
        val active = pluginState == PluginState.ACTIVE
        val inactiveReason = if (active) null else "插件未运行：${pluginState.name}"
        fun action(
            key: String,
            label: String,
            description: String,
            available: Boolean,
            unavailableReason: String,
            sensitive: Boolean = false,
        ): PlatformLoginActionDto {
            val reason = inactiveReason ?: if (available) null else unavailableReason
            return PlatformLoginActionDto(
                key = key,
                label = label,
                description = description,
                enabled = active && available,
                reason = reason,
                sensitive = sensitive,
            )
        }

        return listOf(
            action(
                key = "QR_LOGIN",
                label = "扫码登录",
                description = "使用平台 App 扫码并确认登录。",
                available = PublisherLoginMethod.QR_CODE in supportedLoginMethods,
                unavailableReason = "当前平台不支持扫码登录",
                sensitive = true,
            ),
            action(
                key = "COOKIE_LOGIN",
                label = "Cookie 登录",
                description = "粘贴浏览器 Cookie 或插件支持的 Cookie JSON 进行登录。",
                available = PublisherLoginMethod.COOKIE in supportedLoginMethods,
                unavailableReason = "当前平台不支持 Cookie 登录",
                sensitive = true,
            ),
            action(
                key = "COOKIE_EXPORT",
                label = "导出 Cookie",
                description = "导出当前保存的浏览器 Cookie JSON。",
                available = supportsCookieExport,
                unavailableReason = "当前平台不支持 Cookie 导出",
                sensitive = true,
            ),
            action(
                key = "REFRESH_STATUS",
                label = "刷新",
                description = "重新检查当前账号登录状态。",
                available = true,
                unavailableReason = "",
            ),
        )
    }

    public fun publishers(): List<PublisherDto> {
        val subscriptions = SubscriptionRepository.findAll()
        val subscriptionCounts = subscriptions.groupingBy { it.publisherId }.eachCount()
        val liveSubscriptionCounts = subscriptions
            .filter { subscription ->
                subscription.state == EntityState.ACTIVE &&
                    subscription.policy.enabledEvents.any { event ->
                        event == SubscriptionEventKind.LIVE_STARTED || event == SubscriptionEventKind.LIVE_ENDED
                    }
            }
            .groupingBy { it.publisherId }
            .eachCount()
        val liveStatuses = PublisherLiveStatusRepository.findAll().groupBy { it.publisherId }
        val cursors = SourceCursorRepository.findAll().groupBy { it.publisherId }
        val drawThemes = PublisherDrawThemeRepository.findAll().associateBy { it.publisherId }
        val drawLayouts = PublisherDrawLayoutRepository.findAll().associateBy { it.publisherId }
        val drawSettings = configProvider().draw
        val publishers = PublisherRepository.findAll()
            .sortedWith(compareBy<Publisher> { it.platformId.value }.thenBy { it.externalId })
        val liveRecords = PublisherLiveRecordRepository.findRecentByPublisherIds(publishers.map { it.id }, limitPerPublisher = 10)
        return publishers.map { publisher ->
            publisher.toDto(
                subscriptionCount = subscriptionCounts[publisher.id]?.toLong() ?: 0,
                liveSubscriptionCount = liveSubscriptionCounts[publisher.id]?.toLong() ?: 0,
                liveStatuses = liveStatuses[publisher.id].orEmpty(),
                liveRecords = liveRecords[publisher.id].orEmpty(),
                cursors = cursors[publisher.id].orEmpty(),
                drawTheme = drawThemes[publisher.id],
                drawLayout = drawLayouts[publisher.id]?.layout,
                drawSettings = drawSettings,
            )
        }
    }

    public fun drawLayouts(): DrawLayoutsResponse {
        val draw = configProvider().draw
        val sortedPlatformLayouts = draw.platformLayouts.entries
            .map { (k, v) -> k.trim().lowercase() to v.trim() }
            .filter { (k, v) -> k.isNotBlank() && DrawLayoutRegistry.hasSuite(v) }
            .sortedBy { it.first }
            .associateTo(linkedMapOf()) { it }
        return DrawLayoutsResponse(
            currentLayout = draw.layout,
            platformLayouts = sortedPlatformLayouts,
            layouts = DrawLayoutRegistry.options().map { DrawLayoutOptionDto(id = it.value, name = it.label) },
        )
    }

    public fun publisherPlatforms(): List<PublisherPlatformDto> {
        return publisherLookupProvider()
            .map { handle ->
                val info = handle.info
                val plugin = handle.instance
                val descriptor = plugin.platformDescriptor
                val capabilities = descriptor.capabilities.map { it.name }.sorted()
                PublisherPlatformDto(
                    platformId = plugin.platformId.value,
                    pluginId = info.descriptor.id,
                    pluginName = info.descriptor.name,
                    pluginState = info.state.name,
                    capabilities = capabilities,
                    supportsLive = PlatformCapability.LIVE_SOURCE in descriptor.capabilities,
                )
            }
            .sortedWith(compareBy<PublisherPlatformDto> { it.platformId }.thenBy { it.pluginId })
    }

    public fun templateCatalog(): TemplateCatalogDto = templateCatalogService.describe(
        sinks = templateSinks(),
        formats = templateFormats(),
    )

    public fun templateSinks(): List<TemplateSinkDto> = messageSinkProvider()
        .map { TemplateSinkDto(it.instance.transportId, it.info.descriptor.name) }
        .distinctBy { it.id }
        .sortedBy { it.id }

    public fun templateFormats(): List<TemplateFormatDto> {
        data class Entry(var descriptor: MessageFormatDescriptor, val providers: MutableSet<String> = sortedSetOf())
        val sinks = messageSinkProvider()
        val sinkNames = sinks.associate { it.instance.transportId to it.info.descriptor.name }
        val sinkSupport = mutableMapOf<String, MutableSet<String>>()
        sinks.forEach { handle ->
            val provider = handle.instance as? MessageFormatProvider ?: return@forEach
            provider.supportedMessageFormatIds.forEach { id -> sinkSupport.getOrPut(id) { sortedSetOf() } += handle.instance.transportId }
        }
        val formats = linkedMapOf<String, Entry>()
        messageFormatProvider().forEach { handle ->
            handle.instance.providedMessageFormats.forEach { descriptor ->
                val entry = formats.getOrPut(descriptor.id) { Entry(descriptor) }
                val previous = entry.descriptor
                if (previous != descriptor) {
                    // 同名格式使用与模板引擎相同的首个语法，展示各出口均满足的能力。
                    val a = previous.buttonLimits
                    val b = descriptor.buttonLimits
                    entry.descriptor = previous.copy(
                        description = previous.description.ifBlank { descriptor.description },
                        placeholder = previous.placeholder.ifBlank { descriptor.placeholder },
                        snippets = previous.snippets.ifEmpty { descriptor.snippets },
                        supportsVideo = previous.supportsVideo && descriptor.supportsVideo,
                        automaticRichText = when {
                            previous.automaticRichText == false || descriptor.automaticRichText == false -> false
                            else -> previous.automaticRichText ?: descriptor.automaticRichText
                        },
                        buttonLimits = if (a == null || b == null) a ?: b else MessageButtonLimits(
                            maxButtons = minOf(a.maxButtons, b.maxButtons),
                            maxLabelCodePoints = minOf(a.maxLabelCodePoints, b.maxLabelCodePoints),
                            maxButtonsPerRow = minOf(a.maxButtonsPerRow, b.maxButtonsPerRow),
                        ),
                    )
                }
                entry.providers += handle.info.descriptor.id
            }
        }
        return formats.mapNotNull { (id, entry) ->
            val supported = sinkSupport[id].orEmpty().sorted()
            if (supported.isEmpty()) return@mapNotNull null
            TemplateFormatDto(
                id = id, label = entry.descriptor.label, description = entry.descriptor.description,
                placeholder = entry.descriptor.placeholder, previewMode = entry.descriptor.previewMode.name,
                allowMentionAll = entry.descriptor.allowMentionAll,
                buttonLimits = entry.descriptor.buttonLimits,
                syntax = entry.descriptor.syntax, supportsVideo = entry.descriptor.supportsVideo,
                automaticRichText = entry.descriptor.automaticRichText,
                snippets = entry.descriptor.snippets.map { TemplateFormatSnippetDto(it.label, it.snippet, it.description) },
                providerPluginIds = entry.providers.sorted(), supportedSinkIds = supported,
                supportedSinkNames = supported.map { sinkNames[it] ?: it },
            )
        }.sortedBy { it.id }
    }

    public suspend fun searchPublishers(platformId: String?, query: String?): List<PublisherCandidateDto> {
        val platform = platformId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("发布者平台不能为空")
        val searchText = query?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("发布者关键词不能为空")
        val handle = publisherLookupProvider()
            .firstOrNull { it.instance.platformId.value.equals(platform, ignoreCase = true) }
        val pluginInfo = handle?.info ?: fallbackPublisherPluginInfo(platform)

        cachedPublisherCandidate(PublisherKey.of(platform, PublisherKind.USER, searchText))?.let { cached ->
            return listOf(cached.toCandidateDto(pluginInfo))
        }
        val publisherKey = PublisherKey.of(platform, PublisherKind.USER, searchText)
        val exactPublisher = PublisherRepository.findByKey(publisherKey)
        if (exactPublisher != null && !exactPublisher.isPlaceholderPublisher()) {
            return listOf(exactPublisher.toInfo().toCandidateDto(pluginInfo))
        }
        if (searchText.toLongOrNull() == null) {
            localPublisherCandidates(platform, searchText)
                .takeIf { it.isNotEmpty() }
                ?.let { publishers ->
                    return publishers
                        .take(ADMIN_PUBLISHER_SEARCH_LIMIT)
                        .map { it.toInfo().toCandidateDto(pluginInfo) }
                }
        }
        cachedPublisherSearchCandidates(platform, searchText)?.let { cached ->
            return cached.map { it.toCandidateDto(pluginInfo) }
        }

        val plugin = handle?.instance ?: publisherLookupResolver(platform)
            ?: throw NoSuchElementException("未找到发布者查询插件：$platform")
        val publisherInfos = if (searchText.toLongOrNull() != null) {
            listOfNotNull(plugin.fetchPublisherInfo(searchText)?.normalized())
        } else {
            plugin.searchPublisherInfo(searchText, ADMIN_PUBLISHER_SEARCH_LIMIT)
                .map { it.normalized() }
        }
        val filteredPublisherInfos = publisherInfos
            .filter {
                it.platformId.value.equals(platform, ignoreCase = true) &&
                    it.kind == PublisherKind.USER &&
                    it.externalId.isNotBlank()
            }
            .distinctBy { it.key.stableValue() }
            .take(ADMIN_PUBLISHER_SEARCH_LIMIT)
        rememberPublisherCandidates(filteredPublisherInfos)
        rememberPublisherSearchCandidates(platform, searchText, filteredPublisherInfos)
        return filteredPublisherInfos.map { it.toCandidateDto(pluginInfo) }
    }

    public suspend fun createPublisher(request: CreatePublisherRequest): CreatePublisherResponse {
        val platform = request.platformId.trim().lowercase().also {
            require(it.isNotBlank()) { "发布者平台不能为空" }
        }
        val externalId = request.externalId.trim().also {
            require(it.isNotBlank()) { "发布者 ID 不能为空" }
        }
        val (publisherInfo, _) = fetchPublisherInfo(platform, externalId, useCache = false)
        val upsert = PublisherRepository.upsertInfo(publisherInfo.normalized())
        val publisher = upsert.value
        publisherThemeInitializer.initializeAfterPublisherUpsert(publisher)
        logger.info {
            "后台发布者已${upsert.operationLabel()}：publisherId=${publisher.id}，platform=$platform，externalId=$externalId"
        }
        val autoFollowOutcome = if (request.autoFollow) {
            tryEnsureFollowed(platform, externalId)
        } else {
            AutoFollowOutcome(followed = false)
        }
        return CreatePublisherResponse(
            publisher = (PublisherRepository.findById(publisher.id) ?: publisher).toDto(
                drawTheme = PublisherDrawThemeRepository.findByPublisherId(publisher.id),
                drawLayout = PublisherDrawLayoutRepository.findByPublisherId(publisher.id)?.layout,
                drawSettings = configProvider().draw,
            ),
            autoFollowed = autoFollowOutcome.followed,
            warnings = listOfNotNull(autoFollowOutcome.warning),
        )
    }

    public fun updatePublisher(id: Int, request: UpdatePublisherRequest): PublisherDto {
        val publisher = PublisherRepository.findById(id) ?: throw NoSuchElementException("未找到发布者：$id")
        val nextDrawLayout = if (request.clearDrawLayout) {
            null
        } else {
            parseDrawLayoutOrNull(request.drawLayout)
        }
        val shouldClearDrawLayout = request.clearDrawLayout || (request.drawLayout != null && nextDrawLayout == null)
        val nextColors = request.themeColors?.takeUnless { request.clearTheme || it.isBlank() }
            ?.let(DrawThemeFactory::parseThemeColors)
        val updated = publisher.copy(
            name = request.name?.trim()?.takeIf { it.isNotBlank() } ?: publisher.name,
            banner = request.headerUri?.trim()?.takeIf { it.isNotBlank() }?.let { MediaRef(uri = it, kind = MediaKind.COVER) }
                ?: if (request.headerUri != null) null else publisher.banner,
            state = request.state?.let { parseEnum<EntityState>(it, "state") } ?: publisher.state,
        )
        PublisherRepository.replace(updated)
        if (request.clearTheme) {
            publisherDrawThemeService.clearTheme(id)
        } else if (nextColors != null) {
            publisherDrawThemeService.setTheme(id, nextColors)
        }
        if (shouldClearDrawLayout) {
            PublisherDrawLayoutRepository.deleteByPublisherId(id)
        } else if (nextDrawLayout != null) {
            PublisherDrawLayoutRepository.upsert(id, nextDrawLayout)
        }
        val drawTheme = PublisherDrawThemeRepository.findByPublisherId(id)
        val drawLayout = PublisherDrawLayoutRepository.findByPublisherId(id)?.layout
        logger.info { "后台发布者已更新：publisherId=$id，platform=${updated.platformId.value}，state=${updated.state}" }
        return (PublisherRepository.findById(id) ?: updated).toDto(
            drawTheme = drawTheme, drawLayout = drawLayout, drawSettings = configProvider().draw,
        )
    }

    public suspend fun refreshPublisherProfile(id: Int): PublisherDto {
        val publisher = PublisherRepository.findById(id) ?: throw NoSuchElementException("未找到发布者：$id")
        val publisherInfo = fetchPublisherInfo(
            platform = publisher.platformId.value,
            externalId = publisher.externalId,
            useCache = false,
        ).first.normalized()
        val updated = publisher.copy(
            name = publisherInfo.name,
            avatarBadgeKey = publisherInfo.avatarBadgeKey,
            avatar = publisherInfo.avatar,
            banner = publisherInfo.banner,
            pendant = publisherInfo.pendant,
        )
        val previousDrawTheme = PublisherDrawThemeRepository.findByPublisherId(id)
        fun restorePreviousDrawTheme() {
            if (previousDrawTheme != null) {
                PublisherDrawThemeRepository.upsert(id, previousDrawTheme.palette)
            }
        }

        PublisherRepository.replace(updated)
        publisherDrawThemeService.clearTheme(id)
        try {
            publisherThemeInitializer.initializeAfterPublisherUpsert(updated)
        } catch (error: CancellationException) {
            restorePreviousDrawTheme()
            throw error
        } catch (error: Exception) {
            restorePreviousDrawTheme()
            throw error
        }
        var drawTheme = PublisherDrawThemeRepository.findByPublisherId(id)
        if (drawTheme == null && previousDrawTheme != null) {
            drawTheme = PublisherDrawThemeRepository.upsert(id, previousDrawTheme.palette)
            logger.warn {
                "后台发布者资料已刷新，但主题未重新生成，已恢复刷新前主题：publisherId=$id，platform=${updated.platformId.value}，externalId=${updated.externalId}"
            }
        }
        logger.info {
            "后台发布者资料已刷新：publisherId=$id，platform=${updated.platformId.value}，externalId=${updated.externalId}"
        }
        val drawLayout = PublisherDrawLayoutRepository.findByPublisherId(id)?.layout
        return (PublisherRepository.findById(id) ?: updated).toDto(
            drawTheme = drawTheme, drawLayout = drawLayout, drawSettings = configProvider().draw,
        )
    }

    public fun deletePublisher(id: Int): ActionResultResponse = deletePublisher(id, null)

    private fun deletePublisher(
        id: Int,
        deferredEvents: MutableMap<Int, SubscriptionChangedEvent>?,
    ): ActionResultResponse {
        val publisher = PublisherRepository.findById(id) ?: throw NoSuchElementException("未找到发布者：$id")
        val removedSubscriptions = SubscriptionRepository.findByPublisherIds(listOf(publisher.id))
            .count { subscription ->
                val mutation = SubscriptionRepository.unsubscribe(subscription.subscriberId, subscription.publisherId)
                if (deferredEvents == null) applySubscriptionMutation(mutation)
                else mutation.event?.let { deferredEvents.putIfAbsent(subscription.publisherId, it) }
                mutation.changed
            }
        SourceCursorRepository.deleteByPublisherId(publisher.id)
        PublisherLiveStatusRepository.deleteByPublisherId(publisher.id)
        PublisherLiveRecordRepository.deleteByPublisherId(publisher.id)
        PublisherDrawThemeRepository.deleteByPublisherId(publisher.id)
        PublisherDrawLayoutRepository.deleteByPublisherId(publisher.id)
        val removed = PublisherRepository.deleteById(publisher.id)
        if (removed) {
            logger.info {
                "后台发布者已删除：publisherId=${publisher.id}，platform=${publisher.platformId.value}，externalId=${publisher.externalId}，关联订阅=$removedSubscriptions"
            }
        }
        return ActionResultResponse(
            changed = removed,
            message = if (removed) {
                "发布者已删除：关联订阅=$removedSubscriptions"
            } else {
                "发布者未变化"
            },
        )
    }

    public suspend fun batchPublishers(request: BatchAdminActionRequest): BatchActionResponse {
        val ids = validatedBatchIds(request.ids, "发布者")
        val action = request.action.trim().uppercase()
        val targetState = if (action == "SET_STATE") {
            request.state?.let { parseEnum<EntityState>(it, "state") }
                ?: throw IllegalArgumentException("批量设置发布者状态时必须指定 state")
        } else null
        require(action in setOf("SET_STATE", "DELETE")) { "不支持的发布者批量操作：${request.action}" }
        if (action == "SET_STATE") {
            val changed = PublisherRepository.updateStates(ids, targetState!!)
            broadcastPublisherStateChanges(changed.map { it.id })
            return BatchActionResponse(
                requested = ids.size,
                succeeded = ids.size,
                message = "已${if (targetState == EntityState.ACTIVE) "启用" else "停用"} ${ids.size} 个发布者",
            )
        }
        val deferredEvents = linkedMapOf<Int, SubscriptionChangedEvent>()
        val result = runBatchAction(ids) { id -> deletePublisher(id, deferredEvents) }
        deferredEvents.values.forEach { eventBus.broadcast(it) }
        return result
    }

    public suspend fun batchSubscribers(request: BatchAdminActionRequest): BatchActionResponse {
        val ids = validatedBatchIds(request.ids, "消息目标")
        val action = request.action.trim().uppercase()
        val targetState = if (action == "SET_STATE") {
            request.state?.let(::parseSubscriberState)
                ?: throw IllegalArgumentException("批量设置消息目标状态时必须指定 state")
        } else null
        val mode = if (action == "SET_LINK_PARSE") {
            val requested = request.linkParseTriggerMode?.trim()?.uppercase()
                ?: throw IllegalArgumentException("批量设置链接解析时必须指定模式")
            require(requested in setOf("INHERIT", "DISABLED", "MENTION_ONLY", "ALWAYS")) {
                "无效的链接解析模式：$requested"
            }
            requested
        } else null
        require(action in setOf("SET_STATE", "SET_LINK_PARSE", "DELETE")) { "不支持的消息目标批量操作：${request.action}" }
        if (action == "DELETE") {
            val deferredEvents = linkedMapOf<Int, SubscriptionChangedEvent>()
            val result = runBatchAction(ids) { id -> deleteSubscriber(id, deferredEvents) }
            deferredEvents.values.forEach { eventBus.broadcast(it) }
            return result
        }
        if (action == "SET_STATE") {
            val changed = SubscriberRepository.updateStates(ids, targetState!!)
            val changedIds = changed.map { it.id }.toSet()
            val changedSubscriptions = SubscriptionRepository.findBySubscriberIds(changedIds)
            broadcastSubscriptionSnapshots(changedSubscriptions)
            return BatchActionResponse(
                requested = ids.size,
                succeeded = ids.size,
                message = "已更新 ${ids.size} 个消息目标的投递状态",
            )
        }
        return runBatchAction(ids) { id ->
            updateSubscriber(
                id,
                UpdateSubscriberRequest(
                    linkParseTriggerMode = mode,
                    clearLinkParseTrigger = mode == "INHERIT",
                ),
            )
        }
    }

    private fun broadcastPublisherStateChanges(publisherIds: List<Int>) {
        if (publisherIds.isEmpty()) return
        val changedIds = publisherIds.toSet()
        val publishers = PublisherRepository.findByIds(changedIds).associateBy { it.id }
        val subscriptions = SubscriptionRepository.findByPublisherIds(changedIds)
            .groupBy { it.publisherId }
        val subscribers = SubscriberRepository.findByIds(subscriptions.values.flatten().map { it.subscriberId }.distinct())
            .associateBy { it.id }
        publisherIds.distinct().forEach { publisherId ->
            val publisher = publishers[publisherId] ?: return@forEach
            val subscription = subscriptions[publisherId]?.firstOrNull() ?: return@forEach
            val subscriber = subscribers[subscription.subscriberId] ?: return@forEach
            broadcastSubscriptionUpdated(subscription, publisher, subscriber)
        }
    }

    private fun broadcastSubscriptionSnapshots(changedSubscriptions: List<Subscription>) {
        val changedByPublisher = changedSubscriptions.distinctBy { it.publisherId }
        if (changedByPublisher.isEmpty()) return
        val publisherIds = changedByPublisher.map { it.publisherId }.distinct()
        val publishers = PublisherRepository.findByIds(publisherIds)
            .associateBy { it.id }
        val subscribers = SubscriberRepository.findByIds(changedByPublisher.map { it.subscriberId }.distinct())
            .associateBy { it.id }
        changedByPublisher.forEach { subscription ->
            val publisher = publishers[subscription.publisherId] ?: return@forEach
            val subscriber = subscribers[subscription.subscriberId] ?: return@forEach
            broadcastSubscriptionUpdated(subscription, publisher, subscriber)
        }
    }

    private fun validatedBatchIds(requested: List<Int>, label: String): List<Int> {
        val ids = requested.distinct()
        require(ids.isNotEmpty()) { "请至少选择一条$label" }
        require(ids.size <= ADMIN_BATCH_ACTION_LIMIT) { "单次最多操作 $ADMIN_BATCH_ACTION_LIMIT 条$label" }
        return ids
    }

    private suspend fun runBatchAction(ids: List<Int>, action: suspend (Int) -> Any): BatchActionResponse {
        val failures = mutableListOf<BatchActionFailureDto>()
        var succeeded = 0
        for (id in ids) {
            try {
                action(id)
                succeeded += 1
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failures += BatchActionFailureDto(id, error.message ?: "操作失败")
            }
        }
        return BatchActionResponse(
            requested = ids.size,
            succeeded = succeeded,
            failures = failures,
            message = "已完成 $succeeded/${ids.size} 项${if (failures.isNotEmpty()) "，${failures.size} 项失败" else ""}",
        )
    }

    public fun subscribers(): List<SubscriberDto> {
        val subscriptions = SubscriptionRepository.findAll()
        val subscriptionCounts = subscriptions.groupingBy { it.subscriberId }.eachCount()
        val linkParseConfigs = LinkParseTargetConfigRepository.findAll().associateBy { it.address.stableValue() }
        val fallbackTriggerMode = configProvider().linkParsing.fallbackTriggerMode
        return SubscriberRepository.findAll()
            .sortedWith(compareBy<Subscriber> { it.platformId.value }.thenBy { it.kind.name }.thenBy { it.externalId })
            .map { subscriber ->
                val linkParseConfig = linkParseConfigs[subscriber.address.stableValue()]
                subscriber.toDto(
                    subscriptionCount = subscriptionCounts[subscriber.id]?.toLong() ?: 0,
                    linkParseTriggerMode = linkParseConfig?.triggerMode,
                    linkParsePlatformModes = linkParseConfig?.platformTriggerModes.orEmpty(),
                    fallbackTriggerMode = fallbackTriggerMode,
                )
            }
    }

    public fun linkParseResolvers(): List<LinkParseResolverDto> {
        return linkResolverProvider()
            .groupBy { normalizeLinkParseResolverPlatformId(it.instance.platformId.value) }
            .filterKeys { it.isNotBlank() }
            .map { (platformId, handles) ->
                val primary = handles.firstOrNull { it.info.state == PluginState.ACTIVE } ?: handles.first()
                LinkParseResolverDto(
                    platformId = platformId,
                    pluginId = handles.joinToString(",") { it.info.descriptor.id },
                    pluginName = handles.joinToString("、") { it.info.descriptor.name },
                    pluginState = primary.info.state.name,
                )
            }
            .sortedWith(compareBy<LinkParseResolverDto> { it.platformId }.thenBy { it.pluginId })
    }

    public fun subscriberTargetPlatforms(): List<SubscriberTargetPlatformDto> {
        return messageSinkProvider()
            .flatMap { handle ->
                val info = handle.info
                val sink = handle.instance
                sink.supportedTargetPlatforms.map { platformId ->
                    SinkPlatformEntry(
                        platformId = platformId.value,
                        pluginId = info.descriptor.id,
                        pluginName = info.descriptor.name,
                        pluginState = info.state.name,
                        transportId = sink.transportId,
                        supportedTypes = sink.supportedTargetKinds.map { it.name }.sorted(),
                    )
                }
            }
            .groupBy { it.platformId }
            .map { (platformId, entries) ->
                SubscriberTargetPlatformDto(
                    platformId = platformId,
                    pluginId = entries.joinToString(",") { it.pluginId },
                    pluginName = entries.joinToString("、") { it.pluginName },
                    pluginState = entries.map { it.pluginState }.distinct().joinToString(","),
                    supportedTypes = entries.flatMap { it.supportedTypes }.distinct().sorted(),
                    transportIds = entries.map { it.transportId }.distinct().sorted(),
                    transportCount = entries.map { it.transportId }.distinct().size,
                )
            }
            .sortedWith(compareBy<SubscriberTargetPlatformDto> { it.platformId }.thenBy { it.pluginId })
    }

    public suspend fun subscriberTargets(platformId: String?, type: String?): List<SubscriberTargetDto> {
        val normalizedPlatform = platformId?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        val targetType = type?.trim()?.takeIf { it.isNotBlank() }?.let { parseEnum<TargetKind>(it, "type") }
        val targets = mutableListOf<MessageTargetWithPlugin>()
        messageSinkProvider()
            .forEach { handle ->
                val info = handle.info
                val sink = handle.instance
                if (normalizedPlatform != null && sink.supportedTargetPlatforms.none {
                        it.value.equals(normalizedPlatform, ignoreCase = true)
                    }
                ) {
                    return@forEach
                }
                if (targetType != null && sink.supportedTargetKinds.isNotEmpty() && targetType !in sink.supportedTargetKinds) {
                    return@forEach
                }
                val listedTargets = sink.listMessageTargets(targetType)
                    .filter { target ->
                        (normalizedPlatform == null || target.address.platformId.value.equals(normalizedPlatform, ignoreCase = true)) &&
                            (targetType == null || target.address.kind == targetType)
                    }
                rememberMessageTargetCandidates(listedTargets)
                targets += listedTargets.map { target -> MessageTargetWithPlugin(target, info) }
            }
        return targets
            .groupBy { it.candidate.address.stableValue() }
            .values
            .map { group -> group.toSubscriberTargetDto() }
            .sortedWith(compareBy<SubscriberTargetDto> { it.platformId }.thenBy { it.targetKind }.thenBy { it.name }.thenBy { it.externalId })
    }

    public suspend fun createSubscriber(request: CreateSubscriberRequest): SubscriberDto {
        val platformId = request.platformId.trim().also {
            require(it.isNotBlank()) { "消息目标平台不能为空" }
        }
        val externalId = request.externalId.trim().also {
            require(it.isNotBlank()) { "消息目标 ID 不能为空" }
        }
        val address = TargetAddress.of(
            platformId = platformId,
            kind = parseEnum<TargetKind>(request.targetKind, "targetKind"),
            externalId = externalId,
            scopeId = request.scopeId,
            threadId = request.threadId,
            accountId = request.accountId,
        )
        val existed = SubscriberRepository.findByAddress(address)
        val targetProfile = cachedMessageTargetCandidate(address)
            ?: resolveSubscriberTarget(address)
        val name = request.name?.trim()?.takeIf { it.isNotBlank() }
            ?: targetProfile?.name?.trim()?.takeIf { it.isNotBlank() }
            ?: existed?.name
            ?: address.externalId
        val entityState = request.state?.let { parseSubscriberState(it) }
            ?: existed?.state
            ?: SubscriberState.ACTIVE
        val triggerMode = parseLinkParseTriggerModeOrNull(request.linkParseTriggerMode)
        val platformModes = request.linkParsePlatformModes?.let(::parseLinkParsePlatformModes)
        val upsert = SubscriberRepository.upsert(
            address = address,
            name = name,
            avatar = targetProfile?.avatar,
            state = entityState,
        )
        triggerMode?.let { mode ->
            LinkParseTargetConfigRepository.upsert(
                address = address,
                triggerMode = mode,
                updatedBy = "web-admin",
            )
        }
        if (platformModes != null && platformModes.isNotEmpty()) {
            LinkParseTargetConfigRepository.replacePlatformTriggerModes(
                address = address,
                platformTriggerModes = platformModes,
                updatedBy = "web-admin",
            )
        }
        val linkParseConfig = LinkParseTargetConfigRepository.findByAddress(address)
        logger.info {
            "后台消息目标已${upsert.operationLabel()}：subscriberId=${upsert.value.id}，target=${address.displayValue()}，state=${upsert.value.state}"
        }
        return upsert.value.toDto(
            linkParseTriggerMode = linkParseConfig?.triggerMode,
            linkParsePlatformModes = linkParseConfig?.platformTriggerModes.orEmpty(),
            fallbackTriggerMode = configProvider().linkParsing.fallbackTriggerMode,
        )
    }

    public fun updateSubscriber(id: Int, request: UpdateSubscriberRequest): SubscriberDto {
        val subscriber = SubscriberRepository.findById(id) ?: throw NoSuchElementException("未找到消息目标：$id")
        val nextState = request.state?.let { parseSubscriberState(it) } ?: subscriber.state
        val nextTriggerMode = if (request.clearLinkParseTrigger) {
            null
        } else {
            parseLinkParseTriggerModeOrNull(request.linkParseTriggerMode)
        }
        val shouldUpdatePlatformModes = request.clearLinkParsePlatformModes || request.linkParsePlatformModes != null
        val nextPlatformModes = if (request.clearLinkParsePlatformModes) {
            emptyMap()
        } else {
            request.linkParsePlatformModes?.let(::parseLinkParsePlatformModes)
        }
        val updated = subscriber.copy(
            name = request.name?.trim()?.takeIf { it.isNotBlank() } ?: subscriber.name,
            state = nextState,
        )
        SubscriberRepository.replace(updated)
        if (request.clearLinkParseTrigger) {
            LinkParseTargetConfigRepository.clearDefaultTriggerMode(updated.address)
        } else {
            nextTriggerMode?.let { mode ->
                LinkParseTargetConfigRepository.upsert(
                    address = updated.address,
                    triggerMode = mode,
                    updatedBy = "web-admin",
                )
            }
        }
        if (shouldUpdatePlatformModes) {
            LinkParseTargetConfigRepository.replacePlatformTriggerModes(
                address = updated.address,
                platformTriggerModes = nextPlatformModes.orEmpty(),
                updatedBy = "web-admin",
            )
        }
        val linkParseConfig = LinkParseTargetConfigRepository.findByAddress(updated.address)
        logger.info {
            "后台消息目标已更新：subscriberId=$id，target=${updated.address.displayValue()}，state=${updated.state}"
        }
        return (SubscriberRepository.findById(id) ?: updated).toDto(
            linkParseTriggerMode = linkParseConfig?.triggerMode,
            linkParsePlatformModes = linkParseConfig?.platformTriggerModes.orEmpty(),
            fallbackTriggerMode = configProvider().linkParsing.fallbackTriggerMode,
        )
    }

    public suspend fun refreshSubscriberProfile(id: Int): SubscriberDto {
        val subscriber = SubscriberRepository.findById(id) ?: throw NoSuchElementException("未找到消息目标：$id")
        val targetProfile = resolveSubscriberTarget(subscriber.address)
            ?: throw NoSuchElementException("未找到消息目标资料：${subscriber.address.displayValue()}")
        val updated = subscriber.copy(
            name = targetProfile.name.targetDisplayName(subscriber.address) ?: subscriber.name,
            avatar = targetProfile.avatar,
        )
        SubscriberRepository.replace(updated)
        val linkParseConfig = LinkParseTargetConfigRepository.findByAddress(updated.address)
        logger.info {
            "后台消息目标资料已刷新：subscriberId=$id，target=${updated.address.displayValue()}"
        }
        return updated.toDto(
            linkParseTriggerMode = linkParseConfig?.triggerMode,
            linkParsePlatformModes = linkParseConfig?.platformTriggerModes.orEmpty(),
            fallbackTriggerMode = configProvider().linkParsing.fallbackTriggerMode,
        )
    }

    public fun deleteSubscriber(id: Int): ActionResultResponse = deleteSubscriber(id, null)

    private fun deleteSubscriber(
        id: Int,
        deferredEvents: MutableMap<Int, SubscriptionChangedEvent>?,
    ): ActionResultResponse {
        val subscriber = SubscriberRepository.findById(id) ?: throw NoSuchElementException("未找到消息目标：$id")
        val removedSubscriptions = SubscriptionRepository.findBySubscriberIds(listOf(subscriber.id))
            .count { subscription ->
                val mutation = SubscriptionRepository.unsubscribe(subscription.subscriberId, subscription.publisherId)
                if (deferredEvents == null) applySubscriptionMutation(mutation)
                else mutation.event?.let { deferredEvents.putIfAbsent(subscription.publisherId, it) }
                mutation.changed
        }
        LinkParseTargetConfigRepository.deleteByAddress(subscriber.address)
        val removed = SubscriberRepository.deleteById(subscriber.id)
        if (removed) {
            logger.info {
                "后台消息目标已删除：subscriberId=${subscriber.id}，target=${subscriber.address.displayValue()}，关联订阅=$removedSubscriptions"
            }
        }
        return ActionResultResponse(
            changed = removed,
            message = if (removed) {
                "消息目标已删除：关联订阅=$removedSubscriptions"
            } else {
                "消息目标未变化"
            },
        )
    }

    public fun subscriptions(): List<SubscriptionDto> {
        val publishers = PublisherRepository.findAll().associateBy { it.id }
        val subscribers = SubscriberRepository.findAll().associateBy { it.id }
        val subscriptions = SubscriptionRepository.findAll()
        val rules = DynamicFilterRuleRepository.findBySubscriptionIds(subscriptions.map { it.id })
        return subscriptions
            .sortedBy { it.id }
            .map { it.toDto(publishers, subscribers, rules[it.id].orEmpty()) }
    }

    public fun exportSubscriptions(request: SubscriptionExportRequest): SubscriptionExportDocument {
        val allSubscriptions = SubscriptionRepository.findAll().sortedBy { it.id }
        val selectedSubscriptions = request.subscriptionIds
            ?.takeIf { it.isNotEmpty() }
            ?.let { requestedIds ->
                val byId = allSubscriptions.associateBy { it.id }
                val missing = requestedIds.distinct().filterNot { it in byId }
                require(missing.isEmpty()) { "订阅不存在：${missing.joinToString(", ")}" }
                requestedIds.distinct().map { byId.getValue(it) }
            }
            ?: allSubscriptions

        val publishers = PublisherRepository.findAll().associateBy { it.id }
        val subscribers = SubscriberRepository.findAll().associateBy { it.id }
        val rules = DynamicFilterRuleRepository.findBySubscriptionIds(selectedSubscriptions.map { it.id })
        val drawThemes = PublisherDrawThemeRepository.findAll().associateBy { it.publisherId }
        val drawLayouts = PublisherDrawLayoutRepository.findAll().associateBy { it.publisherId }
        return SubscriptionExportDocument(
            exportedAtEpochSeconds = System.currentTimeMillis() / 1_000,
            subscriptions = selectedSubscriptions.map { subscription ->
                val publisher = publishers[subscription.publisherId]
                    ?: throw NoSuchElementException("订阅缺少发布者：subscriptionId=${subscription.id}")
                val subscriber = subscribers[subscription.subscriberId]
                    ?: throw NoSuchElementException("订阅缺少消息目标：subscriptionId=${subscription.id}")
                val linkParseConfig = LinkParseTargetConfigRepository.findByAddress(subscriber.address)
                SubscriptionExportItem(
                    publisher = SubscriptionExportPublisher(
                        platformId = publisher.platformId.value,
                        kind = publisher.kind.name,
                        externalId = publisher.externalId,
                        name = publisher.name,
                        themeColors = drawThemes[publisher.id]?.palette?.backgroundColors?.joinToString(";"),
                        drawLayout = drawLayouts[publisher.id]?.layout,
                    ),
                    target = SubscriptionExportTarget(
                        platformId = subscriber.platformId.value,
                        targetKind = subscriber.kind.name,
                        externalId = subscriber.externalId,
                        scopeId = subscriber.address.scopeId,
                        threadId = subscriber.address.threadId,
                        accountId = subscriber.address.accountId,
                    ),
                    policy = subscription.policy,
                    filterRules = rules[subscription.id].orEmpty()
                        .sortedBy { it.id }
                        .map { SubscriptionExportFilterRule(action = it.action, condition = it.condition) },
                    linkParseTriggerMode = linkParseConfig?.triggerMode?.name,
                    linkParsePlatformModes = linkParseConfig?.platformTriggerModes?.mapValues { it.value.name }.orEmpty(),
                )
            },
        )
    }

    public suspend fun importSubscriptions(document: SubscriptionExportDocument): SubscriptionImportResponse {
        return importSubscriptions(document, skipAutoFollow = false)
    }

    public suspend fun importLegacyDynamicSubscriptions(request: LegacyDynamicSubscriptionImportRequest): SubscriptionImportResponse {
        val parseResult = parseLegacyDynamicSubscriptionYaml(request.content)
        val document = parseResult.document
            .copy(importOptions = request.importOptions)
        val response = importSubscriptions(document, skipAutoFollow = false, assumeBilibiliLiveSupport = true)
        return response.copy(warnings = (parseResult.warnings + response.warnings).distinct())
    }

    public suspend fun createSubscription(request: CreateSubscriptionRequest): CreateSubscriptionResponse {
        return createSubscriptionInternal(request, replacementFilterRules = null, skipAutoFollow = false)
    }

    private suspend fun importSubscriptions(
        document: SubscriptionExportDocument,
        skipAutoFollow: Boolean,
        assumeBilibiliLiveSupport: Boolean = false,
    ): SubscriptionImportResponse {
        require(document.schemaVersion == 2) { "订阅导入文件版本不支持：${document.schemaVersion}" }
        val options = document.importOptions ?: SubscriptionImportOptions()
        val fetchProfiles = options.fetchProfiles
        val autoFollowEnabled = options.autoFollowPublishers &&
            !skipAutoFollow &&
            configProvider().subscription.autoFollowPublisherOnSubscribe

        val warnings = mutableListOf<String>()
        val latestByRelation = linkedMapOf<String, IndexedValue<SubscriptionExportItem>>()
        var duplicateCount = 0
        document.subscriptions.forEachIndexed { index, item ->
            val key = item.relationKeyOrFallback()
            if (latestByRelation.containsKey(key)) {
                latestByRelation.remove(key)
                duplicateCount += 1
                warnings += "导入文件中存在重复订阅，已使用最后一条：$key"
            }
            latestByRelation[key] = IndexedValue(index, item)
        }
        val importContext = prepareSubscriptionImportContext(
            items = latestByRelation.values.map { it.value },
            fetchProfiles = fetchProfiles,
        )
        warnings += importContext.warnings

        var created = 0
        var updated = 0
        var failed = 0
        val items = mutableListOf<SubscriptionImportItemResult>()
        val autoFollowCandidates = linkedMapOf<String, LinkedHashSet<String>>()
        // 只合并本批新建发布者的成功记录，避免某个群的订阅覆盖其他群的设置。
        val newPublisherStyles = mutableMapOf<Int, MutableList<SubscriptionExportPublisher>>()
        for ((index, item) in latestByRelation.values) {
            val publisherKey = item.publisherKeyText()
            val targetKey = item.targetKeyText()
            try {
                val filterRules = item.filterRules
                validateSubscriptionImportItemBeforeMutation(item, filterRules, assumeBilibiliLiveSupport)
                val response = createSubscriptionInternal(
                    request = item.toCreateSubscriptionRequest(),
                    replacementFilterRules = filterRules,
                    skipAutoFollow = true,
                    importContext = importContext,
                    assumeBilibiliLiveSupport = assumeBilibiliLiveSupport,
                )
                val publisherId = response.subscription.publisherId
                if (response.publisherCreated) newPublisherStyles[publisherId] = mutableListOf()
                newPublisherStyles[publisherId]?.add(item.publisher)
                val status = if (response.subscriptionCreated) "CREATED" else "UPDATED"
                if (response.subscriptionCreated) created += 1 else updated += 1
                if (autoFollowEnabled && response.subscriptionCreated) {
                    response.subscription.publisher?.let { publisher ->
                        autoFollowCandidates
                            .getOrPut(publisher.platformId) { linkedSetOf() }
                            .add(publisher.externalId)
                    }
                }
                items += SubscriptionImportItemResult(
                    index = index,
                    status = status,
                    message = if (response.subscriptionCreated) "订阅已创建" else "订阅已更新",
                    publisherKey = publisherKey,
                    targetKey = targetKey,
                    filterRuleCount = filterRules.size,
                    subscription = response.subscription,
                    warnings = response.warnings,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += 1
                items += SubscriptionImportItemResult(
                    index = index,
                    status = "FAILED",
                    message = e.message ?: e.javaClass.name,
                    publisherKey = publisherKey,
                    targetKey = targetKey,
                    filterRuleCount = item.filterRules.size,
                )
            }
        }
        for ((id, styles) in newPublisherStyles) {
            restorePublisherStyle(id, styles, warnings)
        }
        val autoFollowWarnings = if (autoFollowEnabled) {
            ensureImportedPublishersFollowed(autoFollowCandidates)
        } else {
            emptyList()
        }
        warnings += autoFollowWarnings

        logger.info {
            "后台订阅导入完成：total=${document.subscriptions.size}，created=$created，updated=$updated，failed=$failed，duplicates=$duplicateCount"
        }
        return SubscriptionImportResponse(
            total = document.subscriptions.size,
            created = created,
            updated = updated,
            failed = failed,
            skipped = duplicateCount,
            duplicateCount = duplicateCount,
            items = items,
            warnings = warnings,
        )
    }

    private suspend fun restorePublisherStyle(
        id: Int,
        styles: List<SubscriptionExportPublisher>,
        warnings: MutableList<String>,
    ) {
        val publisher = PublisherRepository.findById(id) ?: return
        val key = publisher.key.stableValue()
        val layouts = styles.mapNotNull { parseDrawLayoutOrNull(it.drawLayout) }.distinct()
        val palettes = styles.mapNotNull { it.themeColors?.takeIf(String::isNotBlank) }
            .map { DrawThemeFactory.parseThemeColors(it.uppercase()) }.distinct()
        if (layouts.size > 1) warnings += "发布者 $key 的绘图布局冲突，已跟随来源平台或全局设置"
        if (palettes.size > 1) warnings += "发布者 $key 的主题色冲突，已使用默认取色规则"
        try {
            layouts.singleOrNull()?.let { PublisherDrawLayoutRepository.upsert(id, it) }
            val colors = palettes.singleOrNull()
            if (colors != null) {
                publisherDrawThemeService.setTheme(id, colors)
            } else {
                publisherThemeInitializer.initializeAfterFirstSubscription(publisher, previousSubscriptionCount = 0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            warnings += "发布者 $key 的绘图设置恢复失败：${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun validateSubscriptionImportItemBeforeMutation(
        item: SubscriptionExportItem,
        filterRules: List<SubscriptionExportFilterRule>,
        assumeBilibiliLiveSupport: Boolean = false,
    ) {
        filterRules.forEach { DynamicFilterRuleRepository.validateCondition(it.condition) }
        parseLinkParseTriggerModeOrNull(item.linkParseTriggerMode)
        parseLinkParsePlatformModes(item.linkParsePlatformModes)
        item.publisher.themeColors
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { DrawThemeFactory.parseThemeColors(it) }
        parseDrawLayoutOrNull(item.publisher.drawLayout)

        val publisherKey = item.importPublisherKey()
        val targetAddress = item.importTargetAddress()
        val existingPublisher = PublisherRepository.findByKey(publisherKey)
        val existingSubscriber = SubscriberRepository.findByAddress(targetAddress)
        val existingSubscription = if (existingPublisher != null && existingSubscriber != null) {
            SubscriptionRepository.findBySubscriberAndPublisher(
                subscriberId = existingSubscriber.id,
                publisherId = existingPublisher.id,
            )
        } else {
            null
        }
        requireSubscriptionPolicyAllowed(
            subscriber = existingSubscriber ?: Subscriber(
                id = 0,
                address = targetAddress,
                name = targetAddress.externalId,
                state = SubscriberState.ACTIVE,
                createTime = 0,
                createUser = 0,
            ),
            publisher = existingPublisher ?: Publisher(
                id = 0,
                key = publisherKey,
                name = publisherKey.externalId,
                avatar = MediaRef("import://placeholder", MediaKind.AVATAR),
                createTime = 0,
                createUser = 0,
            ),
            policy = item.policy,
            liveSupport = publisherPlatformLiveSupport(publisherKey.platformId.value, assumeBilibiliLiveSupport),
            previousPolicy = existingSubscription?.policy,
        )
    }

    private suspend fun createSubscriptionInternal(
        request: CreateSubscriptionRequest,
        replacementFilterRules: List<SubscriptionExportFilterRule>?,
        skipAutoFollow: Boolean,
        importContext: SubscriptionImportContext? = null,
        assumeBilibiliLiveSupport: Boolean = false,
    ): CreateSubscriptionResponse {
        val triggerMode = parseLinkParseTriggerModeOrNull(request.subscriberLinkParseTriggerMode)
        val platformModes = request.subscriberLinkParsePlatformModes?.let(::parseLinkParsePlatformModes)
        val initialColors = request.publisherThemeColors?.takeIf(String::isNotBlank)
            ?.let(DrawThemeFactory::parseThemeColors)
        val warnings = mutableListOf<String>()
        val publisherUpsert = if (request.publisherId != null) {
            val publisher = PublisherRepository.findById(request.publisherId)
                ?: throw NoSuchElementException("发布者不存在：publisherId=${request.publisherId}")
            UpsertResult(publisher, created = false, updated = false)
        } else {
            val publisherLookupMode = parsePublisherLookupMode(request.publisherLookupMode)
            val platform = request.publisherPlatform?.trim()?.lowercase().orEmpty()
            val publisherKind = request.publisherKind
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { parseEnum<PublisherKind>(it, "publisherKind") }
                ?: PublisherKind.USER
            val externalId = request.publisherExternalId?.trim().orEmpty()
            require(platform.isNotBlank()) { "发布者平台不能为空" }
            require(externalId.isNotBlank()) { "发布者外部 ID 不能为空" }
            val publisherKey = PublisherKey.of(
                platformId = platform,
                kind = publisherKind,
                externalId = externalId,
            )
            val legacyPublisherInfo = legacyPublisherInfo(publisherKey, request.publisherName)
            val existedPublisher = PublisherRepository.findByKey(publisherKey)
            if (existedPublisher != null) {
                val cachedPublisherInfo = importContext?.publisherProfile(publisherKey)
                    ?: cachedPublisherCandidate(publisherKey)
                if (cachedPublisherInfo != null) {
                    PublisherRepository.upsertInfo(cachedPublisherInfo)
                } else if (
                    publisherLookupMode == PUBLISHER_LOOKUP_MODE_VERIFY &&
                    existedPublisher.isPlaceholderPublisher() &&
                    importContext == null
                ) {
                    val publisherInfo = fetchPublisherInfo(platform, externalId, useCache = false)
                        .first
                        .normalized()
                        .copy(key = publisherKey)
                    PublisherRepository.upsertInfo(publisherInfo)
                } else if (legacyPublisherInfo != null && existedPublisher.isPlaceholderPublisher()) {
                    PublisherRepository.upsertInfo(legacyPublisherInfo)
                } else {
                    UpsertResult(existedPublisher, created = false, updated = false)
                }
            } else {
                val cachedPublisherInfo = cachedPublisherCandidate(publisherKey)
                val publisherInfo = when {
                    importContext?.publisherProfile(publisherKey) != null -> {
                        importContext.publisherProfile(publisherKey)!!
                    }
                    cachedPublisherInfo != null -> cachedPublisherInfo
                    publisherLookupMode == PUBLISHER_LOOKUP_MODE_PLACEHOLDER -> {
                        warnings += "未查询平台资料，已使用发布者 ID 创建占位发布者：$platform:$externalId"
                        legacyPublisherInfo ?: placeholderPublisherInfo(publisherKey)
                    }
                    importContext != null -> {
                        val reason = if (importContext.fetchProfiles) "批量资料未返回" else "导入已关闭资料拉取"
                        warnings += "$reason，已使用发布者 ID 创建占位发布者：$platform:$externalId"
                        legacyPublisherInfo ?: placeholderPublisherInfo(publisherKey)
                    }
                    else -> {
                        fetchPublisherInfo(platform, externalId).first.normalized().copy(key = publisherKey)
                    }
                }
                PublisherRepository.upsertInfo(publisherInfo)
            }
        }
        val subscriberUpsert = if (request.subscriberId != null) {
            val subscriber = SubscriberRepository.findById(request.subscriberId)
                ?: throw NoSuchElementException("消息目标不存在：subscriberId=${request.subscriberId}")
            UpsertResult(subscriber, created = false, updated = false)
        } else {
            val subscriberPlatform = request.subscriberPlatform?.trim()?.lowercase().orEmpty().also {
                require(it.isNotBlank()) { "消息目标平台不能为空" }
            }
            val subscriberExternalId = request.subscriberTargetId?.trim().orEmpty().also {
                require(it.isNotBlank()) { "消息目标 ID 不能为空" }
            }
            val subscriberAddress = TargetAddress.of(
                platformId = subscriberPlatform,
                kind = parseEnum<TargetKind>(request.targetKind.orEmpty(), "targetKind"),
                externalId = subscriberExternalId,
                scopeId = request.subscriberScopeId,
                threadId = request.subscriberThreadId,
                accountId = request.subscriberAccountId,
            )
            val existedSubscriber = SubscriberRepository.findByAddress(subscriberAddress)
            if (existedSubscriber != null) {
                SubscriberRepository.upsert(
                    address = subscriberAddress,
                    name = existedSubscriber.name,
                    avatar = existedSubscriber.avatar,
                )
            } else {
                val cachedTargetProfile = cachedMessageTargetCandidate(subscriberAddress)
                val targetProfile = when {
                    importContext?.targetProfile(subscriberAddress) != null -> importContext.targetProfile(subscriberAddress)
                    cachedTargetProfile != null -> cachedTargetProfile
                    importContext == null -> resolveSubscriberTarget(subscriberAddress)
                    else -> null
                }
                SubscriberRepository.upsert(
                    address = subscriberAddress,
                    name = targetProfile?.name?.trim()?.takeIf { it.isNotBlank() }
                        ?: subscriberAddress.externalId,
                    avatar = targetProfile?.avatar,
                )
            }
        }
        triggerMode?.let { mode ->
            LinkParseTargetConfigRepository.upsert(
                address = subscriberUpsert.value.address,
                triggerMode = mode,
                updatedBy = "web-admin",
            )
        }
        platformModes?.forEach { (platformId, mode) ->
            LinkParseTargetConfigRepository.upsertPlatformTriggerMode(
                address = subscriberUpsert.value.address,
                resolverPlatformId = platformId,
                triggerMode = mode,
                updatedBy = "web-admin",
            )
        }
        val publisherPlatform = publisherUpsert.value.key.platformId.value
        val publisherExternalId = publisherUpsert.value.key.externalId
        val existingSubscription = SubscriptionRepository.findBySubscriberAndPublisher(
            subscriberId = subscriberUpsert.value.id,
            publisherId = publisherUpsert.value.id,
        )
        requireSubscriptionPolicyAllowed(
            subscriber = subscriberUpsert.value,
            publisher = publisherUpsert.value,
            policy = request.policy,
            liveSupport = publisherPlatformLiveSupport(publisherPlatform, assumeBilibiliLiveSupport),
            previousPolicy = existingSubscription?.policy,
        )
        replacementFilterRules?.forEach { DynamicFilterRuleRepository.validateCondition(it.condition) }
        val previousSubscriptionCount = SubscriptionRepository.countByPublisherId(publisherUpsert.value.id)
        val subscriptionResult = SubscriptionRepository.subscribe(
            subscriberId = subscriberUpsert.value.id,
            publisherId = publisherUpsert.value.id,
            policy = request.policy,
        )
        applySubscriptionMutation(subscriptionResult)
        if (!subscriptionResult.changed) {
            val existing = SubscriptionRepository.findBySubscriberAndPublisher(
                subscriberId = subscriberUpsert.value.id,
                publisherId = publisherUpsert.value.id,
            ) ?: throw IllegalStateException("订阅未找到")
            val updated = SubscriptionRepository.updatePolicy(existing.id, request.policy)
            broadcastSubscriptionUpdated(updated, publisherUpsert.value, subscriberUpsert.value)
        }
        val subscription = SubscriptionRepository.findBySubscriberAndPublisher(
            subscriberId = subscriberUpsert.value.id,
            publisherId = publisherUpsert.value.id,
        ) ?: throw IllegalStateException("订阅创建失败")

        if (replacementFilterRules != null) {
            DynamicFilterRuleRepository.clearBySubscriptionId(subscription.id)
            replacementFilterRules.forEach { rule ->
                DynamicFilterRuleRepository.addRule(
                    subscriptionId = subscription.id,
                    condition = rule.condition,
                    action = rule.action,
                )
            }
        }
        if (subscriptionResult.changed && importContext == null) {
            if (publisherUpsert.created && initialColors != null) {
                publisherDrawThemeService.setTheme(publisherUpsert.value.id, initialColors)
            }
            publisherThemeInitializer.initializeAfterFirstSubscription(
                publisher = publisherUpsert.value,
                previousSubscriptionCount = previousSubscriptionCount,
            )
        }
        val autoFollowOutcome = if (
            subscriptionResult.changed &&
            !skipAutoFollow &&
            configProvider().subscription.autoFollowPublisherOnSubscribe
        ) {
            tryEnsureFollowed(publisherPlatform, publisherExternalId)
        } else {
            AutoFollowOutcome(followed = false)
        }
        val autoFollowed = autoFollowOutcome.followed
        val filterRules = DynamicFilterRuleRepository.findBySubscriptionId(subscription.id)
        logger.info {
            "后台订阅已${if (subscriptionResult.changed) "创建" else "更新"}：subscriptionId=${subscription.id}，publisherId=${publisherUpsert.value.id}，subscriberId=${subscriberUpsert.value.id}，autoFollowed=$autoFollowed"
        }
        return CreateSubscriptionResponse(
            subscription = subscription.toDto(
                mapOf(publisherUpsert.value.id to publisherUpsert.value),
                mapOf(subscriberUpsert.value.id to subscriberUpsert.value),
                filterRules,
            ),
            publisherCreated = publisherUpsert.created,
            publisherUpdated = publisherUpsert.updated,
            subscriberCreated = subscriberUpsert.created,
            subscriberUpdated = subscriberUpsert.updated,
            subscriptionCreated = subscriptionResult.changed,
            autoFollowed = autoFollowed,
            warnings = warnings + listOfNotNull(autoFollowOutcome.warning),
        )
    }

    public fun updateSubscription(id: Int, request: UpdateSubscriptionRequest): SubscriptionDto {
        val subscription = SubscriptionRepository.findById(id) ?: throw NoSuchElementException("未找到订阅：$id")
        val subscriber = SubscriberRepository.findById(subscription.subscriberId)
            ?: throw NoSuchElementException("未找到消息目标：${subscription.subscriberId}")
        val publisher = PublisherRepository.findById(subscription.publisherId)
            ?: throw NoSuchElementException("未找到发布者：${subscription.publisherId}")
        val policy = request.policy ?: subscription.policy
        requireSubscriptionPolicyAllowed(
            subscriber = subscriber,
            publisher = publisher,
            policy = policy,
            liveSupport = publisherPlatformLiveSupport(publisher.platformId.value),
            previousPolicy = subscription.policy,
        )
        val targetState = request.state?.let { parseEnum<EntityState>(it, "state") }
        val updated = SubscriptionRepository.update(subscription.id, policy, targetState)
        broadcastSubscriptionUpdated(updated, publisher, subscriber)
        logger.info {
            "后台订阅规则已更新：subscriptionId=${updated.id}，publisherId=${updated.publisherId}，subscriberId=${updated.subscriberId}"
        }
        return updated.toDto(
            publishers = mapOf(publisher.id to publisher),
            subscribers = mapOf(subscriber.id to subscriber),
            filterRules = DynamicFilterRuleRepository.findBySubscriptionId(updated.id),
        )
    }

    public suspend fun deleteSubscription(id: Int): ActionResultResponse {
        val subscription = SubscriptionRepository.findById(id)
            ?: throw NoSuchElementException("未找到订阅：$id")
        val publisher = PublisherRepository.findById(subscription.publisherId)
        val removed = applySubscriptionMutation(
            SubscriptionRepository.unsubscribe(subscription.subscriberId, subscription.publisherId),
        )
        if (removed && publisher != null && configProvider().subscription.unfollowWhenNoSubscribers) {
            if (SubscriptionRepository.countByPublisherId(publisher.id) == 0L) {
                publisherFollowResolver(publisher.platformId.value)?.unfollowPublisher(publisher.externalId)
            }
        }
        if (removed) {
            logger.info {
                "后台订阅已删除：subscriptionId=$id，publisherId=${subscription.publisherId}，subscriberId=${subscription.subscriberId}"
            }
        }
        return ActionResultResponse(removed, if (removed) "订阅已删除" else "订阅未变化")
    }

    public suspend fun batchSubscriptions(request: BatchSubscriptionRequest): BatchActionResponse {
        val ids = request.subscriptionIds.distinct()
        require(ids.isNotEmpty()) { "请至少选择一条订阅" }
        require(ids.size <= ADMIN_BATCH_ACTION_LIMIT) { "单次最多操作 $ADMIN_BATCH_ACTION_LIMIT 条订阅" }
        val subscriptionsById = SubscriptionRepository.findByIds(ids).associateBy { it.id }
        val missing = ids.filterNot(subscriptionsById::containsKey)
        require(missing.isEmpty()) { "部分订阅已不存在，请刷新列表后重试：${missing.joinToString(", ")}" }
        return when (request.action.trim().uppercase()) {
            "SET_STATE" -> {
                val targetState = request.state?.let { parseEnum<EntityState>(it, "state") }
                    ?: throw IllegalArgumentException("批量设置订阅状态时必须指定 state")
                val (changed, _) = SubscriptionRepository.updateStatesAndRead(ids, targetState)
                broadcastSubscriptionSnapshots(changed)
                BatchActionResponse(
                    requested = ids.size,
                    succeeded = ids.size,
                    message = "已${if (targetState == EntityState.ACTIVE) "启用" else "停用"} ${ids.size} 条订阅关系",
                )
            }

            "DELETE" -> {
                val warnings = mutableListOf<String>()
                val changedByPublisher = linkedMapOf<Int, SubscriptionChangedEvent>()
                val deletedSubscriptions = SubscriptionRepository.deleteByIds(ids)
                val publishers = PublisherRepository.findByIds(deletedSubscriptions.map { it.publisherId }.distinct())
                    .associateBy { it.id }
                val subscribers = SubscriberRepository.findByIds(deletedSubscriptions.map { it.subscriberId }.distinct())
                    .associateBy { it.id }
                deletedSubscriptions.forEach { subscription ->
                    val publisher = publishers[subscription.publisherId] ?: return@forEach
                    val subscriber = subscribers[subscription.subscriberId] ?: return@forEach
                    changedByPublisher.putIfAbsent(
                        subscription.publisherId,
                        SubscriptionChangedEvent(
                            changeType = SubscriptionChangeType.UNSUBSCRIBED,
                            subscription = subscription,
                            publisher = publisher,
                            subscriber = subscriber,
                            changedAtEpochSeconds = nowInstant().epochSeconds,
                        ),
                    )
                }
                changedByPublisher.values.forEach { eventBus.broadcast(it) }
                if (configProvider().subscription.unfollowWhenNoSubscribers) {
                    changedByPublisher.keys.forEach { publisherId ->
                        val publisher = PublisherRepository.findById(publisherId) ?: return@forEach
                        if (SubscriptionRepository.countByPublisherId(publisherId) != 0L) return@forEach
                        try {
                            val plugin = publisherFollowResolver(publisher.platformId.value) ?: return@forEach
                            val result = plugin.unfollowPublisher(publisher.externalId)
                            if (result.status == FollowActionStatus.FAILED || result.status == FollowActionStatus.UNSUPPORTED) {
                                warnings += "${publisher.name} 的订阅已删除，但自动取消关注未完成：${result.message ?: result.status.name}"
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            warnings += "${publisher.name} 的订阅已删除，但自动取消关注失败：${error.message ?: "请求失败"}"
                        }
                    }
                }
                BatchActionResponse(
                    requested = ids.size,
                    succeeded = deletedSubscriptions.size,
                    warnings = warnings,
                    message = "已删除 ${deletedSubscriptions.size}/${ids.size} 条订阅关系",
                )
            }

            else -> throw IllegalArgumentException("不支持的批量订阅操作：${request.action}")
        }
    }

    public fun filterRules(subscriptionId: Int?): List<DynamicFilterRuleDto> {
        val rules = if (subscriptionId == null) {
            DynamicFilterRuleRepository.findAll()
        } else {
            require(SubscriptionRepository.findById(subscriptionId) != null) {
                "未找到订阅：$subscriptionId"
            }
            DynamicFilterRuleRepository.findBySubscriptionId(subscriptionId)
        }
        return rules.sortedBy { it.id }.map { it.toDto() }
    }

    public fun createFilterRule(subscriptionId: Int, request: CreateFilterRuleRequest): DynamicFilterRuleDto {
        val result = DynamicFilterRuleRepository.addRule(
            subscriptionId = subscriptionId,
            condition = request.condition,
            action = request.action,
        )
        logger.info {
            "后台过滤规则已${if (result.created) "创建" else "确认"}：ruleId=${result.value.id}，subscriptionId=$subscriptionId"
        }
        return result.value.toDto()
    }

    public fun deleteFilterRule(id: Int): ActionResultResponse {
        val removed = DynamicFilterRuleRepository.removeById(id)
        if (!removed) throw NoSuchElementException("未找到过滤规则：$id")
        logger.info { "后台过滤规则已删除：ruleId=$id" }
        return ActionResultResponse(true, "过滤规则已删除")
    }

    public fun clearFilterRules(subscriptionId: Int): ActionResultResponse {
        require(SubscriptionRepository.findById(subscriptionId) != null) {
            "未找到订阅：$subscriptionId"
        }
        val removed = DynamicFilterRuleRepository.clearBySubscriptionId(subscriptionId)
        if (removed > 0) {
            logger.info { "后台过滤规则已清空：subscriptionId=$subscriptionId，数量=$removed" }
        }
        return ActionResultResponse(removed > 0, "过滤规则已清空：数量=$removed")
    }

    public fun configs(): List<ConfigSummaryDto> {
        return buildList {
            add(
                ConfigSummaryDto(
                    id = MainDynamicConfig.CONFIG_ID,
                    name = "主配置",
                    description = "主项目配置",
                    sourcePath = configService.resolvePath(MainDynamicConfig.CONFIG_ID).toString(),
                )
            )
            addAll(
                configurablePlugins().map { (info, plugin) ->
                    ConfigSummaryDto(
                        id = plugin.configId,
                        name = plugin.configName,
                        description = plugin.configDescription,
                        pluginId = info.descriptor.id,
                        pluginName = info.descriptor.name,
                        pluginState = info.state.name,
                        sourcePath = configService.resolvePath(plugin.configId).toString(),
                    )
                }
            )
        }.sortedWith(compareBy<ConfigSummaryDto> {
            if (it.id == MainDynamicConfig.CONFIG_ID) 0 else 1
        }.thenBy { it.name })
    }

    public fun config(id: String): ConfigDetailDto {
        if (id == MainDynamicConfig.CONFIG_ID) return mainConfigDetail()
        val (info, plugin) = configurablePlugins().firstOrNull { (_, plugin) -> plugin.configId == id }
            ?: throw NoSuchElementException("未找到配置：$id")
        val current = plugin.currentConfig()
        return ConfigDetailDto(
            id = plugin.configId,
            name = plugin.configName,
            description = plugin.configDescription,
            pluginId = info.descriptor.id,
            pluginName = info.descriptor.name,
            pluginState = info.state.name,
            sourcePath = configService.resolvePath(plugin.configId).toString(),
            schema = plugin.configFormSpec,
            values = AdminConfigJson.valuesFor(current, plugin.configFormSpec, maskSecrets = true),
            secretStates = AdminConfigJson.secretStates(current, plugin.configFormSpec),
        )
    }

    public fun configSecret(id: String, path: String): ConfigSecretValueResponse {
        if (id == MainDynamicConfig.CONFIG_ID) {
            return secretValue(path, configProvider(), MainConfigForms.formSpec)
        }
        val (_, plugin) = configurablePlugins().firstOrNull { (_, plugin) -> plugin.configId == id }
            ?: throw NoSuchElementException("未找到配置：$id")
        return secretValue(path, plugin.currentConfig(), plugin.configFormSpec)
    }

    public fun updateConfig(id: String, request: UpdateConfigRequest): UpdateConfigResponse {
        if (id == MainDynamicConfig.CONFIG_ID) return updateMainConfig(request)
        val (info, plugin) = configurablePlugins().firstOrNull { (_, plugin) -> plugin.configId == id }
            ?: throw NoSuchElementException("未找到配置：$id")
        return updatePluginConfig(info, plugin, request)
    }

    private fun secretValue(path: String, current: Any, spec: ConfigFormSpec): ConfigSecretValueResponse {
        val field = spec.fields.firstOrNull { it.path == path }
            ?: throw NoSuchElementException("未找到配置项：$path")
        require(field.secret) { "配置项不是密钥字段：$path" }
        return ConfigSecretValueResponse(
            path = path,
            value = AdminConfigJson.valuesFor(current, spec, maskSecrets = false)[path] ?: JsonNull,
        )
    }

    private fun mainConfigDetail(): ConfigDetailDto {
        val current = configProvider()
        return ConfigDetailDto(
            id = MainDynamicConfig.CONFIG_ID,
            name = "主配置",
            description = "主项目配置",
            sourcePath = configService.resolvePath(MainDynamicConfig.CONFIG_ID).toString(),
            schema = MainConfigForms.formSpec,
            values = AdminConfigJson.valuesFor(current, MainConfigForms.formSpec, maskSecrets = true),
            secretStates = AdminConfigJson.secretStates(current, MainConfigForms.formSpec),
        )
    }

    private fun updateMainConfig(request: UpdateConfigRequest): UpdateConfigResponse {
        val current = configProvider()
        val next = AdminConfigJson.decode(
            values = request.values,
            current = current,
            spec = MainConfigForms.formSpec,
            clazz = MainDynamicConfig::class,
        )
        val result = mainConfigUpdater(next)
        val saved = configProvider()
        if (result.changed) {
            logger.info {
                "后台配置已保存：configId=${MainDynamicConfig.CONFIG_ID}，restartRequired=${result.restartRequired}，restartTargets=${result.restartTargets.ifEmpty { listOf("-") }}"
            }
        }
        return UpdateConfigResponse(
            changed = result.changed,
            restartRequired = result.restartRequired,
            restartTargets = result.restartTargets,
            message = result.message,
            pluginId = null,
            values = AdminConfigJson.valuesFor(saved, MainConfigForms.formSpec, maskSecrets = true),
            secretStates = AdminConfigJson.secretStates(saved, MainConfigForms.formSpec),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun updatePluginConfig(
        info: PluginInfo,
        plugin: ConfigurablePlugin<*>,
        request: UpdateConfigRequest,
    ): UpdateConfigResponse {
        return updatePluginConfigTyped(info, plugin as ConfigurablePlugin<Any>, request)
    }

    private fun <T : Any> updatePluginConfigTyped(
        info: PluginInfo,
        plugin: ConfigurablePlugin<T>,
        request: UpdateConfigRequest,
    ): UpdateConfigResponse {
        val current = plugin.currentConfig()
        val next = AdminConfigJson.decode(
            values = request.values,
            current = current,
            spec = plugin.configFormSpec,
            clazz = plugin.configClass,
        )
        val changed = current != next
        val result = if (changed) {
            try {
                configService.save(plugin.configId, next)
                plugin.applyConfig(next)
            } catch (e: Exception) {
                runCatching { configService.save(plugin.configId, current) }
                runCatching { plugin.applyConfig(current) }
                throw e
            }
        } else {
            ConfigApplyResult(changed = false, message = "${plugin.configName}配置未变化")
        }
        val saved = if (changed) next else current
        if (result.changed) {
            logger.info {
                "后台配置已保存：configId=${plugin.configId}，pluginId=${info.descriptor.id}，restartRequired=${result.restartRequired}，restartTargets=${result.restartTargets.ifEmpty { listOf("-") }}"
            }
        }
        return UpdateConfigResponse(
            changed = result.changed,
            restartRequired = result.restartRequired,
            restartTargets = result.restartTargets,
            message = result.message,
            pluginId = info.descriptor.id,
            values = AdminConfigJson.valuesFor(saved, plugin.configFormSpec, maskSecrets = true),
            secretStates = AdminConfigJson.secretStates(saved, plugin.configFormSpec),
        )
    }

    private fun configurablePlugins(): List<Pair<PluginInfo, ConfigurablePlugin<*>>> {
        return configurablePluginProvider()
            .map { it.info to it.instance }
            .sortedBy { (_, plugin) -> plugin.configId }
    }

    private fun pluginInfoOrThrow(pluginId: String): PluginInfo {
        return pluginProvider().firstOrNull { it.descriptor.id == pluginId }
            ?: throw NoSuchElementException("未找到插件：$pluginId")
    }

    private fun requirePluginCatalogService(): PluginCatalogService {
        return pluginCatalogService ?: throw IllegalStateException("插件目录功能未配置")
    }

    private fun applySubscriptionMutation(result: SubscriptionMutationResult): Boolean {
        result.event?.let { eventBus.broadcast(it) }
        return result.changed
    }

    private fun broadcastSubscriptionUpdated(
        subscription: Subscription,
        publisher: Publisher,
        subscriber: Subscriber,
    ) {
        eventBus.broadcast(
            SubscriptionChangedEvent(
                changeType = SubscriptionChangeType.UPDATED,
                subscription = subscription,
                publisher = publisher,
                subscriber = subscriber,
                changedAtEpochSeconds = subscription.updatedAtEpochSeconds,
            )
        )
    }

    private suspend fun tryEnsureFollowed(
        platform: String,
        externalId: String,
    ): AutoFollowOutcome {
        val plugin = publisherFollowResolver(platform)
            ?: return AutoFollowOutcome(
                followed = false,
                warning = "未找到发布者关注插件，已跳过自动关注：$platform",
            )
        return try {
            ensureFollowed(plugin, platform, externalId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AutoFollowOutcome(
                followed = false,
                warning = "关注发布者失败，已跳过自动关注：$platform:$externalId，原因=${error.message ?: error.javaClass.name}",
            )
        }
    }

    private suspend fun ensureImportedPublishersFollowed(
        candidatesByPlatform: Map<String, Set<String>>,
    ): List<String> {
        if (candidatesByPlatform.isEmpty()) return emptyList()
        val warnings = mutableListOf<String>()
        candidatesByPlatform.forEach { (platform, externalIds) ->
            val ids = externalIds
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
            if (ids.isEmpty()) return@forEach
            val plugin = publisherFollowResolver(platform)
            if (plugin == null) {
                warnings += "未找到发布者关注插件，已跳过导入自动关注：$platform，数量=${ids.size}"
                return@forEach
            }
            val results = runCatching { plugin.followPublishers(ids) }
                .getOrElse { error ->
                    warnings += "导入自动关注失败：$platform，数量=${ids.size}，原因=${error.message ?: error.javaClass.name}"
                    return@forEach
                }
            val failed = results.filterValues { it.status == FollowActionStatus.FAILED }
            val unsupported = results.filterValues { it.status == FollowActionStatus.UNSUPPORTED }
            if (failed.isNotEmpty()) {
                warnings += "导入自动关注部分失败：$platform，数量=${failed.size}，示例=${failed.keys.take(3).joinToString(", ")}"
            }
            if (unsupported.isNotEmpty()) {
                warnings += "平台不支持关注操作，已跳过导入自动关注：$platform，数量=${unsupported.size}"
            }
            val missing = ids.filterNot { it in results }
            if (missing.isNotEmpty()) {
                warnings += "导入自动关注结果缺失：$platform，数量=${missing.size}，示例=${missing.take(3).joinToString(", ")}"
            }
        }
        return warnings
    }

    private suspend fun ensureFollowed(
        plugin: PublisherFollowPlugin,
        platform: String,
        externalId: String,
    ): AutoFollowOutcome {
        val result = plugin.followPublisher(externalId)
        return when (result.status) {
            FollowActionStatus.DONE -> AutoFollowOutcome(followed = true)
            FollowActionStatus.NOOP -> AutoFollowOutcome(followed = false)
            FollowActionStatus.FAILED -> AutoFollowOutcome(
                followed = false,
                warning = result.message ?: "关注发布者失败，已跳过自动关注：$platform",
            )
            FollowActionStatus.UNSUPPORTED -> AutoFollowOutcome(
                followed = false,
                warning = "平台不支持关注操作，已跳过自动关注：$platform",
            )
        }
    }

    private suspend fun fetchPublisherInfo(
        platform: String,
        externalId: String,
        useCache: Boolean = true,
    ): Pair<PublisherInfo, PluginInfo> {
        val handle = publisherLookupProvider()
            .firstOrNull { it.instance.platformId.value.equals(platform, ignoreCase = true) }
        val pluginInfo = handle?.info ?: fallbackPublisherPluginInfo(platform)
        val cached = cachedPublisherCandidate(PublisherKey.of(platform, PublisherKind.USER, externalId))
        if (useCache && cached != null) {
            return cached to pluginInfo
        }
        val plugin = handle?.instance ?: publisherLookupResolver(platform)
            ?: throw NoSuchElementException("未找到发布者查询插件：$platform")
        val publisherInfo = plugin.fetchPublisherInfo(externalId)?.normalized()
            ?: cached
            ?: throw NoSuchElementException("未找到发布者：$platform:$externalId")
        rememberPublisherCandidate(publisherInfo)
        return publisherInfo to pluginInfo
    }

    private fun rememberPublisherCandidate(publisherInfo: PublisherInfo) {
        rememberPublisherCandidates(listOf(publisherInfo))
    }

    private fun rememberPublisherCandidates(publisherInfos: Collection<PublisherInfo>) {
        if (publisherInfos.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(publisherCandidateCacheLock) {
            prunePublisherCandidateCacheLocked()
            publisherInfos.forEach { publisherInfo ->
                val key = publisherInfo.key.stableValue()
                publisherCandidateCache.remove(key)
                publisherCandidateCache[key] = CachedPublisherCandidate(
                    publisherInfo = publisherInfo,
                    cachedAtEpochMillis = now,
                )
            }
            trimPublisherCandidateCacheLocked()
        }
    }

    private fun localPublisherCandidates(platform: String, searchText: String): List<Publisher> {
        val needle = searchText.lowercase()
        return PublisherRepository.findAll()
            .asSequence()
            .filter { it.platformId.value.equals(platform, ignoreCase = true) }
            .filter { it.kind == PublisherKind.USER }
            .filterNot { it.isPlaceholderPublisher() }
            .filter {
                it.externalId.equals(searchText, ignoreCase = true) ||
                    it.name.equals(searchText, ignoreCase = true) ||
                    it.externalId.lowercase().contains(needle) ||
                    it.name.lowercase().contains(needle)
            }
            .sortedWith(
                compareByDescending<Publisher> { it.externalId.equals(searchText, ignoreCase = true) }
                    .thenByDescending { it.name.equals(searchText, ignoreCase = true) }
                    .thenBy { it.name.length }
                    .thenBy { it.name }
                    .thenBy { it.externalId }
            )
            .toList()
    }

    private fun rememberPublisherSearchCandidates(
        platform: String,
        searchText: String,
        publisherInfos: List<PublisherInfo>,
    ) {
        val key = publisherSearchCacheKey(platform, searchText)
        val now = System.currentTimeMillis()
        synchronized(publisherSearchCacheLock) {
            prunePublisherSearchCacheLocked(now)
            publisherSearchCache.remove(key)
            publisherSearchCache[key] = CachedPublisherSearchCandidates(
                publisherInfos = publisherInfos,
                cachedAtEpochMillis = now,
            )
            trimPublisherSearchCacheLocked()
        }
    }

    private fun cachedPublisherSearchCandidates(platform: String, searchText: String): List<PublisherInfo>? {
        val key = publisherSearchCacheKey(platform, searchText)
        return synchronized(publisherSearchCacheLock) {
            val cached = publisherSearchCache[key] ?: return@synchronized null
            if (cached.isExpired()) {
                publisherSearchCache.remove(key)
                return@synchronized null
            }
            cached.publisherInfos
        }
    }

    private fun publisherSearchCacheKey(platform: String, searchText: String): String {
        return "${platform.lowercase()}\u001F${searchText.lowercase()}"
    }

    private fun cachedPublisherCandidate(key: PublisherKey): PublisherInfo? {
        val cacheKey = key.stableValue()
        return synchronized(publisherCandidateCacheLock) {
            val cached = publisherCandidateCache[cacheKey] ?: return@synchronized null
            if (cached.isExpired()) {
                publisherCandidateCache.remove(cacheKey)
                return@synchronized null
            }
            cached.publisherInfo.normalized().copy(key = key)
        }
    }

    private fun prunePublisherSearchCacheLocked(now: Long = System.currentTimeMillis()) {
        publisherSearchCache.entries.removeIf { (_, value) ->
            now - value.cachedAtEpochMillis > ADMIN_CANDIDATE_CACHE_TTL_MS
        }
    }

    private fun trimPublisherSearchCacheLocked() {
        while (publisherSearchCache.size > ADMIN_PUBLISHER_SEARCH_CACHE_MAX_SIZE) {
            val oldestKey = publisherSearchCache.keys.firstOrNull() ?: return
            publisherSearchCache.remove(oldestKey)
        }
    }

    private fun prunePublisherCandidateCacheLocked() {
        val now = System.currentTimeMillis()
        publisherCandidateCache.entries.removeIf { (_, value) ->
            now - value.cachedAtEpochMillis > ADMIN_CANDIDATE_CACHE_TTL_MS
        }
    }

    private fun trimPublisherCandidateCacheLocked() {
        while (publisherCandidateCache.size > ADMIN_PUBLISHER_CANDIDATE_CACHE_MAX_SIZE) {
            val oldestKey = publisherCandidateCache.keys.firstOrNull() ?: return
            publisherCandidateCache.remove(oldestKey)
        }
    }

    private fun fallbackPublisherPluginInfo(platform: String): PluginInfo {
        return PluginInfo(
            descriptor = PluginDescriptor(
                id = platform,
                name = platform,
                version = "",
                mainClass = "",
            ),
            capabilities = setOf(PluginCapability.PUBLISHER_LOOKUP),
            state = PluginState.ACTIVE,
            sourceJarPath = "",
        )
    }

    private suspend fun resolveSubscriberTarget(address: TargetAddress): MessageTargetCandidate? {
        for (handle in messageSinkProvider()) {
            val sink = handle.instance
            if (!sink.supportsTarget(address)) continue
            val candidate = sink.resolveMessageTarget(address) ?: continue
            if (candidate.address.stableValue() == address.stableValue()) {
                rememberMessageTargetCandidate(candidate)
                return candidate
            }
        }
        return null
    }

    private fun rememberMessageTargetCandidate(candidate: MessageTargetCandidate) {
        rememberMessageTargetCandidates(listOf(candidate))
    }

    private fun rememberMessageTargetCandidates(candidates: Collection<MessageTargetCandidate>) {
        if (candidates.isEmpty()) return
        val now = System.currentTimeMillis()
        synchronized(subscriberTargetCandidateCacheLock) {
            pruneMessageTargetCandidateCacheLocked(now)
            candidates.forEach { candidate ->
                val key = candidate.address.stableValue()
                subscriberTargetCandidateCache.remove(key)
                subscriberTargetCandidateCache[key] = CachedMessageTargetCandidate(
                    candidate = candidate,
                    cachedAtEpochMillis = now,
                )
            }
            trimMessageTargetCandidateCacheLocked()
        }
    }

    private fun cachedMessageTargetCandidate(address: TargetAddress): MessageTargetCandidate? {
        val cacheKey = address.stableValue()
        return synchronized(subscriberTargetCandidateCacheLock) {
            val cached = subscriberTargetCandidateCache[cacheKey] ?: return@synchronized null
            if (cached.isExpired()) {
                subscriberTargetCandidateCache.remove(cacheKey)
                return@synchronized null
            }
            cached.candidate
        }
    }

    private suspend fun prepareSubscriptionImportContext(
        items: List<SubscriptionExportItem>,
        fetchProfiles: Boolean,
    ): SubscriptionImportContext {
        if (!fetchProfiles || items.isEmpty()) {
            return SubscriptionImportContext(
                fetchProfiles = false,
                publisherProfiles = emptyMap(),
                targetProfiles = emptyMap(),
                warnings = emptyList(),
            )
        }

        val warnings = mutableListOf<String>()
        val publisherKeys = items.mapNotNull { item ->
            item.importPublisherKeyOrNull()
        }
            .filter { it.kind == PublisherKind.USER }
            .filter { cachedPublisherCandidate(it) == null }
            .distinctBy { it.stableValue() }
        val targetAddresses = items.mapNotNull { item ->
            item.importTargetAddressOrNull()
        }
            .filter { cachedMessageTargetCandidate(it) == null }
            .distinctBy { it.stableValue() }

        val publisherInfos = coroutineScope {
            publisherKeys
                .groupBy { it.platformId.value }
                .entries
                .map { (platformId, keys) ->
                    async {
                        runImportPrefetchCatching(
                            warning = "发布者资料预取失败，已跳过批量查询：platform=$platformId",
                            defaultValue = emptyMap<PublisherKey, PublisherInfo?>(),
                        ) {
                            val plugin = publisherLookupResolver(platformId)
                            val infoById = fetchPublisherInfos(platformId, keys.map { it.externalId }, plugin)
                            keys.associateWith { key ->
                                infoById[key.externalId]?.normalized()?.copy(key = key)
                            }
                        }
                    }
                }
                .awaitAll()
        }.fold(emptyMap<PublisherKey, PublisherInfo>()) { acc, result ->
            warnings += result.warnings
            acc + result.value.filterValues { it != null }.mapValues { it.value!! }
        }
        rememberPublisherCandidates(publisherInfos.values)

        val targetSinkHandles = if (targetAddresses.isEmpty()) {
            emptyList()
        } else {
            runImportPrefetchCatching(
                warning = "消息出口列表获取失败，已跳过目标资料预取",
                defaultValue = emptyList<PluginHandle<MessageSinkPlugin>>(),
            ) {
                messageSinkProvider()
            }.also { result ->
                warnings += result.warnings
            }.value
        }
        val targetInfos = coroutineScope {
            targetAddresses
                .groupBy { it.platformId.value }
                .entries
                .map { (platformId, addresses) ->
                    async {
                        val kinds = addresses.map { it.kind }.distinct()
                        val listedTargets = mutableListOf<MessageTargetCandidate>()
                        val targetWarnings = mutableListOf<String>()
                        targetSinkHandles
                            .asSequence()
                            .filter { handle ->
                                handle.instance.supportedTargetPlatforms.any { it.value.equals(platformId, ignoreCase = true) }
                            }
                            .forEach { handle ->
                                val sink = handle.instance
                                val result = runImportPrefetchCatching(
                                    warning = "消息目标资料预取失败，已跳过目标列表：platform=$platformId，plugin=${handle.info.descriptor.id}",
                                    defaultValue = emptyList<MessageTargetCandidate>(),
                                ) {
                                    val supportedKinds = if (sink.supportedTargetKinds.isEmpty()) {
                                        kinds
                                    } else {
                                        kinds.filter { kind -> kind in sink.supportedTargetKinds }
                                    }
                                    if (kinds.isEmpty()) {
                                        sink.listMessageTargets(null)
                                    } else if (supportedKinds.isEmpty()) {
                                        emptyList()
                                    } else {
                                        supportedKinds.flatMap { kind -> sink.listMessageTargets(kind) }
                                    }
                                }
                                targetWarnings += result.warnings
                                listedTargets += result.value.filter { candidate ->
                                    candidate.address.platformId.value.equals(platformId, ignoreCase = true)
                                }
                            }
                        val distinctTargets = listedTargets.distinctBy { it.address.stableValue() }
                        SubscriptionImportPrefetchResult(
                            value = addresses.associateWith { address ->
                                distinctTargets.firstOrNull { it.address.stableValue() == address.stableValue() }
                            },
                            warnings = targetWarnings,
                        )
                    }
                }
                .awaitAll()
        }.fold(emptyMap<TargetAddress, MessageTargetCandidate>()) { acc, result ->
            warnings += result.warnings
            acc + result.value.filterValues { it != null }.mapValues { it.value!! }
        }
        rememberMessageTargetCandidates(targetInfos.values)

        return SubscriptionImportContext(
            fetchProfiles = true,
            publisherProfiles = publisherInfos,
            targetProfiles = targetInfos,
            warnings = warnings.distinct(),
        )
    }

    private suspend fun fetchPublisherInfos(
        platform: String,
        externalIds: Collection<String>,
        plugin: PublisherLookupPlugin?,
    ): Map<String, PublisherInfo> {
        val ids = externalIds
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        if (ids.isEmpty()) return emptyMap()
        val lookupPlugin = plugin ?: publisherLookupResolver(platform)
            ?: return emptyMap()
        val batchPlugin = lookupPlugin as? PublisherBatchLookupPlugin ?: return emptyMap()
        return batchPlugin.fetchPublisherInfos(ids)
    }

    private fun pruneMessageTargetCandidateCacheLocked(now: Long = System.currentTimeMillis()) {
        subscriberTargetCandidateCache.entries.removeIf { (_, value) ->
            now - value.cachedAtEpochMillis > ADMIN_CANDIDATE_CACHE_TTL_MS
        }
    }

    private fun trimMessageTargetCandidateCacheLocked() {
        while (subscriberTargetCandidateCache.size > ADMIN_TARGET_CANDIDATE_CACHE_MAX_SIZE) {
            val oldestKey = subscriberTargetCandidateCache.keys.firstOrNull() ?: return
            subscriberTargetCandidateCache.remove(oldestKey)
        }
    }

    private fun publisherPlatformLiveSupport(platformId: String, assumeBilibiliLiveSupport: Boolean = false): Boolean? {
        if (assumeBilibiliLiveSupport && platformId.equals("bilibili", ignoreCase = true)) return true
        val normalized = PlatformId.of(platformId)
        val providerPlugin = publisherLookupProvider()
            .firstOrNull { it.instance.platformId == normalized }
            ?.instance
        val plugin = providerPlugin ?: publisherLookupResolver(platformId)
            ?.takeIf { it.platformId == normalized }
            ?: return null
        return plugin.platformDescriptor.capabilities.contains(PlatformCapability.LIVE_SOURCE)
    }

    private fun currentTaskDtos(): List<TaskDto> {
        return buildList {
            mainTaskScheduler?.snapshots().orEmpty().forEach { snapshot ->
                add(snapshot.toTaskDto(TASK_OWNER_MAIN, TASK_OWNER_MAIN_ID, "主项目"))
            }
            pluginTaskProvider().forEach { pluginTask ->
                add(
                    pluginTask.task.toTaskDto(
                        ownerType = TASK_OWNER_PLUGIN,
                        ownerId = pluginTask.pluginId,
                        ownerName = pluginTask.pluginName,
                        pluginVersion = pluginTask.pluginVersion,
                        pluginState = pluginTask.pluginState.name,
                    )
                )
            }
        }.sortedWith(
            compareBy<TaskDto> { it.ownerType }
                .thenBy { it.ownerId }
                .thenBy { it.id }
        )
    }

    private suspend fun operateTask(
        ownerType: String,
        ownerId: String,
        taskId: String,
        operationLabel: String,
        operation: suspend (normalizedType: String, normalizedOwnerId: String, normalizedTaskId: String) -> Boolean,
    ): TaskOperationResponse {
        val before = taskDtoOrThrow(ownerType, ownerId, taskId)
        val changed = operation(before.ownerType, before.ownerId, before.id)
        val after = taskDtoOrNull(before.ownerType, before.ownerId, before.id) ?: before
        val taskName = before.name.ifBlank { before.id }
        val message = if (changed) {
            "任务已${operationLabel}：${before.ownerName} / $taskName"
        } else {
            "任务状态未变化：${before.ownerName} / $taskName"
        }
        return TaskOperationResponse(
            changed = changed,
            ownerType = before.ownerType,
            ownerId = before.ownerId,
            taskId = before.id,
            status = after.status,
            message = message,
        )
    }

    private fun taskDtoOrThrow(ownerType: String, ownerId: String, taskId: String): TaskDto {
        return taskDtoOrNull(ownerType, ownerId, taskId)
            ?: throw NoSuchElementException("未找到任务：${normalizeTaskOwnerType(ownerType)}:${ownerId.trim()}:${taskId.trim()}")
    }

    private fun taskDtoOrNull(ownerType: String, ownerId: String, taskId: String): TaskDto? {
        val normalizedType = normalizeTaskOwnerType(ownerType)
        val normalizedOwnerId = normalizeTaskOwnerId(normalizedType, ownerId)
        val normalizedTaskId = taskId.trim()
        require(normalizedTaskId.isNotBlank()) { "任务 ID 不能为空" }
        return when (normalizedType) {
            TASK_OWNER_MAIN -> mainTaskScheduler
                ?.snapshot(normalizedTaskId)
                ?.toTaskDto(TASK_OWNER_MAIN, TASK_OWNER_MAIN_ID, "主项目")
            TASK_OWNER_PLUGIN -> pluginTaskResolver(normalizedOwnerId, normalizedTaskId)
                ?.let { pluginTask ->
                    pluginTask.task.toTaskDto(
                        ownerType = TASK_OWNER_PLUGIN,
                        ownerId = pluginTask.pluginId,
                        ownerName = pluginTask.pluginName,
                        pluginVersion = pluginTask.pluginVersion,
                        pluginState = pluginTask.pluginState.name,
                    )
                }
            else -> null
        }
    }
}

public class PluginReloadFailedException(
    public val response: PluginReloadResponse,
) : IllegalStateException(response.error ?: response.message)

private fun TaskSnapshot.toTaskDto(
    ownerType: String,
    ownerId: String,
    ownerName: String,
    pluginVersion: String? = null,
    pluginState: String? = null,
): TaskDto {
    val schedule = schedule
    val scheduleType = schedule.typeText()
    val statusName = status.name
    return TaskDto(
        key = listOf(ownerType, ownerId, id).joinToString(":"),
        ownerType = ownerType,
        ownerId = ownerId,
        ownerName = ownerName,
        pluginVersion = pluginVersion,
        pluginState = pluginState,
        id = id,
        name = name.ifBlank { id },
        description = description,
        status = statusName,
        scheduleType = scheduleType,
        scheduleText = schedule.describe(),
        runImmediately = (schedule as? TaskSchedule.FixedDelay)?.runImmediately,
        retryBackoffMillis = retryBackoffMillis,
        nextRunAtMillis = nextRunAtMillis,
        lastRunAtMillis = lastRunAtMillis,
        lastSuccessAtMillis = lastSuccessAtMillis,
        runCount = runCount,
        lastErrorSummary = lastErrorSummary,
        canStart = status != TaskStatus.RUNNING,
        canStop = status == TaskStatus.RUNNING,
        canRestart = true,
    )
}

private fun TaskSchedule?.typeText(): String {
    return when (this) {
        null -> "UNKNOWN"
        TaskSchedule.Once -> "ONCE"
        is TaskSchedule.FixedDelay -> "FIXED_DELAY"
        is TaskSchedule.Cron -> "CRON"
    }
}

private fun TaskSchedule?.describe(): String {
    return when (this) {
        null -> "未知调度"
        TaskSchedule.Once -> "一次性任务"
        is TaskSchedule.FixedDelay -> {
            val suffix = if (runImmediately) "启动后立即执行" else "启动后先等待"
            "固定间隔 ${formatDurationMillis(delay.inWholeMilliseconds)}，$suffix"
        }
        is TaskSchedule.Cron -> "Cron $expression，时区 ${zone.id}"
    }
}

private fun normalizeTaskOwnerType(value: String): String {
    return when (value.trim().uppercase()) {
        TASK_OWNER_MAIN -> TASK_OWNER_MAIN
        TASK_OWNER_PLUGIN -> TASK_OWNER_PLUGIN
        else -> throw IllegalArgumentException("任务来源类型无效：$value")
    }
}

private fun normalizeTaskOwnerId(ownerType: String, ownerId: String): String {
    val normalized = ownerId.trim()
    return when (ownerType) {
        TASK_OWNER_MAIN -> TASK_OWNER_MAIN_ID
        TASK_OWNER_PLUGIN -> {
            require(normalized.isNotBlank()) { "插件 ID 不能为空" }
            normalized
        }
        else -> normalized
    }
}

private fun formatDurationMillis(value: Long): String {
    val millis = value.coerceAtLeast(0)
    if (millis < 1_000) return "${millis}ms"
    val seconds = millis / 1_000.0
    if (seconds < 60) return "${trimDecimal(seconds)} 秒"
    val minutes = seconds / 60.0
    if (minutes < 60) return "${trimDecimal(minutes)} 分钟"
    val hours = minutes / 60.0
    return "${trimDecimal(hours)} 小时"
}

private fun trimDecimal(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        String.format(java.util.Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}

private fun PluginInfo.toDto(catalog: PluginCatalogEntryDto? = null): PluginDto = PluginDto(
    id = descriptor.id,
    name = descriptor.name,
    version = descriptor.version,
    capabilities = capabilities.map { it.name }.sorted(),
    state = state.name,
    error = error?.message ?: error?.javaClass?.name,
    sourceJarPath = sourceJarPath,
    loadTime = loadTime,
    catalogVersion = catalog?.version,
    updateAvailable = catalog?.updateAvailable ?: false,
    catalogStatus = catalog?.catalogStatus,
)

private fun PluginAdminPageInfo.toDto(): PluginAdminPageDto = PluginAdminPageDto(
    key = pageKey,
    pluginId = pluginId,
    pluginName = pluginName,
    pluginVersion = pluginVersion,
    pluginState = pluginState.name,
    pageId = page.id,
    title = page.title,
    subtitle = page.subtitle,
    navGroup = page.navGroup,
    navIcon = page.navIcon,
    htmlPath = htmlPath,
    scriptPath = scriptPath,
)

private fun PluginInfo.errorText(): String? = error?.message ?: error?.javaClass?.name

private fun PluginReloadResult.toResponse(): PluginReloadResponse = PluginReloadResponse(
    changed = changed,
    success = success,
    pluginId = pluginId,
    pluginState = pluginState?.name,
    message = message,
    error = error,
)

private fun top.colter.dynamic.core.plugin.PublisherLoginAccount.toDto(): LoginAccountDto = LoginAccountDto(
    userId = userId,
    name = name,
    avatarUri = avatar?.uri,
)

private fun Publisher.toDto(
    subscriptionCount: Long = 0,
    liveSubscriptionCount: Long = 0,
    liveStatuses: List<PublisherLiveStatus> = emptyList(),
    liveRecords: List<PublisherLiveRecord> = emptyList(),
    cursors: List<SourceCursor> = emptyList(),
    drawTheme: PublisherDrawTheme? = null,
    drawLayout: String? = null,
    drawSettings: DrawSettings? = null,
): PublisherDto = PublisherDto(
    id = id,
    platformId = platformId.value,
    kind = kind.name,
    externalId = externalId,
    name = name,
    avatarBadgeKey = avatarBadgeKey,
    state = state.name,
    avatarUri = avatar.uri,
    pendantUri = pendant?.uri,
    bannerUri = banner?.uri,
    createTime = createTime,
    createUser = createUser,
    subscriptionCount = subscriptionCount,
    liveSubscriptionCount = liveSubscriptionCount,
    drawTheme = drawTheme?.palette?.toDto(),
    drawLayout = drawLayout,
    effectiveDrawLayout = drawSettings?.resolveDrawLayout(platformId.value, drawLayout),
    inheritedDrawLayout = drawSettings?.resolveDrawLayout(platformId.value),
    liveStatuses = liveStatuses.sortedBy { it.roomId }.map { it.toDto() },
    liveRecords = liveRecords.sortedByDescending { it.startedAtEpochSeconds }.map { it.toDto() },
    cursors = cursors.sortedWith(compareBy<SourceCursor> { it.sourceKey }.thenBy { it.eventType.value }).map { it.toDto() },
)

private fun PublisherInfo.toCandidateDto(info: PluginInfo): PublisherCandidateDto = PublisherCandidateDto(
    platformId = platformId.value,
    kind = kind.name,
    externalId = externalId,
    name = name,
    avatarUri = avatar.uri,
    bannerUri = banner?.uri,
    sourcePluginId = info.descriptor.id,
    sourcePluginName = info.descriptor.name,
)

private fun DrawThemePalette.toDto(): PublisherDrawThemeDto = PublisherDrawThemeDto(
    mode = mode.name,
    backgroundColors = backgroundColors,
    primaryColor = primaryColor,
    readableAccentColor = readableAccentColor,
    onPrimaryColor = onPrimaryColor,
    qrPointColor = qrPointColor,
    cardColor = cardColor,
    borderColor = borderColor,
    linkColor = linkColor,
    textColor = textColor,
    secondaryTextColor = secondaryTextColor,
    mutedTextColor = mutedTextColor,
)

private fun Subscriber.toDto(
    subscriptionCount: Long = 0,
    linkParseTriggerMode: LinkParseTriggerMode? = null,
    linkParsePlatformModes: Map<String, LinkParseTriggerMode> = emptyMap(),
    fallbackTriggerMode: LinkParseTriggerMode = LinkParseTriggerMode.MENTION_ONLY,
): SubscriberDto = SubscriberDto(
    id = id,
    platformId = platformId.value,
    targetKind = kind.name,
    externalId = externalId,
    scopeId = address.scopeId,
    threadId = address.threadId,
    accountId = address.accountId,
    name = name,
    avatarUri = avatar?.uri,
    state = state.name,
    createTime = createTime,
    createUser = createUser,
    subscriptionCount = subscriptionCount,
    linkParseTriggerMode = linkParseTriggerMode?.name,
    effectiveLinkParseTriggerMode = (linkParseTriggerMode ?: fallbackTriggerMode).name,
    linkParseConfigSource = if (linkParseTriggerMode == null) "FALLBACK" else "CUSTOM",
    linkParsePlatformModes = linkParsePlatformModes.entries
        .sortedBy { it.key }
        .associate { it.key to it.value.name },
)

private fun Collection<MessageTargetWithPlugin>.toSubscriberTargetDto(): SubscriberTargetDto {
    val first = first()
    val candidate = first.candidate
    val sources = flatMap { it.candidate.sources }
        .distinctBy { it.routeId }
        .sortedWith(compareBy<MessageTargetSource> { it.transportId }.thenBy { it.accountId })
    return SubscriberTargetDto(
        platformId = candidate.address.platformId.value,
        targetKind = candidate.address.kind.name,
        externalId = candidate.address.externalId,
        scopeId = candidate.address.scopeId,
        threadId = candidate.address.threadId,
        accountId = candidate.address.accountId,
        name = candidate.name,
        avatarUri = candidate.avatar?.uri,
        sourcePluginId = first.info.descriptor.id,
        sourcePluginName = first.info.descriptor.name,
        sourceCount = sources.size,
        sources = sources.map { it.toDto() },
    )
}

private fun MessageTargetSource.toDto(): SubscriberTargetSourceDto = SubscriberTargetSourceDto(
    routeId = routeId,
    transportId = transportId,
    transportName = transportName,
    accountId = accountId,
    accountName = accountName,
    state = state.name,
)

private fun Subscription.toDto(
    publishers: Map<Int, Publisher>,
    subscribers: Map<Int, Subscriber>,
    filterRules: List<DynamicFilterRule> = emptyList(),
): SubscriptionDto = SubscriptionDto(
    id = id,
    subscriberId = subscriberId,
    publisherId = publisherId,
    createdAtEpochSeconds = createdAtEpochSeconds,
    updatedAtEpochSeconds = updatedAtEpochSeconds,
    state = state.name,
    policy = policy,
    subscriber = subscribers[subscriberId]?.toDto(),
    publisher = publishers[publisherId]?.toDto(),
    filterRuleCount = filterRules.size,
    filterRules = filterRules.sortedBy { it.id }.map { it.toDto() },
)

private fun DynamicFilterRule.toDto(): DynamicFilterRuleDto = DynamicFilterRuleDto(
    id = id,
    subscriptionId = subscriptionId,
    action = action,
    condition = condition,
    createdAtEpochSeconds = createdAtEpochSeconds,
)

private fun SourceCursor.toDto(): SourceCursorDto = SourceCursorDto(
    publisherId = publisherId,
    sourceKey = sourceKey,
    eventType = eventType.value,
    lastSeenUpdateKey = lastSeenUpdateKey,
    lastSeenAtEpochSeconds = lastSeenAtEpochSeconds,
    recentUpdateKeys = recentUpdateKeys,
)

private fun PublisherLiveStatus.toDto(): PublisherLiveStatusDto = PublisherLiveStatusDto(
    publisherId = publisherId,
    roomId = roomId,
    status = status.name,
    title = title,
    coverUri = cover?.uri,
    area = area,
    startedAtEpochSeconds = startedAtEpochSeconds,
    lastObservedAtEpochSeconds = lastObservedAtEpochSeconds,
)

private fun PublisherLiveRecord.toDto(): PublisherLiveRecordDto = PublisherLiveRecordDto(
    id = id,
    publisherId = publisherId,
    roomId = roomId,
    title = title,
    coverUri = coverUri,
    area = area,
    startedAtEpochSeconds = startedAtEpochSeconds,
    endedAtEpochSeconds = endedAtEpochSeconds,
    durationSeconds = durationSeconds,
    lastObservedAtEpochSeconds = lastObservedAtEpochSeconds,
)

private fun MessageDelivery.toDto(message: Message? = null): MessageDeliveryDto = MessageDeliveryDto(
    id = id,
    messageId = messageId,
    sourceUpdateKey = sourceUpdateKey?.stableValue(),
    sourcePlugin = message?.sourcePlugin,
    renderVariant = renderVariant,
    messageKind = message?.kind?.name ?: messageKind.name,
    messageImportance = message?.importance?.name ?: messageImportance.name,
    messageVisibility = message?.visibility?.name ?: messageVisibility.name,
    messageRecordPolicy = message?.recordPolicy?.policyType?.name ?: messageRecordPolicyType.name,
    messagePreview = message?.previewText(),
    replyToMessageId = message?.replyToMessageId,
    correlationId = message?.correlationId,
    transientExpiresAtEpochSeconds = transientExpiresAtEpochSeconds,
    platformId = target.platformId.value,
    targetKind = target.kind.name,
    targetId = target.externalId,
    targetName = targetName,
    targetScopeId = target.scopeId,
    targetThreadId = target.threadId,
    targetAccountId = target.accountId,
    targetKey = target.stableValue(),
    status = status.name,
    attempts = attempts,
    sinkMessageId = sinkMessageId,
    sinkRouteId = sinkRouteId,
    sinkAccountId = sinkAccountId,
    lastError = lastError,
    nextAttemptAtEpochSeconds = nextAttemptAtEpochSeconds,
    lockedUntilEpochSeconds = lockedUntilEpochSeconds,
    createdAtEpochSeconds = createdAtEpochSeconds,
    updatedAtEpochSeconds = updatedAtEpochSeconds,
)

private fun IncomingMessageAuditWithProcessing.toDto(): IncomingMessageAuditDto {
    val lastProcessing = processing.maxByOrNull { it.createdAtEpochSeconds }
    return message.toDto(
        lastProcessingResult = lastProcessing?.result?.name,
        failedProcessingCount = processing.count { it.result == IncomingProcessingResult.FAILED },
        processingCount = processing.size,
    )
}

private fun IncomingMessageAuditRecord.toDto(
    lastProcessingResult: String? = null,
    failedProcessingCount: Int = 0,
    processingCount: Int = 0,
): IncomingMessageAuditDto = IncomingMessageAuditDto(
    traceId = traceId,
    sourcePlugin = sourcePlugin,
    platformId = platformId,
    botAccountId = botAccountId,
    targetKind = targetKind.name,
    targetId = targetId,
    targetKey = targetKey,
    senderId = senderId,
    platformMessageId = platformMessageId,
    sourceEventId = sourceEventId,
    dedupeKey = dedupeKey,
    intent = intent,
    recordPolicy = recordPolicyType.name,
    retentionSeconds = retentionSeconds,
    expiresAtEpochSeconds = expiresAtEpochSeconds,
    textPreview = textPreview,
    segmentSummary = segmentSummary,
    replyToMessageId = replyToMessageId,
    receivedAtEpochSeconds = receivedAtEpochSeconds,
    messageTimestampEpochSeconds = messageTimestampEpochSeconds,
    rawFormat = rawFormat,
    rawPayloadSha256 = rawPayloadSha256,
    rawPayloadSize = rawPayloadSize,
    createdAtEpochSeconds = createdAtEpochSeconds,
    lastProcessingResult = lastProcessingResult,
    failedProcessingCount = failedProcessingCount,
    processingCount = processingCount,
)

private fun IncomingProcessingAuditRecord.toDto(): IncomingProcessingAuditDto = IncomingProcessingAuditDto(
    id = id,
    traceId = traceId,
    stage = stage.name,
    handlerId = handlerId,
    result = result.name,
    commandPath = commandPath,
    role = role,
    errorMessage = errorMessage,
    durationMs = durationMs,
    createdAtEpochSeconds = createdAtEpochSeconds,
)

private fun Message.previewText(): String {
    val contents = batches.flatMap { it.content }
    val text = contents
        .mapNotNull { content -> content.previewFallbackText() }
        .joinToString(" ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .takeIf { it.isNotBlank() }
    if (text != null) return text.take(160)

    val parts = buildList {
        val imageCount = contents.count { it is MessageContent.Image }
        val videoCount = contents.count { it is MessageContent.Video }
        val audioCount = contents.count { it is MessageContent.Audio }
        val forwardCount = contents.count { it is MessageContent.Forward }
        val mentionCount = contents.count { it is MessageContent.Mention }
        val mentionAllCount = contents.count { it is MessageContent.MentionAll }
        if (imageCount > 0) add("图片 $imageCount")
        if (videoCount > 0) add("视频 $videoCount")
        if (audioCount > 0) add("音频 $audioCount")
        if (forwardCount > 0) add("合并转发 $forwardCount")
        if (mentionCount > 0) add("提及 $mentionCount")
        if (mentionAllCount > 0) add("@全体 $mentionAllCount")
    }
    return parts.joinToString(" · ").ifBlank { "无文本内容" }
}

private fun MessageContent.previewFallbackText(): String? {
    val text = when (this) {
        is MessageContent.Image -> altText ?: fallbackText
        is MessageContent.Video -> altText ?: fallbackText
        is MessageContent.Audio -> altText ?: fallbackText
        is MessageContent.Forward -> summary.ifBlank { title }.ifBlank { fallbackText }
        else -> fallbackText
    }
    return text.trim().takeIf { it.isNotBlank() }
}

private fun Message.toJsonElement() = coreJson.encodeToJsonElement(Message.serializer(), this)

private fun MessageDelivery.toForwardDto(newDelivery: Boolean): MessageForwardDeliveryDto = MessageForwardDeliveryDto(
    deliveryId = id,
    targetKey = target.stableValue(),
    platformId = target.platformId.value,
    targetKind = target.kind.name,
    targetId = target.externalId,
    accountId = target.accountId,
    status = status.name,
    newDelivery = newDelivery,
)

private fun MessageDeliveryHealth.toDto(): DeliveryHealthDto = DeliveryHealthDto(
    pendingCount = pendingCount,
    sendingCount = sendingCount,
    sentCount = sentCount,
    recentFailedCount = recentFailedCount,
    historicalFailedCount = historicalFailedCount,
    sendUnknownCount = sendUnknownCount,
    partiallySentCount = partiallySentCount,
    needsAttentionCount = needsAttentionCount,
    recentWindowSeconds = recentWindowSeconds,
)

private fun AdminLogRecord.toDto(): AdminLogEntryDto = AdminLogEntryDto(
    seq = seq,
    timestampEpochMillis = timestampEpochMillis,
    level = level,
    loggerName = loggerName,
    threadName = threadName,
    message = message,
    throwable = throwable,
)

private fun Map<String, Int>.toStateCounts(total: Long): List<StateCountDto> {
    val counts = map { (state, count) -> StateCountDto(state, count.toLong()) }
        .sortedBy { it.state }
    return listOf(StateCountDto("TOTAL", total)) + counts
}

private data class CachedLoginState(
    val result: PublisherLoginResult,
    val checkedAtEpochMillis: Long,
)

private data class CachedPublisherCandidate(
    val publisherInfo: PublisherInfo,
    val cachedAtEpochMillis: Long,
) {
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean {
        return now - cachedAtEpochMillis > ADMIN_CANDIDATE_CACHE_TTL_MS
    }
}

private data class CachedPublisherSearchCandidates(
    val publisherInfos: List<PublisherInfo>,
    val cachedAtEpochMillis: Long,
) {
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean {
        return now - cachedAtEpochMillis > ADMIN_CANDIDATE_CACHE_TTL_MS
    }
}

private data class CachedMessageTargetCandidate(
    val candidate: MessageTargetCandidate,
    val cachedAtEpochMillis: Long,
) {
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean {
        return now - cachedAtEpochMillis > ADMIN_CANDIDATE_CACHE_TTL_MS
    }
}

private data class AutoFollowOutcome(
    val followed: Boolean,
    val warning: String? = null,
)

private data class SubscriptionImportPrefetchResult<T>(
    val value: T,
    val warnings: List<String> = emptyList(),
)

private data class SubscriptionImportContext(
    val fetchProfiles: Boolean,
    val publisherProfiles: Map<PublisherKey, PublisherInfo>,
    val targetProfiles: Map<TargetAddress, MessageTargetCandidate>,
    val warnings: List<String>,
) {
    fun publisherProfile(key: PublisherKey): PublisherInfo? {
        return publisherProfiles[key]
    }

    fun targetProfile(address: TargetAddress): MessageTargetCandidate? {
        return targetProfiles[address]
    }
}

private data class SinkPlatformEntry(
    val platformId: String,
    val pluginId: String,
    val pluginName: String,
    val pluginState: String,
    val transportId: String,
    val supportedTypes: List<String>,
)

private data class MessageTargetWithPlugin(
    val candidate: MessageTargetCandidate,
    val info: PluginInfo,
)

private fun UpsertResult<*>.operationLabel(): String {
    return when {
        created -> "创建"
        updated -> "更新"
        else -> "确认"
    }
}

private inline fun <reified T : Enum<T>> parseEnum(value: String, fieldName: String): T {
    val normalized = value.trim()
    return enumValues<T>().firstOrNull { it.name.equals(normalized, ignoreCase = true) }
        ?: throw IllegalArgumentException(
            "$fieldName 无效：$value，可选值=${enumValues<T>().joinToString("|") { it.name }}",
        )
}

private fun parseSubscriberState(value: String): SubscriberState {
    val normalized = value.trim().uppercase()
    if (normalized == "DISABLED") return SubscriberState.DELIVERY_PAUSED
    return parseEnum<SubscriberState>(value, "state")
}

private fun parseLinkParseTriggerModeOrNull(value: String?): LinkParseTriggerMode? {
    val normalized = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (normalized.equals("INHERIT", ignoreCase = true)) return null
    return parseEnum<LinkParseTriggerMode>(normalized, "linkParseTriggerMode")
}

private fun parseDrawLayoutOrNull(value: String?): String? {
    val normalized = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    if (normalized.equals("INHERIT", ignoreCase = true)) return null
    require(DrawLayoutRegistry.hasSuite(normalized)) {
        "绘图布局无效：$normalized，可选：${DrawLayoutRegistry.options().joinToString("|") { it.value }}"
    }
    return normalized
}

private fun parseLinkParsePlatformModes(raw: Map<String, String>): Map<String, LinkParseTriggerMode> {
    val parsed = linkedMapOf<String, LinkParseTriggerMode>()
    val seenKeys = linkedSetOf<String>()
    raw.forEach { (rawKey, rawValue) ->
        val platformId = normalizeLinkParseResolverPlatformId(rawKey)
        require(platformId.isNotBlank()) { "linkParsePlatformModes 平台 ID 不能为空" }
        require(seenKeys.add(platformId)) { "linkParsePlatformModes 平台 ID 重复：$platformId" }
        val normalizedValue = rawValue.trim()
        if (normalizedValue.isBlank() || normalizedValue.equals("INHERIT", ignoreCase = true)) {
            return@forEach
        }
        parsed[platformId] = parseEnum<LinkParseTriggerMode>(normalizedValue, "linkParsePlatformModes[$platformId]")
    }
    return parsed.entries
        .sortedBy { it.key }
        .associateTo(linkedMapOf()) { it.key to it.value }
}

private data class LegacyDynamicSubscriptionParseResult(
    val document: SubscriptionExportDocument,
    val warnings: List<String> = emptyList(),
)

private fun parseLegacyDynamicSubscriptionYaml(content: String): LegacyDynamicSubscriptionParseResult {
    val trimmed = content.trim()
    require(trimmed.isNotBlank()) { "请填写旧版订阅 YAML 内容" }
    val root = runCatching { legacySubscriptionYamlMapper.readTree(trimmed) }
        .getOrElse { error ->
            throw IllegalArgumentException("旧版订阅 YAML 格式无效：${error.message ?: error.javaClass.name}")
        }
    val dynamic = root.path("dynamic")
    require(dynamic.isObject) { "旧版订阅 YAML 缺少 dynamic 数据" }

    val items = mutableListOf<SubscriptionExportItem>()
    val warnings = mutableListOf<String>()
    val globalContacts = legacyContacts(dynamic.path("0").path("contacts"))
    val fields = dynamic.properties().iterator()
    while (fields.hasNext()) {
        val (uid, node) = fields.next()
        val normalizedUid = uid.trim()
        if (normalizedUid == "0") continue
        if (normalizedUid.isBlank()) continue
        require(normalizedUid.all(Char::isDigit)) { "dynamic 中存在无效 Bilibili UID：$uid" }
        val publisherName = node.path("name").asTrimmedTextOrNull()
        val themeColors = legacyPublisherThemeColors(node.path("color"), normalizedUid, warnings)
        val contacts = linkedSetOf<String>().apply {
            addAll(globalContacts)
            addAll(legacyContacts(node.path("contacts")))
        }
        contacts.forEach { contact ->
            val targetKind = if (contact.startsWith("-")) TargetKind.GROUP else TargetKind.USER
            val targetId = contact.trimStart('-')
            if (targetId.isBlank()) return@forEach
            require(targetId.all(Char::isDigit)) { "UID $normalizedUid 的 contacts 中存在无效 QQ 号：$contact" }
            items += SubscriptionExportItem(
                publisher = SubscriptionExportPublisher(
                    platformId = "bilibili",
                    kind = PublisherKind.USER.name,
                    externalId = normalizedUid,
                    name = publisherName,
                    themeColors = themeColors,
                ),
                target = SubscriptionExportTarget(
                    platformId = "qq",
                    targetKind = targetKind.name,
                    externalId = targetId,
                ),
                policy = legacySubscriptionPolicy(
                    atAllRoot = root.path("atAll"),
                    filterRoot = root.path("filter"),
                    contact = contact,
                    uid = normalizedUid,
                    targetKind = targetKind,
                    warnings = warnings,
                ),
                filterRules = legacyFilterRules(root.path("filter"), contact, normalizedUid, warnings),
                publisherLookupMode = PUBLISHER_LOOKUP_MODE_PLACEHOLDER,
            )
        }
    }
    require(items.isNotEmpty()) { "旧版订阅 YAML 中没有可导入的 dynamic 订阅" }
    return LegacyDynamicSubscriptionParseResult(
        document = SubscriptionExportDocument(
            exportedAtEpochSeconds = System.currentTimeMillis() / 1000,
            subscriptions = items,
        ),
        warnings = warnings.distinct(),
    )
}

private fun legacyContacts(node: JsonNode): List<String> {
    if (!node.isArray) return emptyList()
    return node.mapNotNull(::legacyContactText)
}

private fun legacyContactText(node: JsonNode): String? {
    if (node.isNull) return null
    return if (node.isNumber) node.asLong().toString() else node.asText("").trim()
}

private fun legacyPublisherThemeColors(node: JsonNode, uid: String, warnings: MutableList<String>): String? {
    val color = node.asTrimmedTextOrNull()
        ?.takeUnless { it.equals("#d3edfa", ignoreCase = true) }
        ?: return null
    return runCatching {
        DrawThemeFactory.parseThemeColors(color)
        color
    }.getOrElse { error ->
        warnings += "旧版 UID $uid 的主题色无效，已跳过：$color，原因=${error.message ?: error.javaClass.simpleName}"
        null
    }
}

private fun legacyFilterRules(
    filterRoot: JsonNode,
    contact: String,
    uid: String,
    warnings: MutableList<String>,
): List<SubscriptionExportFilterRule> {
    val filterNode = legacyScopedNode(filterRoot, contact, uid) ?: return emptyList()
    val rules = mutableListOf<SubscriptionExportFilterRule>()

    val typeSelect = filterNode.path("typeSelect")
    val typeAction = legacyFilterAction(typeSelect.path("mode")) ?: DynamicFilterAction.BLOCK
    legacyListText(typeSelect.path("list")).forEach { typeText ->
        val kinds = legacyFilterTypeToBlockKinds(typeText, warnings)
        kinds.forEach { kind ->
            rules += SubscriptionExportFilterRule(
                action = typeAction,
                condition = FilterCondition.HasElement(kind),
            )
        }
    }

    val regularSelect = filterNode.path("regularSelect")
    val regexAction = legacyFilterAction(regularSelect.path("mode")) ?: DynamicFilterAction.BLOCK
    val regexList = legacyListText(regularSelect.path("list"))
    if (regexAction == DynamicFilterAction.ALLOW && regexList.size > 1) {
        warnings += "旧版正则白名单包含多条规则，导入后按任意一条命中放行"
    }
    regexList.forEach { pattern ->
        rules += SubscriptionExportFilterRule(
            action = regexAction,
            condition = FilterCondition.TextMatch(pattern, TextMatchMode.REGEX, ignoreCase = false),
        )
    }

    return rules.distinctBy { "${it.action}:${it.condition}" }
}

private fun legacySubscriptionPolicy(
    atAllRoot: JsonNode,
    filterRoot: JsonNode,
    contact: String,
    uid: String,
    targetKind: TargetKind,
    warnings: MutableList<String>,
): SubscriptionPolicy {
    val enabledEvents = legacyEnabledEvents(filterRoot, contact, uid)
    if (targetKind != TargetKind.GROUP) {
        return SubscriptionPolicy(enabledEvents = enabledEvents)
    }

    val atAllTypes = legacyListText(legacyScopedNode(atAllRoot, contact, uid) ?: return SubscriptionPolicy(enabledEvents = enabledEvents))
        .mapNotNull(::legacyAtAllType)
        .toSet()
    if (atAllTypes.isEmpty()) return SubscriptionPolicy(enabledEvents = enabledEvents)

    val mentionAllEvents = linkedSetOf<SubscriptionEventKind>()
    if ("ALL" in atAllTypes) {
        mentionAllEvents += SubscriptionEventKind.DYNAMIC
        mentionAllEvents += SubscriptionEventKind.LIVE_STARTED
        mentionAllEvents += SubscriptionEventKind.LIVE_ENDED
    }
    if ("DYNAMIC" in atAllTypes) {
        mentionAllEvents += SubscriptionEventKind.DYNAMIC
    }
    if ("LIVE" in atAllTypes) {
        mentionAllEvents += SubscriptionEventKind.LIVE_STARTED
    }

    val unsupportedDynamicSubTypes = atAllTypes intersect setOf("VIDEO", "MUSIC", "ARTICLE")
    if (unsupportedDynamicSubTypes.isNotEmpty()) {
        warnings += "旧版 @全体的动态子类型无法精确迁移，已跳过：${unsupportedDynamicSubTypes.joinToString(", ")}"
    }

    return SubscriptionPolicy(
        enabledEvents = enabledEvents,
        mentionAllEvents = mentionAllEvents.filterTo(linkedSetOf()) { it in enabledEvents },
    )
}

private fun legacyEnabledEvents(
    filterRoot: JsonNode,
    contact: String,
    uid: String,
): LinkedHashSet<SubscriptionEventKind> {
    val typeSelect = legacyScopedNode(filterRoot, contact, uid)?.path("typeSelect") ?: return legacyAllEvents()
    val selectedTypes = legacyListText(typeSelect.path("list"))
        .mapNotNull(::legacyFilterTypeName)
        .toSet()
    if (selectedTypes.isEmpty()) return legacyAllEvents()
    val dynamicSelected = selectedTypes.any { it in LEGACY_DYNAMIC_FILTER_TYPES }
    val liveSelected = "LIVE" in selectedTypes
    return when (legacyFilterAction(typeSelect.path("mode")) ?: DynamicFilterAction.BLOCK) {
        DynamicFilterAction.BLOCK -> legacyAllEvents().apply {
            if ("ALL" in selectedTypes || "DYNAMIC" in selectedTypes) remove(SubscriptionEventKind.DYNAMIC)
            if ("ALL" in selectedTypes || liveSelected) {
                remove(SubscriptionEventKind.LIVE_STARTED)
                remove(SubscriptionEventKind.LIVE_ENDED)
            }
        }
        DynamicFilterAction.ALLOW -> linkedSetOf<SubscriptionEventKind>().apply {
            if ("ALL" in selectedTypes || dynamicSelected) add(SubscriptionEventKind.DYNAMIC)
            if ("ALL" in selectedTypes || liveSelected) {
                add(SubscriptionEventKind.LIVE_STARTED)
                add(SubscriptionEventKind.LIVE_ENDED)
            }
        }
    }
}

private fun legacyAllEvents(): LinkedHashSet<SubscriptionEventKind> {
    return linkedSetOf(
        SubscriptionEventKind.DYNAMIC,
        SubscriptionEventKind.LIVE_STARTED,
        SubscriptionEventKind.LIVE_ENDED,
    )
}

private val LEGACY_DYNAMIC_FILTER_TYPES = setOf("ALL", "DYNAMIC", "FORWARD", "VIDEO", "MUSIC", "ARTICLE")

private fun legacyScopedNode(root: JsonNode, contact: String, uid: String): JsonNode? {
    if (!root.isObject) return null
    val contactNode = root.get(contact) ?: root.get(contact.trimStart('-')) ?: return null
    if (!contactNode.isObject) return null
    return contactNode.get(uid) ?: contactNode.get("0")
}

private fun legacyListText(node: JsonNode): List<String> {
    return when {
        node.isMissingNode || node.isNull -> emptyList()
        node.isArray -> node.mapNotNull { it.asTrimmedTextOrNull() }
        else -> listOfNotNull(node.asTrimmedTextOrNull())
    }
}

private fun legacyFilterAction(node: JsonNode): DynamicFilterAction? {
    return when (node.asTrimmedTextOrNull()?.uppercase()) {
        "WHITE_LIST", "WHITELIST", "WHITE", "ALLOW", "白名单" -> DynamicFilterAction.ALLOW
        "BLACK_LIST", "BLACKLIST", "BLACK", "BLOCK", "黑名单" -> DynamicFilterAction.BLOCK
        else -> null
    }
}

private fun legacyFilterTypeToBlockKinds(typeText: String, warnings: MutableList<String>): List<DynamicBlockKind> {
    return when (legacyFilterTypeName(typeText)) {
        "DYNAMIC" -> emptyList()
        "FORWARD" -> listOf(DynamicBlockKind.REPOST)
        "VIDEO" -> listOf(DynamicBlockKind.VIDEO)
        "MUSIC",
        "ARTICLE" -> listOf(DynamicBlockKind.CARD)
        "LIVE",
        "ALL" -> emptyList()
        else -> {
            warnings += "旧版过滤类型无法识别，已跳过：$typeText"
            emptyList()
        }
    }
}

private fun legacyFilterTypeName(typeText: String): String? {
    return when (typeText.trim().uppercase()) {
        "ALL", "全部" -> "ALL"
        "DYNAMIC", "动态" -> "DYNAMIC"
        "FORWARD", "REPOST", "转发动态", "转发" -> "FORWARD"
        "VIDEO", "视频" -> "VIDEO"
        "MUSIC", "音乐" -> "MUSIC"
        "ARTICLE", "专栏" -> "ARTICLE"
        "LIVE", "直播" -> "LIVE"
        else -> null
    }
}

private fun legacyAtAllType(typeText: String): String? {
    return when (typeText.trim().uppercase()) {
        "ALL", "全部" -> "ALL"
        "DYNAMIC", "全部动态", "动态" -> "DYNAMIC"
        "VIDEO", "视频" -> "VIDEO"
        "MUSIC", "音乐" -> "MUSIC"
        "ARTICLE", "专栏" -> "ARTICLE"
        "LIVE", "直播" -> "LIVE"
        else -> null
    }
}

private fun JsonNode.asTrimmedTextOrNull(): String? {
    if (isMissingNode || isNull) return null
    return if (isNumber) asLong().toString() else asText("").trim().takeIf { it.isNotBlank() }
}

private fun SubscriptionExportItem.toCreateSubscriptionRequest(): CreateSubscriptionRequest {
    val publisherKey = importPublisherKey()
    val targetAddress = importTargetAddress()
    return CreateSubscriptionRequest(
        subscriberPlatform = targetAddress.platformId.value,
        targetKind = targetAddress.kind.name,
        subscriberTargetId = targetAddress.externalId,
        subscriberScopeId = targetAddress.scopeId,
        subscriberThreadId = targetAddress.threadId,
        subscriberAccountId = targetAddress.accountId,
        subscriberLinkParseTriggerMode = linkParseTriggerMode,
        subscriberLinkParsePlatformModes = linkParsePlatformModes.takeIf { it.isNotEmpty() },
        publisherPlatform = publisherKey.platformId.value,
        publisherKind = publisherKey.kind.name,
        publisherExternalId = publisherKey.externalId,
        publisherName = publisher.name,
        policy = policy,
        publisherLookupMode = publisherLookupMode,
    )
}

private fun parsePublisherLookupMode(value: String?): String {
    val normalized = value?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
        ?: PUBLISHER_LOOKUP_MODE_VERIFY
    return when (normalized) {
        PUBLISHER_LOOKUP_MODE_VERIFY -> PUBLISHER_LOOKUP_MODE_VERIFY
        PUBLISHER_LOOKUP_MODE_PLACEHOLDER, "SKIP", "LOCAL_ONLY" -> PUBLISHER_LOOKUP_MODE_PLACEHOLDER
        else -> throw IllegalArgumentException(
            "publisherLookupMode 无效：$value，可选值：$PUBLISHER_LOOKUP_MODE_VERIFY|$PUBLISHER_LOOKUP_MODE_PLACEHOLDER",
        )
    }
}

private fun legacyPublisherInfo(key: PublisherKey, name: String?): PublisherInfo? {
    val displayName = name?.trim()?.takeIf { it.isNotBlank() && it != key.externalId } ?: return null
    return placeholderPublisherInfo(key, displayName)
}

private fun placeholderPublisherInfo(key: PublisherKey, displayName: String = key.externalId): PublisherInfo {
    return PublisherInfo(
        key = key,
        name = displayName,
        avatar = MediaRef("", MediaKind.AVATAR),
    )
}

private fun Publisher.isPlaceholderPublisher(): Boolean {
    return name == externalId &&
        avatar.uri.isBlank() &&
        avatarBadgeKey == null &&
        banner == null &&
        pendant == null
}

private suspend inline fun <T> runImportPrefetchCatching(
    warning: String,
    defaultValue: T,
    block: suspend () -> T,
): SubscriptionImportPrefetchResult<T> {
    return try {
        SubscriptionImportPrefetchResult(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        logger.warn(error) { "$warning，原因=${error.message ?: error.javaClass.name}" }
        SubscriptionImportPrefetchResult(
            value = defaultValue,
            warnings = listOf("$warning：${error.message ?: error.javaClass.simpleName}"),
        )
    }
}

private fun SubscriptionExportItem.importPublisherKey(): PublisherKey {
    return PublisherKey.of(
        platformId = publisher.platformId,
        kind = publisher.kind
            .trim()
            .takeIf { it.isNotBlank() }
            ?.let { parseEnum<PublisherKind>(it, "publisher.kind") }
            ?: PublisherKind.USER,
        externalId = publisher.externalId,
    )
}

private fun SubscriptionExportItem.importPublisherKeyOrNull(): PublisherKey? {
    return runCatching { importPublisherKey() }.getOrNull()
}

private fun SubscriptionExportItem.importTargetAddress(): TargetAddress {
    return TargetAddress.of(
        platformId = normalizeImportedTargetPlatformId(target.platformId),
        kind = parseEnum<TargetKind>(target.targetKind, "target.targetKind"),
        externalId = target.externalId,
        scopeId = target.scopeId,
        threadId = target.threadId,
        accountId = target.accountId,
    )
}

private fun SubscriptionExportItem.importTargetAddressOrNull(): TargetAddress? {
    return runCatching { importTargetAddress() }.getOrNull()
}

private fun SubscriptionExportItem.publisherKeyText(): String {
    return listOf(
        publisher.platformId.trim().lowercase(),
        publisher.kind.trim().uppercase().ifBlank { PublisherKind.USER.name },
        publisher.externalId.trim(),
    ).joinToString(":")
}

private fun SubscriptionExportItem.targetKeyText(): String {
    return listOf(
        normalizeImportedTargetPlatformId(target.platformId),
        target.targetKind.trim().uppercase(),
        target.externalId.trim(),
        target.scopeId?.trim().orEmpty(),
        target.threadId?.trim().orEmpty(),
        target.accountId?.trim().orEmpty(),
    ).joinToString(":")
}

private fun SubscriptionExportItem.relationKeyOrFallback(): String {
    return listOf(
        publisherKeyText(),
        normalizeImportedTargetPlatformId(target.platformId),
        target.targetKind.trim().uppercase(),
        target.externalId.trim(),
        target.scopeId?.trim().orEmpty(),
        target.threadId?.trim().orEmpty(),
    ).joinToString(separator = "\u001F")
}

private fun normalizeImportedTargetPlatformId(platformId: String): String {
    val normalized = platformId.trim().lowercase()
    // 临时兼容旧数据库/旧导出文件：消息目标平台曾使用 onebot，当前统一为 qq。
    return if (normalized == "onebot") "qq" else normalized
}

private fun requireSubscriptionPolicyAllowed(
    subscriber: Subscriber,
    publisher: Publisher,
    policy: SubscriptionPolicy,
    liveSupport: Boolean?,
    previousPolicy: SubscriptionPolicy? = null,
) {
    require(policy.enabledEvents.isNotEmpty()) {
        "订阅规则至少需要启用一个事件"
    }
    val liveEvents = policy.enabledEvents.filter { it.isLiveEvent() }
    when (liveSupport) {
        true -> Unit
        false -> require(liveEvents.isEmpty()) {
            val events = liveEvents.joinToString("、") { it.displayName() }
            "发布者平台不支持${events}订阅：${publisher.platformId.value}"
        }
        null -> {
            val previousLiveEvents = previousPolicy?.enabledEvents.orEmpty().filter { it.isLiveEvent() }.toSet()
            val newLiveEvents = liveEvents.filterNot { it in previousLiveEvents }
            require(newLiveEvents.isEmpty()) {
                val events = newLiveEvents.joinToString("、") { it.displayName() }
                "发布者平台能力暂不可用，不能新增${events}订阅：${publisher.platformId.value}"
            }
        }
    }
    require(policy.mentionAllEvents.all { it in policy.enabledEvents }) {
        "@全体事件必须先启用接收"
    }
    if (policy.mentionAllEvents.isEmpty()) return
    require(subscriber.kind == TargetKind.GROUP) {
        "只有 GROUP 消息目标可以启用 @全体"
    }
}

private fun SubscriptionEventKind.isLiveEvent(): Boolean {
    return this == SubscriptionEventKind.LIVE_STARTED || this == SubscriptionEventKind.LIVE_ENDED
}

private fun SubscriptionEventKind.displayName(): String {
    return when (this) {
        SubscriptionEventKind.DYNAMIC -> "动态"
        SubscriptionEventKind.LIVE_STARTED -> "开播"
        SubscriptionEventKind.LIVE_ENDED -> "下播"
    }
}

private fun PublisherInfo.normalized(): PublisherInfo = copy(
    key = PublisherKey.of(platformId.value, kind, externalId),
)

private const val LOGIN_STATE_CACHE_TTL_MS: Long = 15_000
private const val LOGIN_STATE_TIMEOUT_MS: Long = 5_000
private const val ADMIN_CANDIDATE_CACHE_TTL_MS: Long = 5 * 60 * 1_000
private const val ADMIN_PUBLISHER_SEARCH_LIMIT: Int = 10
private const val ADMIN_PUBLISHER_SEARCH_CACHE_MAX_SIZE: Int = 128
private const val ADMIN_PUBLISHER_CANDIDATE_CACHE_MAX_SIZE: Int = 256
private const val ADMIN_TARGET_CANDIDATE_CACHE_MAX_SIZE: Int = 1_000
private const val ADMIN_BATCH_ACTION_LIMIT: Int = 100
private const val DASHBOARD_DELIVERY_HEALTH_WINDOW_SECONDS: Long = 24 * 60 * 60
private const val PUBLISHER_LOOKUP_MODE_VERIFY: String = "VERIFY"
private const val PUBLISHER_LOOKUP_MODE_PLACEHOLDER: String = "PLACEHOLDER"
private const val TASK_OWNER_MAIN: String = "MAIN"
private const val TASK_OWNER_PLUGIN: String = "PLUGIN"
private const val TASK_OWNER_MAIN_ID: String = "main"
