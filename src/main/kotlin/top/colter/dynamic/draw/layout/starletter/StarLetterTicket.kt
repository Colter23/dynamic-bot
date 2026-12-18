package top.colter.dynamic.draw.layout.starletter

import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PathBuilder
import top.colter.dynamic.core.data.DynamicMediaCard
import top.colter.dynamic.core.data.DynamicMediaCardKind
import top.colter.dynamic.core.data.MediaCardBlock
import top.colter.dynamic.core.data.MediaCardStyle
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.layout.default.component.MediaLabelText
import top.colter.dynamic.draw.layout.RESERVATION_PREFIX
import top.colter.dynamic.draw.layout.SUMMARY_SEPARATOR
import top.colter.dynamic.draw.layout.drawInlineQrCode
import top.colter.dynamic.draw.layout.summaryFields
import top.colter.dynamic.draw.layout.ticketDetails
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Ratio
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal fun Layout.letterCover(card: DynamicMediaCard, config: DrawConfig, gap: Dp) {
    val cover = card.cover?.let(config::image) ?: return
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

private fun Layout.playIcon(color: Int) {
    Canvas(Modifier().width(22.dp).height(25.dp).margin(right = 12.dp), LayoutAlignment.LEFT) { rect ->
        Paint().use { paint ->
            paint.isAntiAlias = true
            paint.color = color
            PathBuilder().use { path ->
                path.moveTo(rect.left, rect.top)
                    .lineTo(rect.right, rect.top + rect.height / 2)
                    .lineTo(rect.left, rect.bottom)
                    .closePath()
                path.detach().use { drawPath(it, paint) }
            }
        }
    }
}

internal fun Layout.letterTicket(
    block: MediaCardBlock,
    schedule: MatchResult?,
    config: DrawConfig,
    code: Image?,
) {
    val card = block.card
    val theme = config.theme
    val large = block.style == MediaCardStyle.LARGE
    val hasCover = large && card.cover != null
    val thumbnail = if (large) null else card.cover?.let(config::image)
    val details = block.ticketDetails(schedule)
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
                    .width(if (block.style == MediaCardStyle.SMALL) 214.dp else 150.dp)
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
                text = title,
                color = theme.textColor,
                fontSize = if (large) 43.dp else 38.dp,
                textEmphasis = TextEmphasis(1.4f.dp),
                maxLinesCount = 2,
                modifier = Modifier().fillMaxWidth(),
            )
            val badge = card.badge?.takeIf { !hasCover && it.isNotBlank() }
            val caption = details.description.ifEmpty { details.summary }
            if (caption.isNotEmpty() || badge != null) {
                Row(Modifier().fillMaxWidth().margin(top = 10.dp)) {
                    if (caption.isNotEmpty()) {
                        Text(
                            text = caption,
                            color = theme.secondaryTextColor,
                            fontSize = 29.dp,
                            maxLinesCount = 3,
                            modifier = Modifier().fillWidth(),
                        )
                    }
                    if (badge != null) {
                        Text(badge, theme.linkColor, 29.dp, modifier = Modifier().maxWidth(175.dp).margin(left = 16.dp))
                    }
                }
            }
            if (details.description.isNotEmpty() && details.summary.isNotEmpty()) {
                Text(
                    text = details.summary,
                    color = theme.secondaryTextColor,
                    fontSize = 28.dp,
                    maxLinesCount = 3,
                    modifier = Modifier().fillMaxWidth().margin(top = 8.dp),
                )
            }
        }
        if (code != null) drawInlineQrCode(code)
    }
}

private fun Layout.letterTime(date: String, time: String, event: String, theme: DrawTheme) {
    Column(Modifier().width(193.dp), alignment = LayoutAlignment.LEFT) {
        Text(time, theme.linkColor, 56.dp, textEmphasis = TextEmphasis(1.7f.dp))
        val label = listOf(date.replace('-', '.'), event).filter(String::isNotEmpty).joinToString("  ")
        Text(label, theme.mutedTextColor, 26.dp, maxLinesCount = 2)
    }
    Box(
        modifier = Modifier().width(2.dp).height(108.dp).margin(right = 30.dp)
            .background(theme.mutedTextColor.withAlpha(0.35f)),
        alignment = LayoutAlignment.LEFT,
    )
}
