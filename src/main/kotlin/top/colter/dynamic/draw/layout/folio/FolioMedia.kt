package top.colter.dynamic.draw.layout.folio

import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.*
import top.colter.dynamic.draw.layout.default.toDurationText
import top.colter.dynamic.util.formatMetricInfo
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Ratio
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal fun Layout.folioMedia(block: MediaCardBlock, config: DrawConfig, code: Image?, featured: Boolean = false) {
    val card = block.card
    val theme = config.theme
    val large = block.style == MediaCardStyle.LARGE
    val cover = if (featured) null else card.cover?.takeIf { it.uri.isNotBlank() }?.let(config.imageResolver::imageOrNull)
    if (large && cover != null) {
        Image(cover, ratio = card.coverRatio ?: Ratio.COVER_1, modifier = Modifier().fillMaxWidth().margin(bottom = 24.dp))
    }
    val schedule = block.schedule()
    val details = block.ticketDetails(schedule, summaryOnCover = featured)
    val reservation = schedule != null && card.title.startsWith(RESERVATION_PREFIX)
    val title = if (reservation) card.title.removePrefix(RESERVATION_PREFIX).trim().ifBlank { card.title } else card.title
    val titleBadge = if (large && card.kind == DynamicMediaCardKind.VIDEO) card.videoBadge() else null
    Row(Modifier().fillMaxWidth()) {
        if (schedule != null) {
            val (date, time, event) = schedule.destructured
            folioTime(date, time, event.takeUnless { reservation && it == "直播" }, theme)
        } else if (!large && cover != null) {
            Image(cover, ratio = card.coverRatio ?: Ratio.COVER_2, alignment = LayoutAlignment.LEFT,
                modifier = Modifier().width(if (block.style == MediaCardStyle.SMALL) 214.dp else 150.dp)
                    .maxHeight(220.dp).margin(right = 27.dp))
        }
        Column(Modifier().fillWidth(), alignment = LayoutAlignment.LEFT) {
            if (titleBadge != null) {
                Text(titleBadge, theme.folioAccent, 28.dp, maxLinesCount = 2, textEmphasis = TextEmphasis(0.8f.dp),
                    modifier = Modifier().fillMaxWidth().margin(bottom = 8.dp))
            }
            if (title.isNotBlank()) {
                Text(title, theme.textColor, if (featured) 52.dp else 40.dp, maxLinesCount = 2,
                    textEmphasis = TextEmphasis(1.7f.dp), modifier = Modifier().fillMaxWidth())
            }
            if (details.description.isNotBlank()) {
                Text(details.description, theme.secondaryTextColor, if (featured) 32.dp else 30.dp, maxLinesCount = 3,
                    modifier = Modifier().fillMaxWidth().margin(top = 13.dp))
            }
            if (featured) {
                folioMetrics(card, theme)
            } else {
                val labels = listOfNotNull(
                    "直播预约".takeIf { reservation },
                    details.summary,
                    card.badge.takeIf { titleBadge == null },
                ).filter(String::isNotBlank).distinct()
                if (labels.isNotEmpty()) {
                    Text(labels.joinToString("  ·  "), theme.mutedTextColor, 29.dp, maxLinesCount = 3,
                        modifier = Modifier().fillMaxWidth().margin(top = 12.dp))
                }
            }
        }
        if (code != null) drawInlineQrCode(code)
    }
}

private fun DynamicMediaCard.videoBadge(): String? {
    val label = badge?.trim()?.takeIf(String::isNotEmpty) ?: return null
    if (label == "视频" || label == "投稿视频" || label.equals("Video", ignoreCase = true)) return null
    return label.takeUnless { it == title.trim() || it == durationSeconds?.toDurationText() }
}

private val DrawTheme.folioAccent: Int
    get() = if (mode == DrawThemeMode.DARK) Color.makeRGB(255, 152, 108) else Color.makeRGB(182, 58, 16)

private fun Layout.folioTime(date: String, time: String, event: String?, theme: DrawTheme) {
    val day = if (date.length == 5) "${date.take(2)} 月 ${date.takeLast(2)} 日" else date.replace('-', '.')
    Column(Modifier().width(185.dp).margin(right = 30.dp), alignment = LayoutAlignment.LEFT) {
        italicWord(time, theme.folioAccent, 166.dp, 55.dp)
        Text(listOfNotNull(day, event).joinToString(" ").trim(), theme.mutedTextColor, 28.dp,
            maxLinesCount = 2, alignment = LayoutAlignment.CENTER, intrinsicAlignment = LayoutAlignment.CENTER,
            modifier = Modifier().fillMaxWidth().margin(top = 12.dp))
    }
    Box(Modifier().width(2.dp).height(113.dp).margin(right = 34.dp).background(theme.textColor.withAlpha(0.22f)),
        alignment = LayoutAlignment.LEFT)
}

private fun Layout.folioMetrics(card: DynamicMediaCard, theme: DrawTheme) {
    val summary = card.metricSummary()
    if (summary.isBlank() || summary == card.badge) return
    val metrics = card.metrics.take(3).filterNot { it.display.isNullOrBlank() }
    val items = metrics.map { metric ->
        val label = when (metric.key) {
            "online" -> "${metric.display}在线"
            "follow", "attention" -> "${metric.display}关注"
            else -> metric.display.orEmpty()
        }
        metric.key to label
    }
    val modifier = Modifier().fillMaxWidth().margin(top = 29.dp)
    val labelLength = items.fold(0) { size, item -> size + item.second.length }
    if (summary != metrics.formatMetricInfo() || items.any { it.first !in metricIcons } || labelLength > 15) {
        Text(summary, theme.textColor, 29.dp, maxLinesCount = 3, modifier = modifier)
        return
    }
    Row(modifier) {
        items.forEachIndexed { index, (key, label) ->
            Canvas(Modifier().width(35.dp).height(35.dp).margin(left = if (index == 0) 0.dp else 37.dp, right = 10.dp),
                LayoutAlignment.LEFT) { rect ->
                Paint().use { paint ->
                    paint.color = theme.textColor
                    paint.mode = PaintMode.STROKE
                    paint.strokeWidth = 1.8f
                    paint.isAntiAlias = true
                    save()
                    translate(rect.left, rect.top)
                    scale(rect.width / 24, rect.height / 24)
                    Path.makeFromSVGString(metricIcons.getValue(key)).use { drawPath(it, paint) }
                    restore()
                }
            }
            Text(label, theme.textColor, 30.dp, alignment = LayoutAlignment.LEFT)
        }
    }
}

private const val HEART = "M12 21 L3 12 C-2 4 7 0 12 6 C17 0 26 4 21 12 Z"
private val metricIcons = mapOf(
    "play" to "M2 12 A10 10 0 1 0 22 12 A10 10 0 1 0 2 12 Z M10 8 L16 12 L10 16 Z",
    "danmaku" to "M3 4 H21 V18 H8 L3 21 Z M7 9 H17 M7 13 H14",
    "like" to "M3 10 H7 V21 H3 Z M7 11 L12 3 Q16 2 14 10 H20 Q22 10 21 14 L19 21 H7",
    "online" to "M5 5 Q-1 12 5 19 M8 8 Q5 12 8 16 M10 12 A2 2 0 1 0 14 12 A2 2 0 1 0 10 12 M16 8 Q19 12 16 16 M19 5 Q25 12 19 19",
    "follow" to HEART,
    "attention" to HEART,
)
