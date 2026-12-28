package top.colter.dynamic.draw.layout

import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.layout.default.orderDynamicBlocksForLayout
import top.colter.dynamic.draw.layout.default.statusLabel
import top.colter.dynamic.draw.layout.default.toDurationText
import top.colter.dynamic.util.formatMetricInfo

internal fun SourcePayload.asLayoutBody(includeLiveStatus: Boolean = false): DynamicPayload = when (this) {
    is DynamicPayload -> copy(blocks = orderDynamicBlocksForLayout(blocks))
    is LivePayload -> {
        val card = DynamicMediaCard(
            kind = DynamicMediaCardKind.LIVE,
            title = title.ifBlank { "直播" },
            description = area.orEmpty(),
            cover = cover,
            badge = statusLabel().takeIf { cover != null || includeLiveStatus },
            info = metrics.formatMetricInfo(),
            metrics = metrics,
        )
        DynamicPayload(blocks = listOf(MediaCardBlock(card, MediaCardStyle.LARGE)))
    }
}

// 转发末尾的预约也可以作为整张动态的底栏。中途出现的附件保留在原位置。
internal fun DynamicPayload.trailingCard(): MediaCardBlock? = when (val last = blocks.lastOrNull()) {
    is MediaCardBlock -> last
    is RepostBlock -> (last.embedded?.payload as? DynamicPayload)?.visibleLayoutBody(repost = true)?.trailingCard()
    else -> null
}

internal const val SUMMARY_SEPARATOR = "   ·   "

internal fun DynamicMediaCard.summaryFields(): List<String> {
    val counts = metricSummary()
    return listOfNotNull(durationSeconds?.toDurationText(), counts.takeIf { it.isNotBlank() && it != badge }).distinct()
}

internal fun DynamicMediaCard.metricSummary(): String =
    info?.trim()?.takeIf { it.isNotEmpty() } ?: metrics.formatMetricInfo(limit = 3)

internal const val RESERVATION_PREFIX = "直播预约："

// 只提取独占首行的明确日期时间，保留年份、其他描述及状态文本。
private val scheduledTime = Regex("""((?:\d{4}-)?(?:0[1-9]|1[0-2])-(?:0[1-9]|[12]\d|3[01]))\s+([01]\d:[0-5]\d|2[0-3]:[0-5]\d)(?:\s+(直播|开播|发布))?""")

internal fun MediaCardBlock.schedule(): MatchResult? {
    if (style != MediaCardStyle.MINI || card.cover != null) return null
    val first = card.description.lineSequence().firstOrNull(String::isNotBlank) ?: return null
    return scheduledTime.matchEntire(first.trim())
}

internal data class TicketDetails(val description: String, val summary: String)

internal val reservationCount = Regex("""\d+(?:\.\d+)?[万亿]?\s*人预约""")
private val durationField = Regex("""\d{1,6}(?::[0-5]\d){1,2}""")

private fun String.matchesDuration(seconds: Long?): Boolean {
    if (seconds == null || !durationField.matches(this)) return false
    return split(':').fold(0L) { total, part -> total * 60 + part.toLong() } == seconds
}

internal fun MediaCardBlock.ticketDetails(
    schedule: MatchResult? = schedule(),
    summaryOnCover: Boolean = style == MediaCardStyle.LARGE && card.cover != null,
): TicketDetails {
    val lines = card.description.lineSequence().map(String::trim).filter(String::isNotEmpty)
        .drop(if (schedule == null) 0 else 1).toList()
    val reserved = if (style == MediaCardStyle.MINI && card.cover == null) {
        lines.lastOrNull(reservationCount::matches)
    } else null
    val fields = card.summaryFields()
    // 只移除独立字段，保留正文中的时间和链接路径。长链接卡的统计和附加视频时长都可能混在同一行。
    val metadata = fields.flatMap { it.split(" / ") }.toSet()
    val description = lines.filterNot { it == reserved || it == card.badge }
        .map { line ->
            line.split(" / ").filterNot { it in metadata || it.matchesDuration(card.durationSeconds) }
                .joinToString(" / ")
        }
        .filter(String::isNotEmpty)
        .joinToString("\n")
    val summary = if (summaryOnCover) {
        ""
    } else {
        (listOfNotNull(reserved) + fields).distinct().joinToString(SUMMARY_SEPARATOR)
    }
    return TicketDetails(description, summary)
}
