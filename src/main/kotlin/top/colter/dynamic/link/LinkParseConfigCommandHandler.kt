package top.colter.dynamic.link

import top.colter.dynamic.LinkParseTriggerMode
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.command.CommandExecutionResult
import top.colter.dynamic.core.command.CommandHandler
import top.colter.dynamic.core.command.CommandInvocation
import top.colter.dynamic.core.command.CommandSpec
import top.colter.dynamic.core.data.CommandRole
import top.colter.dynamic.repository.LinkParseTargetConfigRepository
import top.colter.dynamic.util.displayValue

internal object LinkParseConfigCommandHandler {
    fun handlers(
        configProvider: () -> MainDynamicConfig,
        commandPrefixProvider: () -> String,
    ): List<CommandHandler> = listOf(
        LinkParseStatusCommandHandler(configProvider, commandPrefixProvider),
        LinkParseSetCommandHandler(commandPrefixProvider),
        LinkParseClearCommandHandler(commandPrefixProvider),
    )
}

private class LinkParseStatusCommandHandler(
    private val configProvider: () -> MainDynamicConfig,
    private val commandPrefixProvider: () -> String,
) : CommandHandler {
    override val spec: CommandSpec = CommandSpec(
        path = listOf("link"),
        aliases = listOf(listOf("link", "status"), listOf("链接"), listOf("链接", "状态")),
        description = "查看当前会话的链接解析触发方式",
        usage = "link",
        requiredRole = CommandRole.USER,
        category = "链接",
    )

    override suspend fun handle(invocation: CommandInvocation): CommandExecutionResult {
        if (invocation.args.isNotEmpty()) return failedUsage()
        val config = configProvider().linkParsing
        val targetConfig = LinkParseTargetConfigRepository.findEffectiveByAddress(invocation.context.target)
        val activeMode = targetConfig?.triggerMode ?: config.fallbackTriggerMode
        val source = if (targetConfig?.triggerMode == null) "全局回退" else "当前会话配置"
        val progress = config.progressReply
        val lines = buildList {
            add("自动链接解析：${enabledText(config.autoParseEnabled)}")
            add("当前会话触发方式：${activeMode.label()}（$source）")
            add("全局回退触发方式：${config.fallbackTriggerMode.label()}")
            if (targetConfig != null && targetConfig.platformTriggerModes.isNotEmpty()) {
                val overrides = targetConfig.platformTriggerModes.entries.joinToString("，") { (platform, mode) ->
                    "$platform=${mode.label()}"
                }
                add("按插件覆盖：$overrides")
            }
            add("解析中提示：${progress.text.ifBlank { "关闭" }}")
            add("完成后撤回提示：${enabledText(progress.recallOnComplete)}")
            add("当前会话目标：${invocation.context.target.displayValue()}")
        }
        return CommandExecutionResult.success(lines.joinToString("\n"))
    }

    private fun failedUsage(): CommandExecutionResult {
        return CommandExecutionResult.failed("用法：${commandPrefixProvider()} ${spec.usage}")
    }
}

private class LinkParseSetCommandHandler(
    private val commandPrefixProvider: () -> String,
) : CommandHandler {
    override val spec: CommandSpec = CommandSpec(
        path = listOf("link", "set"),
        aliases = listOf(listOf("链接", "设置")),
        description = "设置当前会话的链接解析触发方式",
        usage = "link set [平台] <off|mention|always|inherit>",
        requiredRole = CommandRole.MANAGER,
        category = "链接",
    )

    override suspend fun handle(invocation: CommandInvocation): CommandExecutionResult {
        return when (invocation.args.size) {
            1 -> {
                val rawMode = invocation.args.single()
                if (isInheritToken(rawMode)) {
                    val removed = LinkParseTargetConfigRepository.clearDefaultTriggerMode(invocation.context.target)
                    val message = if (removed) {
                        "已清除当前会话默认链接解析配置，未单独设置的插件将使用全局回退触发方式"
                    } else {
                        "当前会话默认触发方式已使用全局回退"
                    }
                    return CommandExecutionResult.success(message)
                }
                val mode = parseMode(rawMode)
                    ?: return CommandExecutionResult.failed("未知触发方式：$rawMode，可用：off、mention、always、inherit")
                val result = LinkParseTargetConfigRepository.upsert(
                    address = invocation.context.target,
                    triggerMode = mode,
                    updatedBy = invocation.context.senderId,
                )
                val state = when {
                    result.created -> "已创建"
                    result.updated -> "已更新"
                    else -> "未变化"
                }
                CommandExecutionResult.success("链接解析触发方式$state：${mode.label()}")
            }
            2 -> {
                val platformId = normalizeLinkParseResolverPlatformId(invocation.args[0])
                if (platformId.isBlank()) return failedUsage()
                val rawMode = invocation.args[1]
                if (isInheritToken(rawMode) || rawMode.equals("clear", ignoreCase = true) || rawMode.equals("reset", ignoreCase = true)) {
                    val removed = LinkParseTargetConfigRepository.deletePlatformTriggerMode(invocation.context.target, platformId)
                    val message = if (removed) {
                        "已清除当前会话 $platformId 的链接解析规则，后续跟随当前会话默认触发方式"
                    } else {
                        "当前会话未单独配置 $platformId 的链接解析规则"
                    }
                    return CommandExecutionResult.success(message)
                }
                val mode = parseMode(rawMode)
                    ?: return CommandExecutionResult.failed("未知触发方式：$rawMode，可用：off、mention、always、inherit")
                val result = LinkParseTargetConfigRepository.upsertPlatformTriggerMode(
                    address = invocation.context.target,
                    resolverPlatformId = platformId,
                    triggerMode = mode,
                    updatedBy = invocation.context.senderId,
                )
                val state = when {
                    result.created -> "已创建"
                    result.updated -> "已更新"
                    else -> "未变化"
                }
                CommandExecutionResult.success("链接解析触发方式（$platformId）$state：${mode.label()}")
            }
            else -> failedUsage()
        }
    }

    private fun failedUsage(): CommandExecutionResult {
        return CommandExecutionResult.failed("用法：${commandPrefixProvider()} ${spec.usage}")
    }
}

private class LinkParseClearCommandHandler(
    private val commandPrefixProvider: () -> String,
) : CommandHandler {
    override val spec: CommandSpec = CommandSpec(
        path = listOf("link", "clear"),
        aliases = listOf(listOf("链接", "清除")),
        description = "清除当前会话的链接解析配置",
        usage = "link clear [平台]",
        requiredRole = CommandRole.MANAGER,
        category = "链接",
    )

    override suspend fun handle(invocation: CommandInvocation): CommandExecutionResult {
        return when (invocation.args.size) {
            0 -> {
                val removed = LinkParseTargetConfigRepository.deleteByAddress(invocation.context.target)
                val message = if (removed) {
                    "已清除当前会话链接解析配置，后续使用全局回退触发方式"
                } else {
                    "当前会话没有单独的链接解析配置"
                }
                CommandExecutionResult.success(message)
            }
            1 -> {
                val platformId = normalizeLinkParseResolverPlatformId(invocation.args.single())
                if (platformId.isBlank()) return failedUsage()
                val removed = LinkParseTargetConfigRepository.deletePlatformTriggerMode(invocation.context.target, platformId)
                val message = if (removed) {
                    "已清除当前会话 $platformId 的链接解析规则，后续跟随当前会话默认触发方式"
                } else {
                    "当前会话未单独配置 $platformId 的链接解析规则"
                }
                CommandExecutionResult.success(message)
            }
            else -> failedUsage()
        }
    }

    private fun failedUsage(): CommandExecutionResult {
        return CommandExecutionResult.failed("用法：${commandPrefixProvider()} ${spec.usage}")
    }
}

private fun isInheritToken(value: String): Boolean {
    return when (value.lowercase()) {
        "inherit", "default", "fallback" -> true
        else -> false
    }
}

private fun parseMode(value: String): LinkParseTriggerMode? {
    return when (value.lowercase()) {
        "off", "disabled", "disable", "none" -> LinkParseTriggerMode.DISABLED
        "mention", "at" -> LinkParseTriggerMode.MENTION_ONLY
        "always", "on" -> LinkParseTriggerMode.ALWAYS
        else -> null
    }
}

private fun LinkParseTriggerMode.label(): String {
    return when (this) {
        LinkParseTriggerMode.DISABLED -> "不解析"
        LinkParseTriggerMode.MENTION_ONLY -> "必须 @bot 才解析"
        LinkParseTriggerMode.ALWAYS -> "匹配到链接就解析"
    }
}

private fun enabledText(enabled: Boolean): String = if (enabled) "开启" else "关闭"
