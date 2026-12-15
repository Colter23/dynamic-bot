package top.colter.dynamic.command

import top.colter.dynamic.core.command.CommandExecutionResult
import top.colter.dynamic.core.command.CommandHandler
import top.colter.dynamic.core.command.CommandInvocation
import top.colter.dynamic.core.command.CommandSpec
import top.colter.dynamic.core.data.CommandRole
import top.colter.dynamic.media.KeywordResponseMediaService

private const val FORGET = "forget"
private const val FORGET_ALIAS = "忘记"

internal fun isKeywordForgetCommand(name: String?): Boolean = name == FORGET || name == FORGET_ALIAS

internal class ForgetKeywordCommandHandler(
    private val mediaService: KeywordResponseMediaService,
    private val commandPrefixProvider: () -> String,
) : CommandHandler {
    override val spec: CommandSpec = CommandSpec(
        path = listOf(FORGET),
        aliases = listOf(listOf(FORGET_ALIAS)),
        description = "清除当前会话的关键词覆盖，恢复后台默认内容",
        usage = "忘记 <关键词>",
        requiredRole = CommandRole.ADMIN,
        category = "内容",
    )

    override suspend fun handle(invocation: CommandInvocation): CommandExecutionResult {
        if (!invocation.role.satisfies(CommandRole.ADMIN)) return CommandExecutionResult.rejected("只有项目管理员可以清除关键词覆盖。")
        val prefix = commandPrefixProvider()
        val keyword = invocation.keywordArgument(prefix)
        if (keyword.isBlank()) return CommandExecutionResult.failed("用法：$prefix 忘记 <关键词>")
        val cleared = mediaService.clearOverride(keyword, invocation.context.target)
            ?: return CommandExecutionResult.failed("当前会话未配置关键词：$keyword")
        return CommandExecutionResult.success(
            if (cleared) "已清除「$keyword」的当前会话覆盖。" else "当前会话没有「$keyword」的覆盖内容。",
        )
    }
}

private fun CommandInvocation.keywordArgument(prefix: String): String = rawText.trim()
    .removePrefix(prefix.trim()).trimStart().dropWhile { !it.isWhitespace() }.trim()
