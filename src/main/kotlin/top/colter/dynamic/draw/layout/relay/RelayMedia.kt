package top.colter.dynamic.draw.layout.relay

import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.layout.*
import top.colter.dynamic.draw.layout.default.toDurationText
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal fun DynamicMediaCard.relayCover(page: DrawConfig): Image? =
    cover?.takeIf { it.uri.isNotBlank() }?.let(page.imageResolver::imageOrNull)

internal fun Layout.featuredMedia(
    block: MediaCardBlock, page: DrawConfig, type: RelayType, cover: Image?, code: Image?, live: LivePayload?,
) {
    val card = block.card
    val theme = page.theme
    val duration = card.durationSeconds?.toDurationText()
    val stamp = if (type == RelayType.LIVE) card.badge else duration
    if (cover != null) {
        Box(Modifier().fillMaxWidth()) {
            Box(Modifier().fillMaxWidth().margin(horizontal = relayEdge)) {
                Image(cover, modifier = Modifier().fillMaxWidth().maxHeight(1640.dp))
                cutCorners(theme.cardColor, viewfinder = true)
            }
            // 超宽横幅单独摆放类型条，避免覆盖画面。
            if (cover.width <= cover.height * 4) coverStrip(type, theme, stamp)
        }
        if (cover.width > cover.height * 4) sectionStrip(type, theme, stamp)
    }
    val details = block.ticketDetails(summaryOnCover = true)
    val badge = if (type == RelayType.VIDEO) card.videoBadge() else duration
    val labels = listOfNotNull(badge, duration.takeIf { cover == null }).distinct()
    val roomArea = live?.area?.takeIf { it.isNotBlank() && it.length <= 10 && '\n' !in it }
    val description = details.description.takeUnless { it == roomArea }.orEmpty()
    Box(Modifier().fillMaxWidth().margin(top = 29.dp)) {
        if (code == null) contours(theme)
        Row(Modifier().fillMaxWidth().padding(left = 41.dp, right = relayEdge)) {
            Column(Modifier().fillWidth(), LayoutAlignment.LEFT) {
                if (labels.isNotEmpty()) {
                    Text(labels.joinToString("  ·  "), theme.mutedTextColor, 29.dp, maxLinesCount = 2,
                        modifier = Modifier().fillMaxWidth().margin(bottom = 10.dp))
                }
                if (card.title.isNotBlank()) {
                    Text(card.title, theme.textColor, 54.dp, maxLinesCount = 3, textEmphasis = TextEmphasis(2.5f.dp),
                        modifier = Modifier().fillMaxWidth())
                }
                if (description.isNotBlank()) {
                    Text(description, theme.secondaryTextColor, 33.dp, maxLinesCount = 4,
                        modifier = Modifier().fillMaxWidth().margin(top = 13.dp))
                }
                if (live != null && card.metricSummary().isNotBlank()) drawMediaMetrics(card, theme)
            }
            if (code != null) relayCode(code, theme, relayMediaCodeSize)
        }
    }
}

internal fun Layout.attachment(block: MediaCardBlock, page: DrawConfig, quoted: Boolean) {
    val card = block.card
    val cover = card.relayCover(page)
    val theme = page.theme
    relayPanel(theme, quoted) {
        if (quoted && card.kind == DynamicMediaCardKind.VIDEO) {
            quotedVideo(block, theme, cover)
            return@relayPanel
        }
        val wide = block.style == MediaCardStyle.LARGE
        if (wide && cover != null) {
            Image(cover, modifier = Modifier().fillMaxWidth().maxHeight(1500.dp).margin(bottom = 21.dp))
        }
        compactCaption(block, theme, cover.takeUnless { wide })
    }
}

private fun Layout.quotedVideo(block: MediaCardBlock, theme: DrawTheme, cover: Image?) {
    val card = block.card
    // 先用原始元数据清理简介。封面不可用时，时长留在标题下方。
    val caption = block.copy(
        style = MediaCardStyle.LARGE,
        card = card.copy(
            description = block.ticketDetails(schedule = null).description,
            durationSeconds = card.durationSeconds.takeIf { cover == null },
            badge = card.videoBadge(),
            info = null,
            metrics = emptyList(),
        ),
    )
    Row(Modifier().fillMaxWidth()) {
        if (cover != null) {
            Box(Modifier().fillRatioWidth(0.43f).margin(right = 27.dp)) {
                Image(cover, modifier = Modifier().fillMaxWidth().maxHeight(430.dp))
                card.durationSeconds?.let { mediaStamp(it.toDurationText(), LayoutAlignment.RIGHT_BOTTOM) }
            }
        }
        Column(Modifier().fillWidth()) {
            Box(Modifier().width(59.dp).height(6.dp).background(signal).margin(bottom = 16.dp), LayoutAlignment.LEFT)
            compactCaption(caption, theme, null)
        }
    }
}

private fun Layout.compactCaption(block: MediaCardBlock, theme: DrawTheme, thumbnail: Image?) {
    drawMediaCaption(block, theme, code = null, featured = false, thumbnail = thumbnail, accent = theme.linkColor) { date, time, event ->
        Box(Modifier().width(240.dp).margin(right = 26.dp), LayoutAlignment.LEFT) {
            datePlate()
            Column(Modifier().fillMaxWidth().padding(top = 14.dp, bottom = 14.dp, right = 26.dp)) {
                Text(date.replace('-', '.'), Color.BLACK, if (date.length == 5) 55.dp else 32.dp,
                    textEmphasis = TextEmphasis(1.7f.dp), intrinsicAlignment = LayoutAlignment.CENTER,
                    modifier = Modifier().fillMaxWidth())
                Text(time, Color.BLACK, 39.dp, textEmphasis = TextEmphasis(1.dp), intrinsicAlignment = LayoutAlignment.CENTER,
                    modifier = Modifier().fillMaxWidth())
                if (!event.isNullOrBlank()) Text(event, Color.BLACK, 25.dp, alignment = LayoutAlignment.CENTER)
            }
        }
    }
}

internal fun Layout.relayPoll(poll: PollBlock, theme: DrawTheme, quoted: Boolean) {
    val status = when (poll.status) {
        PollStatus.OPEN -> "投票中"
        PollStatus.CLOSED -> "已结束"
        PollStatus.UNKNOWN -> null
    }
    relayPanel(theme, quoted) {
        Row(Modifier().fillMaxWidth()) {
            relayIcon(RelayType.POLL, theme.textColor)
            Text(poll.title, theme.textColor, 37.dp, maxLinesCount = 2, textEmphasis = TextEmphasis(1.4f.dp),
                modifier = Modifier().fillWidth().margin(left = 16.dp))
            if (status != null) {
                Text(status, Color.BLACK, 26.dp, textEmphasis = TextEmphasis(0.8f.dp),
                    intrinsicAlignment = LayoutAlignment.CENTER,
                    modifier = Modifier().width(124.dp).margin(left = 16.dp)
                        .padding(horizontal = 10.dp, vertical = 5.dp).background(signal))
            }
        }
        poll.options.forEach { option ->
            Row(Modifier().fillMaxWidth().margin(top = 14.dp)) {
                Box(Modifier().width(12.dp).height(12.dp).margin(left = 12.dp, right = 27.dp).background(theme.mutedTextColor))
                Text(option.text, theme.secondaryTextColor, 32.dp, maxLinesCount = 2, modifier = Modifier().fillWidth())
                val votes = option.displayVotes?.takeIf(String::isNotBlank) ?: option.votes?.let { "$it 票" }
                if (votes != null) {
                    Text(votes, theme.mutedTextColor, 29.dp, modifier = Modifier().maxWidth(230.dp).margin(left = 16.dp))
                }
            }
        }
    }
}

internal fun Layout.relayFooter(card: DynamicMediaCard?, live: LivePayload?, theme: DrawTheme) {
    val counts = card?.metricSummary().orEmpty()
    val hasMetrics = card != null && counts.isNotBlank() && counts != card.badge
    val area = live?.area?.takeIf { it.isNotBlank() && it.length <= 10 && '\n' !in it }
    val room = live?.roomId?.takeIf { it.isNotBlank() }?.let { "房间号  $it" }
    val status = listOfNotNull(area, room).joinToString("   /   ")
    if (status.isEmpty() && (!hasMetrics || live != null)) {
        relayEnd(theme)
        return
    }
    Box(Modifier().fillMaxWidth().margin(top = 29.dp).minHeight(96.dp)) {
        relayBase(theme, large = true)
        Column(Modifier().fillMaxWidth().margin(left = 42.dp, right = 360.dp, top = 21.dp, bottom = 19.dp), LayoutAlignment.LEFT) {
            if (live != null) {
                Row(Modifier().fillMaxWidth()) {
                    relayIcon(RelayType.LIVE, signal)
                    Text(status, Color.WHITE, 31.dp, maxLinesCount = 3, textEmphasis = TextEmphasis(0.8f.dp),
                        modifier = Modifier().fillWidth().margin(left = 18.dp))
                }
            } else if (card != null) {
                drawMediaMetrics(card, theme.copy(textColor = Color.WHITE), modifier = Modifier().fillMaxWidth())
            }
        }
    }
}
