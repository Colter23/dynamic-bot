package top.colter.dynamic.draw.layout.folio

import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.*
import top.colter.dynamic.draw.layout.asLayoutBody
import top.colter.dynamic.draw.layout.default.*
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.dynamic.draw.layout.inlineQrCode
import top.colter.dynamic.draw.layout.trailingCard
import top.colter.dynamic.util.formatTime
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal val pageEdge = 46.dp
internal val vermilion = Color.makeRGB(255, 87, 31)

internal object FolioDrawLayoutSuite : DrawLayoutSuite {
    override val id = "folio"
    override val name = "映刊布局"

    override fun render(scene: DrawScene, config: DrawConfig): Image {
        val update = when (scene) {
            is DrawScene.DynamicScene -> scene.update
            is DrawScene.LiveScene -> scene.update
        }
        val body = update.payload.asFolioBody()
        val primary = body.folioCover()
        val cover = primary?.card?.cover?.let(config.imageResolver::imageOrNull)
        val inHeader = cover == null && body.trailingCard() == null
        val live = update.payload as? LivePayload
        val time = live?.startedAtEpochSeconds ?: update.occurredAtEpochSeconds
        val page = config.copy(theme = config.theme.folioPalette())
        // 长页整图扫码时行采样间隔更大。转发的码可能在引用末尾，也要给定位图案留足像素。
        val codeSize = when {
            inHeader && body.blocks.any { it is ImageGridBlock && it.images.size >= 5 } -> 246.dp
            cover == null && body.blocks.any { it is RepostBlock } -> 200.dp
            inHeader && body.blocks.any { it is ImageGridBlock } -> 200.dp
            else -> 164.dp
        }
        val lastGrid = body.blocks.lastOrNull() as? ImageGridBlock
        val bottom = if (lastGrid?.images?.size == 1) 0.dp else pageEdge
        return config.inlineQrCode(update.link, codeSize).use { code ->
            View(fontRegistry = page.fontRegistry, modifier = Modifier().width(DRAW_BASE_WIDTH_DP).background(page.theme.cardColor)) {
                Column(Modifier().fillMaxWidth().padding(bottom = bottom)) {
                    if (primary != null && cover != null) {
                        folioCover(primary.card, cover, update.publisher, time, page)
                    } else {
                        Column(Modifier().fillMaxWidth().margin(horizontal = pageEdge)) {
                            folioAuthor(update.publisher, time, page, body.folioHeading(live), code.takeIf { inHeader })
                        }
                    }
                    if (primary != null && cover != null) {
                        Column(Modifier().fillMaxWidth().margin(left = pageEdge, right = pageEdge, top = 37.dp)) {
                            folioMedia(primary, page, code, featured = true)
                        }
                        folioBody(body.copy(blocks = body.blocks - primary), page, null, 32.dp)
                    } else {
                        folioBody(body.withoutCover(primary, live), page, code.takeUnless { inHeader })
                    }
                }
            }
        }
    }
}

private fun SourcePayload.asFolioBody(repost: Boolean = false): DynamicPayload {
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

// 直播状态已在作者栏展示。视频封面失败时保留卡片原位，避免再次解码。
private fun DynamicPayload.withoutCover(primary: MediaCardBlock?, live: LivePayload?): DynamicPayload {
    if (live?.cover != null) return live.copy(cover = null).asLayoutBody()
    if (primary == null) return this
    val fallback = primary.copy(card = primary.card.copy(cover = null))
    return copy(blocks = blocks.map { if (it === primary) fallback else it })
}

// 部分平台会在转发原文之前放置媒体卡。封面和刊眉都以外层转发为准。
private fun DynamicPayload.primaryBlock(): DynamicBlock? {
    val body = blocks.filter { it.role == DynamicBlockRole.BODY }
    return body.firstOrNull { it is RepostBlock } ?: body.firstOrNull { it !is TextBlock }
}

internal fun DynamicPayload.folioCover(): MediaCardBlock? {
    val first = primaryBlock() as? MediaCardBlock ?: return null
    return first.takeIf {
        it.style == MediaCardStyle.LARGE && !it.card.cover?.uri.isNullOrBlank() &&
            (it.card.kind == DynamicMediaCardKind.VIDEO || it.card.kind == DynamicMediaCardKind.LIVE)
    }
}

internal data class FolioHeading(val section: String, val caption: String? = null)

// 刊眉描述外层动态，原动态和附加的预约、视频等卡片不参与分类。
internal fun DynamicPayload.folioHeading(live: LivePayload? = null): FolioHeading {
    if (live != null) return FolioHeading("Live", live.statusLabel())
    return when (val first = primaryBlock()) {
        is RepostBlock -> FolioHeading("Repost")
        is ImageGridBlock -> {
            val count = blocks.asSequence().filter { it.role == DynamicBlockRole.BODY }
                .filterIsInstance<ImageGridBlock>().fold(0) { total, grid -> total + grid.images.size }
            if (count > 1) FolioHeading("Gallery", "$count 张图片") else FolioHeading("Photo")
        }
        is PollBlock -> FolioHeading("Poll")
        is MediaCardBlock -> {
            val section = when (first.card.kind) {
                DynamicMediaCardKind.VIDEO -> "Video"
                DynamicMediaCardKind.LIVE -> "Live"
                DynamicMediaCardKind.ARTICLE -> "Article"
                DynamicMediaCardKind.MUSIC -> "Music"
                DynamicMediaCardKind.LINK -> "Link"
                DynamicMediaCardKind.COLLECTION -> "Collection"
                DynamicMediaCardKind.PRODUCT -> "Product"
                DynamicMediaCardKind.BLOCKED, DynamicMediaCardKind.UNKNOWN -> "Post"
            }
            FolioHeading(section)
        }
        else -> FolioHeading("Notes")
    }
}

private fun DrawTheme.folioPalette(): DrawTheme {
    val dark = mode == DrawThemeMode.DARK
    return copy(
        cardColor = if (dark) Color.makeRGB(22, 30, 43) else Color.makeRGB(255, 252, 245),
        textColor = if (dark) Color.makeRGB(255, 250, 240) else Color.makeRGB(20, 30, 45),
        secondaryTextColor = if (dark) Color.makeRGB(227, 230, 236) else Color.makeRGB(50, 57, 70),
        mutedTextColor = if (dark) Color.makeRGB(187, 197, 212) else Color.makeRGB(90, 98, 109),
    )
}

private fun Layout.folioBody(body: DynamicPayload, config: DrawConfig, code: Image?, top: Dp = 0.dp) {
    val title = body.title?.takeIf(String::isNotBlank)
    if (title != null) {
        val size = if (title.length <= 15) 58.dp else 52.dp
        Text(title, config.theme.textColor, size, maxLinesCount = 2, textEmphasis = TextEmphasis(2.dp),
            modifier = Modifier().fillMaxWidth().margin(left = pageEdge, right = pageEdge, top = top))
        if (body.blocks.firstOrNull() is TextBlock) {
            Box(Modifier().width(68.dp).height(6.dp).margin(left = pageEdge, top = 22.dp)
                .background(vermilion), alignment = LayoutAlignment.LEFT)
        }
    }
    body.blocks.forEachIndexed { index, block ->
        val gap = when {
            index > 0 -> 32.dp
            title != null -> 22.dp
            else -> top
        }
        // 只有末尾的媒体或转发链可以接收外层链接，避免内外动态重复绘码。
        val endCode = code.takeIf { index == body.blocks.lastIndex }
        val edge = if (block is RepostBlock || (block is ImageGridBlock && block.images.size == 1)) 0.dp else pageEdge
        Column(Modifier().fillMaxWidth().margin(left = edge, right = edge, top = gap)) {
            when (block) {
                is TextBlock -> drawDynamicContent(block.content, config, textLimit = if (title == null) 44.dp else 38.dp)
                is ImageGridBlock -> folioImages(block.images, config)
                is RepostBlock -> folioQuote(block.embedded, config, endCode)
                is MediaCardBlock -> folioMedia(block, config, endCode)
                is PollBlock -> drawDynamicBlocks(listOf(block), config)
            }
        }
    }
}

private fun Layout.folioQuote(origin: SourceUpdate?, config: DrawConfig, code: Image?) {
    val theme = config.theme
    if (origin == null) {
        Text("原动态暂不可用", theme.mutedTextColor, 32.dp, modifier = Modifier().margin(horizontal = pageEdge))
        return
    }
    val body = origin.payload.asFolioBody(repost = true)
    val introduction = body.blocks.takeWhile { it is TextBlock }
    val remaining = body.blocks.drop(introduction.size)
    Box(Modifier().fillMaxWidth().margin(horizontal = pageEdge).height(2.dp).background(theme.textColor.withAlpha(0.27f)))
    Row(Modifier().fillMaxWidth().margin(left = pageEdge, right = pageEdge, top = 27.dp)) {
        Box(Modifier().margin(right = 22.dp, top = 5.dp), alignment = LayoutAlignment.TOP) {
            italicWord("“", vermilion, 58.dp, 45.dp)
        }
        Column(Modifier().fillWidth()) {
            val author = origin.publisher
            Row(Modifier().fillMaxWidth()) {
                Avatar(
                    face = config.image(author.avatar),
                    badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) },
                    faceBorderWidth = 2.dp,
                    modifier = Modifier().width(60.dp).height(60.dp).margin(right = 16.dp),
                )
                Text(author.name, theme.textColor, 33.dp, alignment = LayoutAlignment.LEFT,
                    textEmphasis = TextEmphasis(1.dp), modifier = Modifier().fillWidth().margin(right = 12.dp))
                Text(origin.occurredAtEpochSeconds.formatTime("MM.dd  HH:mm"), theme.mutedTextColor, 27.dp,
                    alignment = LayoutAlignment.RIGHT)
            }
            body.title?.takeIf(String::isNotBlank)?.let {
                Text(it, theme.textColor, 39.dp, maxLinesCount = 2, textEmphasis = TextEmphasis(1.dp),
                    modifier = Modifier().fillMaxWidth().margin(top = 16.dp))
            }
            for (block in introduction) {
                Column(Modifier().fillMaxWidth().margin(top = 14.dp)) {
                    drawDynamicContent((block as TextBlock).content, config, textLimit = 34.dp)
                }
            }
        }
    }
    folioBody(body.copy(title = null, blocks = remaining), config, code, 30.dp)
}
