package top.colter.dynamic

import java.nio.file.Paths
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.time.Duration.Companion.seconds
import top.colter.dynamic.admin.AdminLogging
import top.colter.dynamic.admin.AdminServer
import top.colter.dynamic.util.displayValue
import top.colter.dynamic.command.CommandBootstrapService
import top.colter.dynamic.command.CommandBootstrapStatus
import top.colter.dynamic.command.CommandListener
import top.colter.dynamic.command.SubscriptionSelectionComponent
import top.colter.dynamic.command.SubscriptionService
import top.colter.dynamic.command.CommandRegistry
import top.colter.dynamic.core.config.ConfigService
import top.colter.dynamic.core.data.MessageImportance
import top.colter.dynamic.core.data.MessageDeliveryPolicy
import top.colter.dynamic.core.data.MessageRecordPolicy
import top.colter.dynamic.core.data.OutboundMessageKind
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.config.YamlConfigService
import top.colter.dynamic.event.CommandResultEvent
import top.colter.dynamic.event.EventBus
import top.colter.dynamic.event.Listener
import top.colter.dynamic.event.ListenerToken
import top.colter.dynamic.core.plugin.IncomingMessagePublishRequest
import top.colter.dynamic.core.plugin.MessageSendResult
import top.colter.dynamic.core.plugin.PluginMessagePublishOptions
import top.colter.dynamic.core.plugin.PluginMessagePublishResult
import top.colter.dynamic.core.plugin.PluginMessagePublishSink
import top.colter.dynamic.core.plugin.OutboundMessagePublishRequest
import top.colter.dynamic.core.event.SourceUpdatePublishRequest
import top.colter.dynamic.core.event.SourceUpdatePublishResult
import top.colter.dynamic.core.event.SourceUpdatePublisher
import top.colter.dynamic.plugin.PluginManager
import top.colter.dynamic.template.MessageTemplateEngine
import top.colter.dynamic.template.TemplateCatalogService
import top.colter.dynamic.publisher.PublisherLatestUpdateService
import top.colter.dynamic.plugin.PluginState
import top.colter.dynamic.core.plugin.AccountRoutedMessageSinkPlugin
import top.colter.dynamic.core.plugin.MessageSinkRouteState
import top.colter.dynamic.repository.PersistenceManager
import top.colter.dynamic.core.task.TaskDefinition
import top.colter.dynamic.core.task.TaskSchedule
import top.colter.dynamic.task.DefaultTaskScheduler
import top.colter.dynamic.core.tools.loggerFor
import top.colter.dynamic.draw.image.DynamicImageCache
import top.colter.dynamic.draw.image.ImageFileCleaner
import top.colter.dynamic.draw.DefaultDynamicDrawService
import top.colter.dynamic.draw.DefaultLinkPreviewRenderer
import top.colter.dynamic.draw.DefaultPublisherThemeInitializer
import top.colter.dynamic.draw.resource.PlatformDrawAssetRegistry
import top.colter.dynamic.incoming.IncomingMessagePipeline
import top.colter.dynamic.incoming.IncomingBotAccountSelector
import top.colter.dynamic.incoming.KeywordResponseService
import top.colter.dynamic.listener.DeliveryDispatcher
import top.colter.dynamic.link.LinkAutoParseListener
import top.colter.dynamic.link.DeliveryLinkParseProgressMessenger
import top.colter.dynamic.link.LinkParseService
import top.colter.dynamic.listener.SourceUpdateProcessor
import top.colter.dynamic.media.OutboundMediaService
import top.colter.dynamic.media.KeywordResponseMediaService
import top.colter.dynamic.message.OutboundMessageService
import top.colter.dynamic.message.OutboundMessagePublishResult
import top.colter.dynamic.message.RENDER_VARIANT_COMMAND_RESULT
import top.colter.dynamic.notification.MessageSinkRouteMonitor
import top.colter.dynamic.notification.SystemNotificationService
import top.colter.dynamic.repository.MessageDeliveryRepository
import top.colter.dynamic.repository.KeywordResponseRepository
import top.colter.dynamic.repository.IncomingMessageAuditRepository
import top.colter.dynamic.repository.SourceUpdateSnapshotRepository

private val logger = loggerFor<DynamicApplication>()

private const val TRANSIENT_MESSAGE_CLEANUP_INTERVAL_SECONDS: Long = 5L * 60L
private const val INCOMING_TRACE_CLEANUP_INTERVAL_SECONDS: Long = 30L * 60L

public object DynamicApplication : CoroutineScope {
    private val job: Job = Job()
    override val coroutineContext = Dispatchers.Default + job

    private val eventBus: EventBus = EventBus()
    private val configService: ConfigService = YamlConfigService()
    private val commandRegistry: CommandRegistry = CommandRegistry()
    private val drawAssetRegistry: PlatformDrawAssetRegistry = PlatformDrawAssetRegistry()
    private lateinit var sourceUpdateProcessor: SourceUpdateProcessor
    private lateinit var deliveryDispatcher: DeliveryDispatcher
    private lateinit var outboundMessageService: OutboundMessageService
    private lateinit var outboundMediaService: OutboundMediaService
    private lateinit var messageSinkRouteMonitor: MessageSinkRouteMonitor
    private lateinit var incomingMessagePipeline: IncomingMessagePipeline
    private val incomingBotAccountSelector: IncomingBotAccountSelector = IncomingBotAccountSelector(
        primaryBotAccountResolver = ::resolvePrimaryMessageBotAccount,
        knownBotAccountIdsResolver = ::resolveKnownMessageBotAccounts,
    )
    private val incomingMessagePublishSink: suspend (String, IncomingMessagePublishRequest) -> Unit = { sourcePlugin, request ->
        if (!::incomingMessagePipeline.isInitialized) {
            logger.warn {
                "入站消息管线尚未初始化，已丢弃消息：sourcePlugin=$sourcePlugin，messageId=${request.message.messageId.ifBlank { "-" }}"
            }
        } else {
            incomingMessagePipeline.handle(sourcePlugin, request)
        }
    }
    private val pluginMessagePublishSink: PluginMessagePublishSink = PluginMessagePublishSink { request ->
        if (!::outboundMessageService.isInitialized) {
            return@PluginMessagePublishSink PluginMessagePublishResult.failed("主项目消息发布器尚未初始化")
        }
        runCatching {
            val result = outboundMessageService.publish(
                request.toOutboundRequest().copy(
                    deliveryPolicy = request.options.toDeliveryPolicy(),
                ),
            )
            if (result.accepted) {
                PluginMessagePublishResult.accepted(
                    messageId = result.message.id,
                    targetCount = result.targetCount,
                    newDeliveryCount = result.newDeliveryCount,
                    existingDeliveryCount = result.existingDeliveryCount,
                )
            } else {
                PluginMessagePublishResult.rejected(
                    messageId = result.message.id,
                    targetCount = result.targetCount,
                    newDeliveryCount = result.newDeliveryCount,
                    existingDeliveryCount = result.existingDeliveryCount,
                    message = result.failureMessage(),
                )
            }
        }.getOrElse { error ->
            PluginMessagePublishResult.failed(error.message ?: error::class.qualifiedName ?: "消息发布失败")
        }
    }
    private val sourceUpdatePublisher: SourceUpdatePublisher = SourceUpdatePublisher { request ->
        if (::sourceUpdateProcessor.isInitialized) {
            sourceUpdateProcessor.process(request)
        } else {
            SourceUpdatePublishResult.failed("主项目来源更新处理器尚未初始化")
        }
    }
    private val configStore: MainConfigStore = MainConfigStore(
        configService = configService,
        defaultConfigProvider = ::defaultMainConfig,
    )
    private val keywordResponseMediaService = KeywordResponseMediaService(configStore::current)
    private val commandBootstrapService: CommandBootstrapService = CommandBootstrapService(
        configProvider = configStore::current,
        configUpdater = configStore::update,
    )
    private val pluginManager: PluginManager = PluginManager(
        pluginDirPath = "plugins",
        formatsChanged = MessageTemplateEngine::updateFormats,
        scope = this,
        eventBus = eventBus,
        configService = configService,
        commandRegistry = commandRegistry,
        incomingMessagePublishSink = incomingMessagePublishSink,
        pluginMessagePublishSink = pluginMessagePublishSink,
        sourceUpdatePublisher = sourceUpdatePublisher,
        drawAssetRegistry = drawAssetRegistry,
        primaryBotAccountResolver = ::resolvePrimaryMessageBotAccount,
        knownBotAccountIdsResolver = ::resolveKnownMessageBotAccounts,
        // 构造期读取一次：configStore.current() 会惰性加载配置（与 run() 共用 defaultMainConfig），
        // 之后 hookTimeoutSeconds 的变更通过 save() 的 restartTargets 提示重启生效。
        pluginHookTimeoutMs = configStore.current().plugin.hookTimeoutSeconds * 1000L,
    )
    private val templateCatalogService: TemplateCatalogService = TemplateCatalogService(
        templateProviderHandles = { pluginManager.getMessageTemplateProviders() },
        publisherLookupHandles = { pluginManager.getPublisherLookupPlugins() },
        publisherSourceHandles = { pluginManager.getPublisherSourcePlugins() },
        linkResolverHandles = { pluginManager.getLinkResolverPlugins(activeOnly = true) },
        latestUpdateHandles = { pluginManager.getPublisherLatestUpdateProviders() },
        configProvider = configStore::current,
    )
    private val listenerTokens: MutableList<ListenerToken> = mutableListOf()
    private val subscriptionSelectionComponent: SubscriptionSelectionComponent = SubscriptionSelectionComponent(
        SubscriptionService(
            publisherLookupResolver = { platformId -> pluginManager.findPublisherLookupPlugin(platformId) },
            publisherFollowResolver = { platformId -> pluginManager.findPublisherFollowPlugin(platformId) },
            configProvider = configStore::current,
            eventBus = eventBus,
            themeInitializer = DefaultPublisherThemeInitializer(configProvider = configStore::current),
        ),
    )
    private val taskScheduler: DefaultTaskScheduler = DefaultTaskScheduler(scope = this)
    private val shutdownStarted: AtomicBoolean = AtomicBoolean(false)
    private val startedAtEpochMillis: Long = System.currentTimeMillis()

    @Volatile
    private var shutdownCallback: (() -> Unit)? = null
    private var adminServer: AdminServer? = null

    public fun onShutdown(callback: () -> Unit) {
        shutdownCallback = callback
    }

    public fun run() {
        AdminLogging.install()
        val dbPath = "data/dynamic.db"
        try {
            PersistenceManager.init(dbPath)
            KeywordResponseRepository.warmKeywordIndex()
            logger.info { "数据库已初始化：$dbPath" }
        } catch (e: Exception) {
            logger.error(e) { "数据库初始化失败：$dbPath" }
            throw e
        }

        eventBus.configureScope(this)
        var generatedAdminToken: String? = null
        val config = configStore.loadOrCreate(
            adminTokenProvider = { generateAdminToken().also { generatedAdminToken = it } },
            secretProvider = { generateAdminToken() },
            defaultConfigProvider = ::defaultMainConfig,
        )
        generatedAdminToken?.let { token ->
            logger.info {
                "Web 后台 Token 已自动生成：$token，请妥善保存；也可在主配置 webAdmin.token 中查看或修改"
            }
        }
        registerCoreListeners(config)

        val loadResult = pluginManager.loadAllPlugins()
        if (loadResult.failedPlugins.isNotEmpty()) {
            logger.warn { "部分插件加载失败：pluginIds=${loadResult.failedPlugins.keys.sorted()}" }
        }
        pluginManager.startAllPlugins()
        configStore.applyLegacyTemplates(templateCatalogService.describe().slots)

        val failedPluginIds = pluginManager.getAllPlugins()
            .filter { it.state == PluginState.FAILED }
            .map { it.descriptor.id }
            .sorted()
        if (failedPluginIds.isNotEmpty()) {
            logger.warn { "部分插件启动失败：pluginIds=$failedPluginIds" }
        }

        runBlocking { deliveryDispatcher.dispatchDue() }
        startAdminServer(config)

        pluginManager.enableSystemNotifications()
        noticeCommandBootstrapIfNeeded()
        logger.info { "主项目已启动，已加载插件=${loadResult.loadedPlugins}" }
    }

    /**
     * 还没有任何系统管理员时，在控制台打印一次性验证码，引导管理员完成认领。
     * 验证码只存在内存中：重启即重新生成，过期后需要后台重新生成或再次重启。
     */
    private fun noticeCommandBootstrapIfNeeded() {
        val snapshot = commandBootstrapService.snapshot()
        if (snapshot.status == CommandBootstrapStatus.CLAIMED) return
        if (snapshot.status != CommandBootstrapStatus.PENDING) {
            logger.warn {
                "命令系统未初始化：验证码已过期，请在后台「系统」页重新生成，或重启主程序。"
            }
            return
        }
        val expiresAt = snapshot.expiresAtEpochSeconds
            .takeIf { it > 0L }
            ?.let { java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime() }
            ?.withNano(0)
            ?.toString()
            .orEmpty()
        // 告警行不含验证码：后台「最近日志」只取 WARN/ERROR，避免验证码长期留在告警里。
        logger.warn {
            "命令系统未初始化：还没有任何系统管理员，验证码见下方控制台输出或后台「系统」页。"
        }
        logger.info {
            """
            |
            |============================================================
            | 请在 QQ 中【私聊】机器人发送验证码：${snapshot.code}
            | 有效期至 ${expiresAt.ifBlank { "10 分钟内" }}（共 ${CommandBootstrapService.CODE_TTL_MILLIS / 60_000} 分钟）
            | 过期后在后台「系统」页点「重新生成」，或重启程序
            |============================================================
            """.trimMargin()
        }
    }

    private fun registerCoreListeners(config: MainDynamicConfig) {
        DynamicImageCache.configure(
            sourceRoot = Paths.get(config.imageCache.sourceRoot),
            maxMemoryBytes = config.imageCache.memoryMaxBytes,
            maxMemoryEntries = config.imageCache.memoryMaxEntries,
            maxReadBytes = config.imageCache.maxImageBytes,
        )
        outboundMediaService = OutboundMediaService(configProvider = configStore::current)
        registerImageCleanupTask(config)
        deliveryDispatcher = DeliveryDispatcher(
            sinkProvider = { pluginManager.getMessageSinkPlugins() },
            configProvider = { configStore.current().delivery },
            routingConfigProvider = { configStore.current().messageRouting },
            outboundMediaService = outboundMediaService,
        )
        outboundMessageService = OutboundMessageService(
            onMessagesQueued = {
                deliveryDispatcher.dispatchDue()
            },
            sendNow = deliveryDispatcher::sendNow,
            sendAccountReply = deliveryDispatcher::sendAccountReply,
        )
        messageSinkRouteMonitor = MessageSinkRouteMonitor(
            sinkProvider = { pluginManager.getMessageSinkPlugins() },
            notificationConfigProvider = { configStore.current().notifications },
            eventBus = eventBus,
        )
        registerDeliveryDispatchTask(config)
        registerDeliveryCleanupTask(config)
        registerTransientMessageCleanupTask()
        registerIncomingTraceCleanupTask()
        registerMessageSinkRouteMonitorTask(config)
        sourceUpdateProcessor = SourceUpdateProcessor(
            configProvider = configStore::current,
            configService = configService,
            eventBus = eventBus,
            drawService = DefaultDynamicDrawService(
                configProvider = configStore::current,
                assetResolver = drawAssetRegistry,
            ),
            broadcastMessages = false,
            outboundMessageService = outboundMessageService,
            slotResolver = templateCatalogService::findSlot,
        )

        val linkParseProgressMessenger = DeliveryLinkParseProgressMessenger(
            publishMessage = outboundMessageService::publish,
            recallMessage = deliveryDispatcher::recallMessage,
        )
        val linkParseService = LinkParseService(
            dynamicDrawService = DefaultDynamicDrawService(configProvider = configStore::current, assetResolver = drawAssetRegistry),
            resolversProvider = { pluginManager.getLinkResolvers() },
            configProvider = configStore::current,
            videoDownloadersProvider = { pluginManager.getLinkVideoDownloaders() },
            publisherLookupResolver = { platformId -> pluginManager.findPublisherLookupPlugin(platformId) },
            previewRenderer = DefaultLinkPreviewRenderer(
                configProvider = configStore::current,
                drawService = DefaultDynamicDrawService(
                    configProvider = configStore::current,
                    assetResolver = drawAssetRegistry,
                ),
            ),
            onMessagesQueued = {
                deliveryDispatcher.dispatchDue()
            },
            outboundMessageService = outboundMessageService,
            progressMessenger = linkParseProgressMessenger,
            backgroundScope = this,
            slotResolver = templateCatalogService::findSlot,
        )
        val latestPublisherUpdateService = PublisherLatestUpdateService(
            providerResolver = pluginManager::findPublisherLatestUpdateProvider,
            sourceUpdatePublisher = sourceUpdatePublisher,
        )
        incomingMessagePipeline = IncomingMessagePipeline(
            configProvider = configStore::current,
            linkParseService = linkParseService,
            eventBus = eventBus,
            incomingConsumerDispatcher = pluginManager::dispatchIncomingMessageToConsumers,
            auditModeResolver = pluginManager::incomingAuditModeFor,
            incomingBotAccountSelector = incomingBotAccountSelector,
            commandBootstrapService = commandBootstrapService,
            pendingSelectionResolver = subscriptionSelectionComponent::resolveSelection,
            keywordResponseService = KeywordResponseService(outboundMessageService, keywordResponseMediaService, pluginManager::loadQuotedMessage),
        )

        listenerTokens += eventBus.subscribe(
            CommandListener(
                configProvider = configStore::current,
                linkParseService = linkParseService,
                latestPublisherUpdateService = latestPublisherUpdateService,
                publisherLookupResolver = { platformId -> pluginManager.findPublisherLookupPlugin(platformId) },
                publisherFollowResolver = { platformId -> pluginManager.findPublisherFollowPlugin(platformId) },
                publisherLoginResolver = { platformId -> pluginManager.findPublisherLoginProvider(platformId) },
                stopRequester = { reason -> requestStop(reason) },
                commandBootstrapService = commandBootstrapService,
                keywordMediaService = keywordResponseMediaService,
                subscriptionComponent = subscriptionSelectionComponent,
                configUpdater = configStore::update,
                configService = configService,
                commandRegistry = commandRegistry,
                eventBus = eventBus,
                incomingBotAccountSelector = incomingBotAccountSelector,
                outboundMessageService = outboundMessageService,
                pluginInfoProvider = pluginManager::getAllPlugins,
                mainTaskSnapshotProvider = taskScheduler::snapshots,
                pluginTaskInfoProvider = pluginManager::getPluginTasks,
                startedAtEpochMillis = startedAtEpochMillis,
                templateCatalogProvider = templateCatalogService::describe,
            ),
        )
        listenerTokens += eventBus.subscribe(
            LinkAutoParseListener(
                configProvider = configStore::current,
                linkParseService = linkParseService,
                eventBus = eventBus,
                progressMessenger = linkParseProgressMessenger,
                incomingBotAccountSelector = incomingBotAccountSelector,
            ),
        )
        listenerTokens += eventBus.subscribe(
            SystemNotificationService(
                configProvider = configStore::current,
                outboundMessageService = outboundMessageService,
            ),
        )

        listenerTokens += eventBus.subscribe(CommandResultOutboundListener(outboundMessageService))
    }

    private fun startAdminServer(config: MainDynamicConfig) {
        if (!config.webAdmin.enabled) return
        val server = AdminServer(
            config = config.webAdmin,
            pluginManager = pluginManager,
            configProvider = configStore::current,
            mainConfigUpdater = configStore::save,
            configService = configService,
            commandRegistry = commandRegistry,
            eventBus = eventBus,
            drawAssetRegistry = drawAssetRegistry,
            outboundMessageService = outboundMessageService,
            outboundMediaService = outboundMediaService,
            taskScheduler = taskScheduler,
            stopRequester = { reason -> requestStop(reason) },
            startedAtEpochMillis = startedAtEpochMillis,
            commandBootstrapService = commandBootstrapService,
            keywordResponseMediaService = keywordResponseMediaService,
            templateCatalogService = templateCatalogService,
        )
        try {
            server.start()
        } catch (error: Throwable) {
            if (error.isAddressAlreadyInUse()) {
                throw DynamicStartupException(webAdminPortOccupiedMessage(config.webAdmin), error)
            }
            throw error
        }
        adminServer = server
        logger.info { "管理后台已启动：http://${config.webAdmin.host}:${config.webAdmin.port}" }
    }

    private suspend fun resolvePrimaryMessageBotAccount(target: TargetAddress): String? {
        val routes = readyMessageSinkRoutes(target)
        if (routes.isEmpty()) return null

        val configuredPrimary = configStore.current()
            .messageRouting
            .policyFor(target.platformId.value)
            .primaryAccountId
            .trim()
            .takeIf { it.isNotBlank() }
        return configuredPrimary
            ?.takeIf { accountId -> routes.any { it.accountId == accountId } }
            ?: routes.first().accountId
    }

    private suspend fun resolveKnownMessageBotAccounts(target: TargetAddress): Set<String> {
        return readyMessageSinkRoutes(target)
            .mapTo(linkedSetOf()) { it.accountId }
    }

    private suspend fun readyMessageSinkRoutes(target: TargetAddress) =
        pluginManager.getMessageSinkPlugins()
            .flatMap { handle ->
                val sink = handle.instance as? AccountRoutedMessageSinkPlugin ?: return@flatMap emptyList()
                if (!sink.supportsTarget(target)) return@flatMap emptyList()
                runCatching { sink.listMessageSinkRoutes(target) }
                    .getOrElse { error ->
                        logger.debug(error) {
                            "消息主账号解析跳过消息出口：pluginId=${handle.info.descriptor.id}，target=${target.displayValue()}"
                        }
                        emptyList()
                    }
            }
            .filter { it.enabled && it.state == MessageSinkRouteState.READY }
            .filter { it.targetPlatformId == target.platformId }
            .sortedWith(compareBy({ it.transportId }, { it.accountId }, { it.routeId }))

    private fun generateAdminToken(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun defaultMainConfig(): MainDynamicConfig {
        val webAdminHost = System.getenv("DYNAMIC_BOT_WEB_ADMIN_HOST")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        return if (webAdminHost == null) {
            MainDynamicConfig()
        } else {
            MainDynamicConfig(webAdmin = WebAdminConfig(host = webAdminHost))
        }
    }

    private fun OutboundMessagePublishResult.failureMessage(): String {
        val reasons = sendResults.mapNotNull { result ->
            when (result) {
                is MessageSendResult.Failed -> result.reason
                is MessageSendResult.PartiallySent -> result.reason
                is MessageSendResult.Uncertain -> result.reason
                is MessageSendResult.Sent -> null
            }
        }.distinct()
        return reasons.joinToString("；").ifBlank { "消息发布未被接受" }
    }

    private class CommandResultOutboundListener(
        private val outboundMessageService: OutboundMessageService,
    ) : Listener<CommandResultEvent> {
        override suspend fun onMessage(event: CommandResultEvent) {
            val result = outboundMessageService.publish(
                OutboundMessagePublishRequest(
                    sourcePlugin = event.sourcePlugin,
                    targets = listOf(event.target.address),
                    batches = event.chain,
                    renderVariant = RENDER_VARIANT_COMMAND_RESULT,
                    kind = OutboundMessageKind.COMMAND_RESULT,
                    importance = MessageImportance.NORMAL,
                    recordPolicy = MessageRecordPolicy.Transient(retentionSeconds = COMMAND_RESULT_RETENTION_SECONDS),
                    replyToMessageId = event.inReplyTo,
                    correlationId = event.traceId,
                    deliveryPolicy = MessageDeliveryPolicy(requireActiveTarget = false),
                ),
            )
            if (!result.accepted) {
                logger.warn {
                    "命令回复发送失败：traceId=${event.inReplyTo}，target=${event.target.address.displayValue()}"
                }
            }
        }

        private companion object {
            private const val COMMAND_RESULT_RETENTION_SECONDS: Long = 7L * 24L * 60L * 60L
        }
    }

    private fun registerImageCleanupTask(config: MainDynamicConfig) {
        taskScheduler.start(
            TaskDefinition(
                id = "main-image-cleanup",
                name = "缓存清理",
                description = "按配置清理原图、渲染图和视频缓存，并清空内存图片缓存。",
                schedule = TaskSchedule.Cron(config.imageCache.cleanupCron),
                action = {
                    val current = configStore.current()
                    val imageCacheConfig = current.imageCache
                    val videoDownloadConfig = current.linkParsing.videoDownload
                    val cleaner = ImageFileCleaner()
                    if (imageCacheConfig.sourceCleanup.enabled) {
                        val result = cleaner.clean(
                            Paths.get(imageCacheConfig.sourceRoot),
                            imageCacheConfig.sourceCleanup.maxIdleDays,
                        )
                        if (result.deletedFiles > 0) {
                            logger.info { "原图缓存已清理：文件=${result.deletedFiles}，字节=${result.deletedBytes}" }
                        } else {
                            logger.debug { "原图缓存无需清理" }
                        }
                    }
                    if (imageCacheConfig.renderedCleanup.enabled) {
                        val result = cleaner.clean(
                            Paths.get(imageCacheConfig.renderedRoot),
                            imageCacheConfig.renderedCleanup.maxIdleDays,
                        )
                        if (result.deletedFiles > 0) {
                            logger.info { "渲染图缓存已清理：文件=${result.deletedFiles}，字节=${result.deletedBytes}" }
                        } else {
                            logger.debug { "渲染图缓存无需清理" }
                        }
                    }
                    if (videoDownloadConfig.cacheRoot.isNotBlank()) {
                        val result = cleaner.clean(
                            Paths.get(videoDownloadConfig.cacheRoot),
                            videoDownloadConfig.cleanupMaxIdleDays,
                        )
                        if (result.deletedFiles > 0) {
                            logger.info { "视频缓存已清理：文件=${result.deletedFiles}，字节=${result.deletedBytes}" }
                        } else {
                            logger.debug { "视频缓存无需清理" }
                        }
                    }
                    val expiredOverrides = keywordResponseMediaService.cleanup()
                    val expiredKeywordEvents = KeywordResponseRepository.pruneHandledMessages(System.currentTimeMillis() / 1000 - 7L * 24 * 60 * 60)
                    if (expiredOverrides > 0 || expiredKeywordEvents > 0) {
                        logger.info { "关键词记录已清理：过期覆盖=$expiredOverrides，去重记录=$expiredKeywordEvents" }
                    }
                    DynamicImageCache.clearMemory()
                },
            ),
        )
    }

    private fun registerDeliveryDispatchTask(config: MainDynamicConfig) {
        taskScheduler.start(
            TaskDefinition(
                id = "main-delivery-dispatch",
                name = "消息投递调度",
                description = "扫描待投递消息，执行发送与失败重试。",
                schedule = TaskSchedule.FixedDelay(
                    delay = config.delivery.retryDelaySeconds.seconds,
                    runImmediately = true,
                ),
                action = {
                    deliveryDispatcher.dispatchDue()
                },
            ),
        )
    }

    private fun registerDeliveryCleanupTask(config: MainDynamicConfig) {
        taskScheduler.start(
            TaskDefinition(
                id = "main-delivery-cleanup",
                name = "消息记录清理",
                description = "按保留天数清理历史投递记录和消息内容。",
                schedule = TaskSchedule.Cron(config.delivery.cleanupCron),
                action = {
                    val cutoff = System.currentTimeMillis() / 1000 -
                        config.delivery.historyRetentionDays.coerceAtLeast(0) * 24 * 60 * 60
                    val result = MessageDeliveryRepository.cleanupHistory(cutoffEpochSeconds = cutoff)
                    val deletedSnapshots = SourceUpdateSnapshotRepository.cleanupOrphaned(cutoffEpochSeconds = cutoff)
                    if (result.deletedDeliveries > 0 || result.deletedMessages > 0) {
                        logger.info {
                            "消息记录已清理：投递=${result.deletedDeliveries}，消息=${result.deletedMessages}，来源快照=$deletedSnapshots"
                        }
                    } else if (deletedSnapshots > 0) {
                        logger.info { "来源更新快照已清理：数量=$deletedSnapshots" }
                    } else {
                        logger.debug { "消息记录无需清理" }
                    }
                },
            ),
        )
    }

    private fun registerTransientMessageCleanupTask() {
        taskScheduler.start(
            TaskDefinition(
                id = "main-transient-message-cleanup",
                name = "临时消息清理",
                description = "按出站记录策略清理已过保留期的临时消息和回执。",
                schedule = TaskSchedule.FixedDelay(
                    delay = TRANSIENT_MESSAGE_CLEANUP_INTERVAL_SECONDS.seconds,
                    runImmediately = false,
                ),
                action = {
                    val result = MessageDeliveryRepository.cleanupTransientMessages(
                        nowEpochSeconds = System.currentTimeMillis() / 1000,
                    )
                    if (result.deletedDeliveries > 0 || result.deletedMessages > 0) {
                        logger.info {
                            "临时消息已清理：投递=${result.deletedDeliveries}，消息=${result.deletedMessages}"
                        }
                    } else {
                        logger.debug { "临时消息无需清理" }
                    }
                },
            ),
        )
    }

    private fun registerIncomingTraceCleanupTask() {
        taskScheduler.start(
            TaskDefinition(
                id = "main-incoming-trace-cleanup",
                name = "入站追踪清理",
                description = "清理已过保留期的入站 TRACE 记录和处理轨迹。",
                schedule = TaskSchedule.FixedDelay(
                    delay = INCOMING_TRACE_CLEANUP_INTERVAL_SECONDS.seconds,
                    runImmediately = false,
                ),
                action = {
                    val result = IncomingMessageAuditRepository.cleanupExpiredTrace(
                        nowEpochSeconds = System.currentTimeMillis() / 1000,
                    )
                    if (result.deletedMessages > 0 || result.deletedProcessingRecords > 0) {
                        logger.info {
                            "入站追踪记录已清理：消息=${result.deletedMessages}，处理=${result.deletedProcessingRecords}"
                        }
                    } else {
                        logger.debug { "入站追踪记录无需清理" }
                    }
                },
            ),
        )
    }

    private fun registerMessageSinkRouteMonitorTask(config: MainDynamicConfig) {
        taskScheduler.start(
            TaskDefinition(
                id = "main-message-sink-route-monitor",
                name = "消息出口监控",
                description = "定期检查消息出口账号路线状态，发现运行期异常时触发系统通知。",
                schedule = TaskSchedule.FixedDelay(
                    delay = config.notifications.routeMonitorIntervalSeconds.seconds,
                    runImmediately = false,
                ),
                action = {
                    messageSinkRouteMonitor.scan()
                },
            ),
        )
    }

    public fun requestStop(reason: String) {
        Thread(
            {
                logger.info { "收到停止请求：$reason" }
                runCatching { Thread.sleep(500) }
                shutdown()
            },
            "dynamic-application-stop",
        ).start()
    }

    public fun shutdown() {
        if (!shutdownStarted.compareAndSet(false, true)) return
        try {
            val currentAdminServer = adminServer
            adminServer = null
            shutdownStep("管理后台") {
                currentAdminServer?.stop()
            }

            shutdownStep("事件监听器") {
                listenerTokens.forEach { token ->
                    runCatching {
                        eventBus.unsubscribe(token)
                    }.onFailure { error ->
                        logger.warn(error) { "事件监听器取消订阅失败，继续关闭：token=$token" }
                    }
                }
                listenerTokens.clear()
            }

            shutdownStep("任务调度器") {
                runBlocking {
                    taskScheduler.shutdown()
                }
            }
            shutdownStep("插件管理器") {
                pluginManager.shutdown()
            }
            shutdownStep("事件总线") {
                eventBus.shutdown()
            }
            shutdownStep("主协程") {
                job.cancel("应用关闭")
            }
            logger.info { "应用已关闭" }
        } finally {
            runCatching {
                shutdownCallback?.invoke()
            }.onFailure { error ->
                logger.warn(error) { "应用关闭回调执行失败" }
            }
        }
    }

    private fun shutdownStep(name: String, action: () -> Unit) {
        runCatching(action).onFailure { error ->
            logger.warn(error) { "应用关闭步骤失败，继续关闭：$name" }
        }
    }
}

internal fun PluginMessagePublishOptions.toDeliveryPolicy(
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000,
): MessageDeliveryPolicy {
    val expiresAt = expiresInSeconds?.let { seconds ->
        if (seconds > Long.MAX_VALUE - nowEpochSeconds) Long.MAX_VALUE else nowEpochSeconds + seconds
    } ?: (recordPolicy as? MessageRecordPolicy.Transient)?.let { policy ->
        if (policy.retentionSeconds > Long.MAX_VALUE - nowEpochSeconds) {
            Long.MAX_VALUE
        } else {
            nowEpochSeconds + policy.retentionSeconds
        }
    }
    return MessageDeliveryPolicy(
        retry = retry ?: recordPolicy.retry,
        expiresAtEpochSeconds = expiresAt,
        requireActiveTarget = true,
    )
}
