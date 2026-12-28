package top.colter.dynamic.draw.layout.relay

import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.link.LinkKinds
import top.colter.dynamic.draw.*
import top.colter.dynamic.draw.layout.*
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.dynamic.draw.layout.default.drawDynamicContent
import top.colter.dynamic.draw.layout.default.drawDynamicImages
import top.colter.dynamic.draw.layout.default.isVideoTile
import top.colter.dynamic.util.formatTime
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal object RelayDrawLayoutSuite : DrawLayoutSuite {
    override val id = "relay"
    override val name = "中继站布局"

    override fun render(scene: DrawScene, config: DrawConfig): Image {
        val update = when (scene) {
            is DrawScene.DynamicScene -> scene.update
            is DrawScene.LiveScene -> scene.update
        }
        val live = update.payload as? LivePayload
        val body = live?.asLayoutBody(includeLiveStatus = true) ?: update.payload.visibleLayoutBody()
        val section = body.relaySection(update.linkPreviewKind)
        val media = section.featured
        val cover = media?.card?.relayCover(config)
        val page = config.copy(theme = config.theme.relayPalette())
        val time = live?.startedAtEpochSeconds ?: update.occurredAtEpochSeconds
        val codeSize = if (media == null) 148.dp else 156.dp
        return config.inlineQrCode(update.link, codeSize).use { code ->
            View(fontRegistry = page.fontRegistry, modifier = Modifier().width(DRAW_BASE_WIDTH_DP).background(page.theme.cardColor)) {
                Column(Modifier().fillMaxWidth()) {
                    relayHeader(update.publisher, time, page, section, code.takeIf { media == null }, cover != null)
                    relayBody(body, page, section, cover, code.takeIf { media != null }, live)
                    relayFooter(media?.card, live, page.theme)
                }
            }
        }
    }
}

internal enum class RelayType(val label: String, val caption: String, val icon: String) {
    VIDEO("视频", "VIDEO", "M2 4H22V20H2Z M10 8L16 12L10 16Z"),
    LIVE("直播", "LIVE", "M7 6Q1 12 7 18 M17 6Q23 12 17 18 M4 3Q-3 12 4 21 M20 3Q27 12 20 21 M10 12H14"),
    PHOTO("图文", "POST", "M2 3H22V21H2Z M3 18L9 12L13 16L17 10L22 16 M7 8H10"),
    ALBUM("相册", "ALBUM", "M2 2H10V10H2Z M14 2H22V10H14Z M2 14H10V22H2Z M14 14H22V22H14Z"),
    POST("动态", "POST", "M3 2H16L21 7V22H3Z M15 3V8H20 M7 12H17 M7 16H14"),
    REPOST("转发", "REPOST", "M2 11V6H21 M16 1L21 6L16 11 M22 13V18H3 M8 13L3 18L8 23"),
    EVENT("预约", "EVENT", "M2 5H22V22H2Z M7 1V9 M17 1V9 M2 11H22 M6 16H10 M14 16H18"),
    LINK("链接", "LINK", "M9 15L15 9 M6 11L3 14A5 5 0 0 0 10 21L14 17 M10 7L14 3A5 5 0 0 1 21 10L18 13"),
    POLL("投票", "POLL", "M3 3V21H22 M8 18V10 M14 18V3 M20 18V8"),
    ARTICLE("专栏", "ARTICLE", POST.icon),
    MUSIC("音乐", "MUSIC", "M9 17V5L21 2V15 M9 17A3 3 0 1 1 3 17A3 3 0 1 1 9 17 M21 15A3 3 0 1 1 15 15A3 3 0 1 1 21 15"),
    COLLECTION("合集", "SERIES", ALBUM.icon),
    PRODUCT("商品", "ITEM", "M3 7H21V22H3Z M8 8V5Q12 -2 16 5V8"),
    USER("用户", "USER", "M16 7A4 4 0 1 1 8 7A4 4 0 1 1 16 7 M3 21Q4 14 12 14Q20 14 21 21Z"),
}

internal data class RelaySection(val type: RelayType, val featured: MediaCardBlock? = null)

internal fun DynamicPayload.relaySection(preview: String? = null): RelaySection {
    // 仅在没有非文本主体时，用附加投票、预约或链接解析的卡片补充类型。
    val main = primaryBlock()
        ?: blocks.firstOrNull { it is PollBlock }
        ?: blocks.filterIsInstance<MediaCardBlock>().singleOrNull()?.takeIf {
            preview != null || it.schedule() != null || it.card.kind == DynamicMediaCardKind.LINK
        }
    if (main is ImageGridBlock) {
        if (main.images.any { it.isVideoTile }) return RelaySection(RelayType.POST)
        val count = blocks.filterIsInstance<ImageGridBlock>().filter { it.role == DynamicBlockRole.BODY }
            .fold(0) { total, grid -> total + grid.images.size }
        return RelaySection(if (count > 1) RelayType.ALBUM else RelayType.PHOTO)
    }
    if (main is RepostBlock) return RelaySection(RelayType.REPOST)
    if (main is PollBlock) return RelaySection(RelayType.POLL)
    if (main !is MediaCardBlock) return RelaySection(RelayType.POST)
    if (main.schedule() != null) return RelaySection(RelayType.EVENT)
    val type = when (main.card.kind) {
        DynamicMediaCardKind.VIDEO -> RelayType.VIDEO
        DynamicMediaCardKind.LIVE -> RelayType.LIVE
        DynamicMediaCardKind.ARTICLE -> RelayType.ARTICLE
        DynamicMediaCardKind.MUSIC -> RelayType.MUSIC
        DynamicMediaCardKind.COLLECTION -> RelayType.COLLECTION
        DynamicMediaCardKind.PRODUCT -> RelayType.PRODUCT
        DynamicMediaCardKind.LINK -> when (preview) {
            LinkKinds.USER -> RelayType.USER
            LinkKinds.DYNAMIC -> RelayType.POST
            "article" -> RelayType.ARTICLE
            else -> RelayType.LINK
        }
        DynamicMediaCardKind.UNKNOWN, DynamicMediaCardKind.BLOCKED -> RelayType.POST
    }
    val featured = main.takeIf {
        (type == RelayType.VIDEO || type == RelayType.LIVE) &&
            (it.style == MediaCardStyle.LARGE || preview == LinkKinds.VIDEO)
    }
    return RelaySection(type, featured)
}

private fun Layout.relayHeader(
    author: PublisherInfo, time: Long, page: DrawConfig, section: RelaySection, code: InlineQrCode?, hasCover: Boolean,
) {
    val theme = page.theme
    Box(Modifier().fillMaxWidth()) {
        headerPrint(theme)
        val compact = code != null && code.slot > 255.dp
        val bottom = when {
            hasCover -> 24.dp
            code != null -> 6.dp
            else -> 0.dp
        }
        Row(Modifier().fillMaxWidth().padding(top = relayEdge, right = relayEdge, bottom = bottom)) {
            Column(Modifier().fillWidth(), LayoutAlignment.TOP) {
                Row(Modifier().fillMaxWidth().padding(left = 41.dp)) {
                    relayAvatar(author, page)
                    Column(Modifier().fillWidth().margin(right = 14.dp)) {
                        Text(author.name, theme.textColor, 41.dp, textEmphasis = TextEmphasis(1.6f.dp),
                            modifier = Modifier().fillMaxWidth())
                        val timePattern = if (compact) "yy.MM.dd  HH:mm" else "yyyy.MM.dd   |   HH:mm"
                        Text(time.formatTime(timePattern), theme.mutedTextColor, 27.dp,
                            modifier = Modifier().fillMaxWidth().margin(top = 4.dp))
                    }
                    page.platformLogo()?.let { logo ->
                        drawPlatformLogo(logo.image, theme.textColor.takeIf { logo.wordmark }, small = compact)
                    }
                }
                if (!hasCover) {
                    val status = section.featured?.card?.badge.takeIf { section.type == RelayType.LIVE }
                    sectionStrip(section.type, theme, status)
                }
            }
            if (code != null) relayCode(code, theme, inHeader = true)
        }
    }
}

private fun Layout.relayBody(
    body: DynamicPayload, page: DrawConfig, section: RelaySection, cover: Image? = null,
    code: InlineQrCode? = null, live: LivePayload? = null, quoted: Boolean = false,
) {
    val theme = page.theme
    val title = body.title?.takeIf(String::isNotBlank)
    val edge = if (quoted) 0.dp else relayEdge
    if (title != null) {
        Text(title, theme.textColor, if (quoted) 37.dp else 46.dp, maxLinesCount = 2,
            textEmphasis = TextEmphasis(1.7f.dp), modifier = Modifier().fillMaxWidth().margin(left = edge + 10.dp, right = edge + 10.dp, top = 24.dp))
    }
    body.blocks.forEachIndexed { index, block ->
        val featured = block === section.featured
        val gap = when {
            index == 0 && title != null -> 16.dp
            quoted -> 19.dp
            index == 0 && featured -> 0.dp
            index == 0 -> 22.dp
            else -> 29.dp
        }
        if (featured) {
            Column(Modifier().fillMaxWidth().margin(top = gap)) {
                featuredMedia(block, page, section.type, cover, code, live)
            }
        } else {
            Column(Modifier().fillMaxWidth().margin(left = edge, right = edge, top = gap)) {
                when (block) {
                    is TextBlock -> Box(Modifier().fillMaxWidth()) {
                        if (!quoted && index == 0) contours(theme)
                        Column(Modifier().fillMaxWidth().margin(horizontal = 12.dp)) {
                            drawDynamicContent(block.content, page, textLimit = if (quoted) 34.dp else 39.dp)
                        }
                    }
                    is ImageGridBlock -> Box(Modifier().fillMaxWidth()) {
                        drawDynamicImages(block.images, page, flat = true, cornerRadius = 0.dp)
                        if (block.images.size == 1) cutCorners(theme.cardColor)
                    }
                    is MediaCardBlock -> attachment(block, page, quoted)
                    is RepostBlock -> relayQuote(block.embedded, page, quoted)
                    is PollBlock -> relayPoll(block, theme, quoted)
                }
            }
        }
    }
}

private fun Layout.relayQuote(origin: SourceUpdate?, page: DrawConfig, nested: Boolean) {
    val theme = page.theme
    relayPanel(theme, nested) {
        if (origin == null) {
            Text("原动态暂不可用", theme.mutedTextColor, 34.dp, modifier = Modifier().fillMaxWidth())
            return@relayPanel
        }
        val author = origin.publisher
        Row(Modifier().fillMaxWidth()) {
            relayIcon(RelayType.REPOST, theme.mutedTextColor)
            Avatar(face = page.image(author.avatar), faceBorderWidth = 2.dp,
                badge = author.avatarBadgeKey?.let { page.platformAssetImage(it, 100, 100) },
                modifier = Modifier().width(56.dp).height(56.dp).margin(horizontal = 16.dp))
            Text(author.name, theme.textColor, 34.dp, textEmphasis = TextEmphasis(1.dp),
                modifier = Modifier().fillWidth().margin(right = 14.dp))
            Text(origin.occurredAtEpochSeconds.formatTime("MM.dd  HH:mm"), theme.mutedTextColor, 27.dp)
        }
        val body = when (val payload = origin.payload) {
            is LivePayload -> payload.asLayoutBody(includeLiveStatus = true)
            is DynamicPayload -> payload.visibleLayoutBody(repost = true)
        }
        relayBody(body, page, RelaySection(RelayType.REPOST), quoted = true)
    }
}
