package top.colter.dynamic.draw.layout.folio

import org.jetbrains.skia.*
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.core.data.DynamicMediaCard
import top.colter.dynamic.core.data.DynamicMediaCardKind
import top.colter.dynamic.core.data.PublisherInfo
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.dynamic.draw.layout.default.toDurationText
import top.colter.dynamic.draw.layout.drawInlineQrCode
import top.colter.dynamic.util.formatTime
import top.colter.skiko.*
import top.colter.skiko.data.Gradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal fun Layout.folioCover(card: DynamicMediaCard, cover: Image, author: PublisherInfo, time: Long, config: DrawConfig) {
    val shade = Color.makeRGB(7, 18, 36)
    val gradient = Gradient(LayoutAlignment.TOP, LayoutAlignment.BOTTOM,
        listOf(0.72f, 0.43f, 0.05f, 0f, 0.07f, 0.51f, 0.85f).map { shade.withAlpha(it) })
    Box(Modifier().fillMaxWidth().height(650.dp).background(image = cover)) {
        Box(Modifier().fillMaxSize().background(gradient = gradient))
        Column(Modifier().fillMaxWidth().margin(horizontal = pageEdge)) {
            folioAuthor(author, time, config)
        }
        val live = card.kind == DynamicMediaCardKind.LIVE
        val label = if (live) card.badge else card.durationSeconds?.toDurationText()
        Row(Modifier().fillMaxWidth().margin(left = pageEdge, right = pageEdge, bottom = 43.dp),
            alignment = LayoutAlignment.BOTTOM) {
            italicWord(if (live) "Live" else "Video", Color.WHITE, if (live) 211.dp else 282.dp, 99.dp)
            sunburst(56.dp, 13.dp)
            if (!label.isNullOrBlank()) {
                Box(Modifier().fillWidth().height(2.dp).margin(left = 26.dp, right = 26.dp, top = 23.dp)
                    .background(Color.WHITE.withAlpha(0.65f)), alignment = LayoutAlignment.LEFT)
                Row(Modifier().margin(top = 23.dp), alignment = LayoutAlignment.RIGHT) {
                    coverIcon(live)
                    Text(label, Color.WHITE, 35.dp, alignment = LayoutAlignment.LEFT, modifier = Modifier().maxWidth(340.dp))
                }
            }
        }
    }
}

internal fun Layout.folioAuthor(
    author: PublisherInfo,
    time: Long,
    config: DrawConfig,
    heading: FolioHeading? = null,
    code: Image? = null,
) {
    val onCover = heading == null
    val label = heading?.caption
    val ink = if (onCover) Color.WHITE else config.theme.textColor
    val muted = if (onCover) ink else config.theme.mutedTextColor
    val decorated = config.settings.ornament != DrawOrnament.NONE
    val wordmark = if (decorated) config.platformAssetImage(PlatformDrawAssetKeys.TEXT_LOGO) else null
    val logo = wordmark ?: if (decorated) config.platformAssetImage(PlatformDrawAssetKeys.PRIMARY_LOGO) else null
    val size = if (author.pendant == null) 96.dp else 128.dp
    val padding = when {
        onCover -> 42.dp
        code == null -> 34.dp
        else -> 24.dp
    }
    Row(Modifier().fillMaxWidth().padding(vertical = padding)) {
        Column(Modifier().fillWidth(), alignment = LayoutAlignment.LEFT) {
            if (heading != null) folioMasthead(heading.section, time, ink)
            Row(Modifier().fillMaxWidth()) {
                Avatar(
                    face = config.image(author.avatar), pendant = author.pendant?.let(config::image),
                    badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) },
                    faceBorderWidth = 3.dp, alignment = LayoutAlignment.LEFT,
                    modifier = Modifier().width(size).height(size).margin(right = 26.dp),
                )
                Column(Modifier().fillWidth(), alignment = LayoutAlignment.LEFT) {
                    Text(author.name, ink, 40.dp, textEmphasis = TextEmphasis(1.6f.dp),
                        modifier = Modifier().fillMaxWidth().margin(right = 12.dp))
                    Row(Modifier().fillMaxWidth().margin(top = 6.dp)) {
                        if (wordmark != null && code != null) folioLogo(wordmark, muted, small = true)
                        val timestamp = time.formatTime(if (onCover) "yyyy.MM.dd  HH:mm" else "HH:mm")
                        Text(timestamp, muted, 28.dp, alignment = LayoutAlignment.LEFT)
                        if (label != null) {
                            Text("  ·  $label", muted, 28.dp, alignment = LayoutAlignment.LEFT, modifier = Modifier().fillWidth())
                        }
                    }
                }
                if (code == null && logo != null) {
                    folioLogo(logo, ink.takeIf { wordmark != null }, small = false)
                }
            }
        }
        if (code != null) drawInlineQrCode(code)
    }
}

private fun Layout.folioMasthead(section: String, time: Long, ink: Int) {
    // 按同一字号测量栏目名，长词给日期和最小倍率下的二维码留出空间。
    val wordWidth = Font(serif ?: fontRegistry.textTypeface, 68f).use { font ->
        font.measureText(section).width.dp.coerceAtMost(276.dp)
    }
    Row(Modifier().fillMaxWidth().margin(bottom = 28.dp)) {
        italicWord(section, ink, wordWidth, 48.dp)
        sunburst(28.dp, 8.dp)
        Box(Modifier().fillWidth().height(2.dp).margin(left = 22.dp, right = 22.dp, top = 8.dp)
            .background(ink.withAlpha(0.7f)), alignment = LayoutAlignment.LEFT)
        Row(Modifier().margin(top = 8.dp), alignment = LayoutAlignment.RIGHT) {
            italicWord(time.formatTime("yyyy.MM.dd"), ink, 170.dp, 27.dp)
        }
    }
}

private fun Layout.folioLogo(logo: Image, tint: Int?, small: Boolean) {
    val width = if (small) 91.dp else 166.dp
    val height = if (small) 37.dp else 90.dp
    Canvas(Modifier().width(width).height(height).margin(right = if (small) 12.dp else 0.dp)
        .bleed(top = height / 2, bottom = height / 2), LayoutAlignment.LEFT) { rect ->
        val scale = minOf(rect.width / logo.width, (if (tint != null) rect.width else rect.height) / logo.height)
        val w = logo.width * scale
        val h = logo.height * scale
        val target = Rect.makeXYWH(rect.left + (rect.width - w) / 2, rect.top + (rect.height - h) / 2, w, h)
        Paint().use { paint ->
            if (tint != null) ColorFilter.makeBlend(tint, BlendMode.SRC_IN).use { paint.colorFilter = it }
            drawImageRect(logo, target, paint)
        }
    }
}

private fun Layout.sunburst(size: Dp, gap: Dp) {
    Canvas(Modifier().width(size).height(size).margin(left = gap, top = 5.dp)) { rect ->
        Paint().use { paint ->
            paint.color = vermilion
            paint.isAntiAlias = true
            val radius = rect.width / 2
            val ray = Rect.makeXYWH(-radius * 0.16f, -radius, radius * 0.32f, rect.height)
            save()
            translate(rect.left + radius, rect.top + radius)
            rotate(10f)
            repeat(6) {
                drawRect(ray, paint)
                rotate(30f)
            }
            restore()
        }
    }
}

private fun Layout.coverIcon(live: Boolean) {
    Canvas(Modifier().width(if (live) 43.dp else 25.dp).height(35.dp).margin(right = 14.dp), LayoutAlignment.LEFT) { rect ->
        Paint().use { paint ->
            paint.color = Color.WHITE
            paint.isAntiAlias = true
            if (live) {
                val step = rect.width / 5
                paint.strokeWidth = step * 0.58f
                floatArrayOf(0.46f, 1f, 0.65f, 0.85f, 0.46f).forEachIndexed { i, ratio ->
                    val x = rect.left + (i + 0.5f) * step
                    val inset = (1f - ratio) * rect.height / 2
                    drawLine(x, rect.top + inset, x, rect.bottom - inset, paint)
                }
            } else {
                PathBuilder().use { builder ->
                    builder.moveTo(rect.left, rect.top).lineTo(rect.right, rect.top + rect.height / 2)
                        .lineTo(rect.left, rect.bottom).closePath()
                    builder.detach().use { drawPath(it, paint) }
                }
            }
        }
    }
}

private val serif by lazy {
    listOf("Times New Roman", "Liberation Serif", "Noto Serif", "DejaVu Serif").firstNotNullOfOrNull {
        FontMgr.default.matchFamilyStyle(it, FontStyle.BOLD_ITALIC)
    }
}

// 刊头和预约时间使用固定字面框，缺少衬线字体时沿用项目字体并倾斜。
internal fun Layout.italicWord(text: String, color: Int, width: Dp, height: Dp) {
    val face = serif ?: fontRegistry.textTypeface
    Canvas(Modifier().width(width).height(height), LayoutAlignment.CENTER) { rect ->
        Font(face, rect.height * 1.4f, 1f, if (serif == null) -0.2f else 0f).use { font ->
            val bounds = font.measureText(text)
            if (bounds.width <= 0f || bounds.height <= 0f) return@Canvas
            Paint().use { paint ->
                paint.isAntiAlias = true
                paint.color = color
                save()
                translate(rect.left, rect.top)
                scale(rect.width / bounds.width, rect.height / bounds.height)
                drawString(text, -bounds.left, -bounds.top, font, paint)
                restore()
            }
        }
    }
}
