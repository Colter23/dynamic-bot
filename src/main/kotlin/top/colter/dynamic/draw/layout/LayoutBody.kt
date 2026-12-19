package top.colter.dynamic.draw.layout

import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.layout.default.hasVisibleContent

internal fun SourcePayload.visibleLayoutBody(repost: Boolean = false): DynamicPayload {
    val body = asLayoutBody()
    val visible = body.blocks.filter { block ->
        when (block) {
            is TextBlock -> block.content.nodes.any { it.hasVisibleContent() }
            is ImageGridBlock -> block.images.isNotEmpty()
            else -> true
        }
    }
    if (visible.isNotEmpty() || !body.title.isNullOrBlank()) return body.copy(blocks = visible)

    val message = body.labels.filter { it.kind == DynamicLabelKind.WARNING }
        .map { it.text.trim() }.filter(String::isNotEmpty).distinct().joinToString("\n")
        .ifBlank { if (repost) "原动态暂不可用" else "动态暂不可用" }
    return body.copy(blocks = listOf(TextBlock(DynamicContent.text(message))))
}

// 有的平台会在转发原文之前放置媒体卡。分类时以外层转发为准，忽略附加卡片。
internal fun DynamicPayload.primaryBlock(): DynamicBlock? {
    val body = blocks.filter { it.role == DynamicBlockRole.BODY }
    return body.firstOrNull { it is RepostBlock } ?: body.firstOrNull { it !is TextBlock }
}
