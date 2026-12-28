package top.colter.dynamic.draw.layout.starletter

import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.DynamicMediaCard
import top.colter.dynamic.core.data.DynamicMediaCardKind
import top.colter.dynamic.core.data.MediaCardBlock
import top.colter.dynamic.core.data.MediaCardStyle
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.layout.default.component.MediaLabelText
import top.colter.dynamic.draw.layout.default.playIcon
import top.colter.dynamic.draw.layout.InlineQrCode
import top.colter.dynamic.draw.layout.RESERVATION_PREFIX
import top.colter.dynamic.draw.layout.SUMMARY_SEPARATOR
import top.colter.dynamic.draw.layout.TicketDetails
import top.colter.dynamic.draw.layout.reservationCount
import top.colter.dynamic.draw.layout.schedule
import top.colter.dynamic.draw.layout.summaryFields
import top.colter.dynamic.draw.layout.ticketDetails
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Ratio
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal class LetterMedia(val block: MediaCardBlock, config: DrawConfig) {
    val cover = block.card.cover?.takeIf { it.uri.isNotBlank() }?.let(config.imageResolver::imageOrNull)
    val largeCover = cover?.takeIf { block.style == MediaCardStyle.LARGE }
    val schedule = block.schedule()
}

internal fun Layout.letterCover(card: DynamicMediaCard, cover: Image, config: DrawConfig, gap: Dp) {
    val theme = config.theme
    Box(Modifier().fillMaxWidth().margin(top = gap)) {
        Image(cover, ratio = card.coverRatio ?: Ratio.COVER_1, modifier = Modifier().fillMaxWidth().radius(24.dp))
        val badge = card.badge
        if (!badge.isNullOrBlank()) {
            Row(
                modifier = Modifier()
                    .padding(left = 18.dp, bottom = 10.dp, right = 6.dp)
                    .background(theme.paperColor)
                    .radius(listOf(0.dp, 0.dp, 0.dp, 22.dp)),
                alignment = LayoutAlignment.RIGHT_TOP,
            ) {
                if (card.kind == DynamicMediaCardKind.VIDEO) playIcon(theme.linkColor)
                MediaLabelText(badge, 30.dp, 45.dp, theme.linkColor, 320.dp)
            }
        }
        val summary = card.summaryFields().joinToString(SUMMARY_SEPARATOR)
        if (summary.isNotBlank()) {
            Box(
                modifier = Modifier().margin(left = 22.dp, bottom = 16.dp).padding(horizontal = 18.dp)
                    .background(Color.makeRGB(43, 35, 58).withAlpha(0.91f)).radius(15.dp),
                alignment = LayoutAlignment.LEFT_BOTTOM,
            ) {
                MediaLabelText(summary, 28.dp, 54.dp, Color.WHITE, maxWidth = 660.dp)
            }
        }
    }
}

private fun String.oneLine(): String = lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" ")

internal fun LetterMedia.compactDetails(): TicketDetails {
    val details = block.ticketDetails(schedule, summaryOnCover = largeCover != null)
    if (schedule == null) return details.copy(description = details.description.oneLine(), summary = details.summary.oneLine())

    // 预约可能同时提供简写和精确人数，保留一份。奖品明细仅在原动态中展开。
    val fields = (details.summary.split(SUMMARY_SEPARATOR) + details.description.lines()).filter { it.isNotBlank() }
    val counts = fields.filter(reservationCount::matches)
    val count = counts.firstOrNull { '万' !in it && '亿' !in it } ?: counts.firstOrNull()
    val extras = fields.filterNot(reservationCount::matches).map {
        if (it.startsWith("预约有奖：") || it.startsWith("预约有奖:")) "预约有奖" else it
    }
    val caption = (listOfNotNull(count) + extras).distinct().joinToString("  ·  ")
    return TicketDetails(caption, "")
}

internal fun Layout.letterTicket(
    media: LetterMedia,
    config: DrawConfig,
    code: InlineQrCode?,
    statusInHeader: Boolean = false,
) {
    val block = media.block
    val schedule = media.schedule
    val card = block.card
    val theme = config.theme
    val large = block.style == MediaCardStyle.LARGE
    val thumbnail = if (large) null else media.cover
    val details = media.compactDetails()
    val title = if (schedule != null) {
        card.title.removePrefix(RESERVATION_PREFIX).trim().ifBlank { card.title }
    } else card.title
    Row(Modifier().fillMaxWidth().padding(horizontal = 10.dp)) {
        if (thumbnail != null) {
            Image(
                image = thumbnail,
                ratio = card.coverRatio ?: Ratio.COVER_2,
                alignment = LayoutAlignment.LEFT,
                modifier = Modifier()
                    .width(if (block.style == MediaCardStyle.SMALL) 184.dp else 150.dp)
                    .maxHeight(220.dp)
                    .radius(18.dp)
                    .margin(right = 25.dp),
            )
        } else if (schedule != null) {
            val (date, time, event) = schedule.destructured
            letterTime(date, time, event, theme)
        }
        Column(Modifier().fillWidth(), alignment = LayoutAlignment.LEFT) {
            Text(
                text = title.oneLine(),
                color = theme.textColor,
                fontSize = when {
                    large -> 35.dp
                    schedule != null && code != null && code.side > 210.px -> 31.dp
                    else -> 34.dp
                },
                textEmphasis = TextEmphasis(1.25f.dp),
                maxLinesCount = 2,
                modifier = Modifier().fillMaxWidth(),
            )
            val badge = card.badge?.takeIf { media.largeCover == null && !statusInHeader && it.isNotBlank() }
            val caption = details.description.ifEmpty { details.summary }
            if (caption.isNotEmpty() || badge != null) {
                Row(Modifier().fillMaxWidth().margin(top = 6.dp)) {
                    if (caption.isNotEmpty()) {
                        Text(
                            text = caption,
                            color = theme.secondaryTextColor,
                            fontSize = 26.dp,
                            maxLinesCount = if (schedule != null) 1 else 2,
                            modifier = Modifier().fillWidth(),
                        )
                    }
                    if (badge != null) {
                        Text(badge, theme.linkColor, 26.dp, modifier = Modifier().maxWidth(155.dp).margin(left = 12.dp))
                    }
                }
            }
            if (details.description.isNotEmpty() && details.summary.isNotEmpty()) {
                Text(
                    text = details.summary,
                    color = theme.secondaryTextColor,
                    fontSize = 26.dp,
                    maxLinesCount = 2,
                    modifier = Modifier().fillMaxWidth().margin(top = 6.dp),
                )
            }
        }
        if (code != null) drawLetterCode(code, theme)
    }
}

private fun Layout.letterTime(date: String, time: String, event: String, theme: DrawTheme) {
    Column(Modifier().width(165.dp), alignment = LayoutAlignment.LEFT) {
        Text(time, theme.linkColor, 49.dp, textEmphasis = TextEmphasis(1.5f.dp))
        val label = listOf(date.replace('-', '.'), event).filter(String::isNotEmpty).joinToString("  ")
        Text(label, theme.mutedTextColor, 24.dp, maxLinesCount = 2)
    }
    Box(
        modifier = Modifier().width(2.dp).height(88.dp).margin(right = 22.dp)
            .background(theme.mutedTextColor.withAlpha(0.35f)),
        alignment = LayoutAlignment.LEFT,
    )
}
