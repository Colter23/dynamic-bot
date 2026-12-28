package top.colter.dynamic.draw.layout.soundfield

import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.link.LinkKinds
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.layout.*
import top.colter.dynamic.draw.layout.default.isVideoTile
import top.colter.dynamic.draw.layout.default.toDurationText
import top.colter.dynamic.draw.linkPreviewKind
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Shadow
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal val spineWidth = 74.dp

// 822dp 宽的画面在 2.4:1 时约高 343dp。更宽的图让侧标移到页边，避免封套被竖排文字撑高。
private const val MAX_SLEEVE_RATIO = 2.4f

// 直播卡把状态放在侧标或图注，缺少封面时也保留平台提供的状态文案。
internal fun SourcePayload.soundFieldBody(repost: Boolean = false): DynamicPayload = when (this) {
    is DynamicPayload -> visibleLayoutBody(repost)
    is LivePayload -> asLayoutBody(includeLiveStatus = true)
}

internal data class Sleeve(
    val block: DynamicBlock?,
    val label: String,
    val palette: SleevePalette,
    val end: String? = null,
    val artwork: Image? = null,
    val onAir: Boolean = false,
    val featured: Boolean = false,
) {
    val onPicture = artwork != null && artwork.width <= artwork.height * MAX_SLEEVE_RATIO
}

// 整页只使用一条侧标。转发沿用原文的主图位置，侧标仍描述外层动态。
internal fun DynamicPayload.sleeve(config: DrawConfig, update: SourceUpdate): Sleeve {
    // 无封面的长链接把简介拆到正文，卡片移至附加区。普通动态的附加卡不参与分类。
    val previewKind = update.linkPreviewKind
    val main = primaryBlock() ?: if (previewKind != null) blocks.lastOrNull() as? MediaCardBlock else null
    val rose = SleevePalette.ROSE
    return when (main) {
        is RepostBlock -> {
            val inner = main.embedded?.let { origin ->
                (origin.payload as? DynamicPayload)?.visibleLayoutBody(repost = true)?.sleeve(config, origin)
            }
            Sleeve(inner?.block, "转发", rose, artwork = inner?.artwork)
        }
        is ImageGridBlock -> {
            val count = blocks.asSequence().filter { it.role == DynamicBlockRole.BODY }
                .filterIsInstance<ImageGridBlock>().sumOf { it.images.size }
            when {
                main.images.any { it.isVideoTile } -> Sleeve(null, "动态", rose)
                count > 1 -> Sleeve(null, "图集", rose, count.toString().padStart(2, '0'))
                else -> Sleeve(main, "图文动态", rose, artwork = config.image(main.images.single().image))
            }
        }
        is MediaCardBlock -> {
            val card = main.card
            val cover = if (main.style == MediaCardStyle.LARGE) card.resolveCover(config) else null
            val large = main.style == MediaCardStyle.LARGE
            val liveLabel = card.badge?.takeIf { large && card.kind == DynamicMediaCardKind.LIVE && it in liveLabels }
            val label = when (card.kind) {
                DynamicMediaCardKind.LIVE -> liveLabel ?: "直播"
                DynamicMediaCardKind.VIDEO -> "视频"
                DynamicMediaCardKind.ARTICLE -> "专栏"
                DynamicMediaCardKind.MUSIC -> "音乐"
                DynamicMediaCardKind.COLLECTION -> "合集"
                DynamicMediaCardKind.PRODUCT -> "商品"
                DynamicMediaCardKind.LINK -> when (previewKind) {
                    LinkKinds.USER -> "用户"
                    LinkKinds.DYNAMIC -> "动态"
                    "article" -> "专栏"
                    else -> "链接"
                }
                DynamicMediaCardKind.UNKNOWN, DynamicMediaCardKind.BLOCKED -> "动态"
            }
            val palette = when (card.kind) {
                DynamicMediaCardKind.LIVE, DynamicMediaCardKind.MUSIC -> SleevePalette.SUNSET
                DynamicMediaCardKind.VIDEO -> SleevePalette.HARBOUR
                else -> rose
            }
            val video = large && card.kind == DynamicMediaCardKind.VIDEO
            Sleeve(
                block = main, label = label, palette = palette, artwork = cover,
                end = card.durationSeconds?.takeIf { video }?.toDurationText(),
                onAir = (update.payload as? LivePayload)?.status == LiveStatus.OPEN,
                featured = video || liveLabel != null,
            )
        }
        is PollBlock -> Sleeve(main, "投票", rose)
        else -> Sleeve(null, "随笔", SleevePalette.HARBOUR)
    }
}

private val liveLabels = setOf("直播中", "轮播中", "已结束", "未开播", "已下播", "开播", "下播")

private fun DynamicMediaCard.resolveCover(config: DrawConfig): Image? =
    cover?.takeIf { it.uri.isNotBlank() }?.let(config.imageResolver::imageOrNull)

internal fun Layout.sleeveArt(sleeve: Sleeve, theme: DrawTheme, content: Layout.() -> Unit) {
    if (!sleeve.onPicture) {
        content()
        return
    }
    val shadow = Shadow(0f, 10.px, 21.px, shadowColor = 0x30251E2D)
    Box(Modifier().fillMaxWidth().minHeight(232.dp).radius(5.dp).shadows(listOf(shadow))) {
        sleeveSpine(sleeve, theme)
        Column(Modifier().fillMaxWidth().margin(left = spineWidth), alignment = LayoutAlignment.LEFT) { content() }
    }
}

internal fun Layout.soundMedia(block: MediaCardBlock, config: DrawConfig, sleeve: Sleeve, code: InlineQrCode?) {
    val card = block.card
    val theme = config.theme
    val primary = block === sleeve.block
    val large = block.style == MediaCardStyle.LARGE
    val cover = if (primary && large) sleeve.artwork else card.resolveCover(config)
    if (large && cover != null) {
        Column(Modifier().fillMaxWidth().margin(bottom = 40.dp)) {
            // 用解码后的真实宽高比，封条在图片外侧，不遮挡封面文字。
            if (primary) sleeveArt(sleeve, theme) { Image(cover, modifier = Modifier().fillMaxWidth().maxHeight(1640.dp)) }
            else Image(cover, modifier = Modifier().fillMaxWidth().maxHeight(1640.dp))
        }
    }
    val featured = primary && sleeve.featured
    drawMediaCaption(block, theme, code, featured, cover.takeUnless { large }, theme.linkColor,
        labelSeparator = " · ") { date, time, event ->
        soundTime(date, time, event, theme)
    }
}

private fun Layout.soundTime(date: String, time: String, event: String?, theme: DrawTheme) {
    val day = if (date.length == 5) "${date.take(2)} 月 ${date.takeLast(2)} 日" else date.replace('-', '.')
    Column(Modifier().width(194.dp).margin(right = 28.dp), alignment = LayoutAlignment.LEFT) {
        Text(time, theme.textColor, 62.dp, textEmphasis = TextEmphasis(2.5f.dp),
            intrinsicAlignment = LayoutAlignment.CENTER, modifier = Modifier().fillMaxWidth())
        Text(listOfNotNull(day, event).joinToString(" ").trim(), theme.mutedTextColor, 28.dp, maxLinesCount = 2,
            intrinsicAlignment = LayoutAlignment.CENTER, modifier = Modifier().fillMaxWidth().margin(top = 7.dp))
    }
    Box(Modifier().width(2.dp).height(114.dp).margin(right = 31.dp).background(theme.textColor.withAlpha(0.24f)),
        alignment = LayoutAlignment.LEFT)
}
