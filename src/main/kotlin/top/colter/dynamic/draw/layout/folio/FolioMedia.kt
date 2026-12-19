package top.colter.dynamic.draw.layout.folio

import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.*
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Ratio
import top.colter.skiko.layout.*

internal fun Layout.folioMedia(block: MediaCardBlock, config: DrawConfig, code: Image?, featured: Boolean = false) {
    val card = block.card
    val large = block.style == MediaCardStyle.LARGE
    val cover = if (featured) null else card.cover?.takeIf { it.uri.isNotBlank() }?.let(config.imageResolver::imageOrNull)
    if (large && cover != null) {
        Image(cover, ratio = card.coverRatio ?: Ratio.COVER_1, modifier = Modifier().fillMaxWidth().margin(bottom = 24.dp))
    }
    drawMediaCaption(block, config.theme, code, featured, cover.takeUnless { large }, config.theme.folioAccent) { date, time, event ->
        folioTime(date, time, event, config.theme)
    }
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
