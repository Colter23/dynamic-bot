package top.colter.dynamic.draw.layout.starletter

import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.DRAW_BASE_WIDTH_DP
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawLayoutSuite
import top.colter.dynamic.draw.DrawScene
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.default.*
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.dynamic.draw.layout.InlineQrCode
import top.colter.dynamic.draw.layout.PlatformLogo
import top.colter.dynamic.draw.layout.RESERVATION_PREFIX
import top.colter.dynamic.draw.layout.asLayoutBody
import top.colter.dynamic.draw.layout.drawLogoImage
import top.colter.dynamic.draw.layout.platformLogo
import top.colter.dynamic.draw.layout.trailingCard
import top.colter.dynamic.draw.layout.visibleLayoutBody
import top.colter.dynamic.util.formatTime
import top.colter.skiko.*
import top.colter.skiko.data.AxisAlignment
import top.colter.skiko.data.Gradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

private val letterPadding = 34.dp

internal object StarLetterDrawLayoutSuite : DrawLayoutSuite {
    override val id = "starletter"
    override val name = "星笺布局"

    override fun render(scene: DrawScene, config: DrawConfig): Image {
        val update = when (scene) {
            is DrawScene.DynamicScene -> scene.update
            is DrawScene.LiveScene -> scene.update
        }
        val body = update.payload.visibleLayoutBody()
        val ticket = body.trailingCard()?.let { LetterMedia(it, config) }
        val logo = config.platformLogo()
        return config.letterCode(update.link, logo, inHeader = ticket == null).use { code ->
            renderLetter(update, body, ticket, config, code, logo)
        }
    }
}

private fun renderLetter(
    update: SourceUpdate,
    body: DynamicPayload,
    ticket: LetterMedia?,
    config: DrawConfig,
    code: InlineQrCode?,
    logo: PlatformLogo?,
): Image {
    val theme = config.theme
    val live = update.payload as? LivePayload
    // 时间栏和缩略图已经占用了一列，密集码放到作者栏，给窄屏票根留出文字宽度。
    val headerCode = code?.takeIf {
        ticket == null || (ticket.block.style != MediaCardStyle.LARGE && it.side > 270.px)
    }
    val orbitLogo = logo.takeIf { headerCode == null }
    val gallery = body.blocks.lastOrNull() as? ImageGridBlock
    val mixed = gallery?.images?.any { it.isVideoTile } == true
    val afterCard = body.blocks.getOrNull(body.blocks.lastIndex - 1) is MediaCardBlock
    val splitGallery = gallery != null && gallery.images.isNotEmpty() &&
        (afterCard || (!mixed && gallery.images.size > 1 && (body.blocks.size > 1 || !body.title.isNullOrBlank())))
    val label = when {
        live != null && ticket?.cover == null -> live.statusLabel()
        body.blocks.any { it is RepostBlock } -> "转发动态"
        ticket?.schedule != null && ticket.block.card.title.startsWith(RESERVATION_PREFIX) -> "直播预约"
        !mixed && gallery != null && gallery.images.size > 1 -> "${gallery.images.size} 张图片"
        else -> null
    }
    val time = live?.startedAtEpochSeconds ?: update.occurredAtEpochSeconds
    return View(
        fontRegistry = config.fontRegistry,
        modifier = Modifier().width(DRAW_BASE_WIDTH_DP).background(
            gradient = Gradient(LayoutAlignment.LEFT_TOP, LayoutAlignment.RIGHT_BOTTOM, theme.backgroundColors),
        ),
    ) {
        // 纸张先绘制，缺口位置在排版完成后从分隔行读取，避免预估富文本或封面的高度。
        var fold: Layout? = null
        val edgeTint = if (theme.mode == DrawThemeMode.DARK) 0.2f else 0.65f
        val glow = Gradient(
            LayoutAlignment.LEFT_TOP, LayoutAlignment.RIGHT_BOTTOM,
            listOf(peach.withAlpha(edgeTint * 0.55f), theme.primaryColor.withAlpha(0f), lilac.withAlpha(edgeTint)),
        )
        Canvas(
            Modifier().fillMaxWidth().height(1.dp)
                .overflowRatioHeight(1f, AxisAlignment.START)
                .background(gradient = glow),
        ) { bounds ->
            val center = fold?.let { (it.position.y + it.height / 2).px }
            drawStationery(bounds, theme, center, orbitLogo)
        }
        Column(Modifier().fillMaxWidth().margin(paperInset)) {
            letterAuthor(update.publisher, time, label, config, headerCode, logo)
            Column(Modifier().fillMaxWidth().padding(left = letterPadding, right = letterPadding, bottom = letterPadding)) {
                val main = if (splitGallery) body.copy(blocks = body.blocks.dropLast(1)) else body
                val textLimit = if (body.blocks.any { it !is TextBlock }) 39.dp else null
                letterContent(main, config, ticket, textLimit)
                if (ticket != null || splitGallery) {
                    Box(Modifier().fillMaxWidth().height(60.dp)) {
                        fold = this
                        Canvas(Modifier().fillMaxSize()) { drawLetterDivider(it, theme) }
                    }
                }
                if (ticket != null) {
                    letterTicket(ticket, config, code.takeIf { headerCode == null }, statusInHeader = live != null)
                } else if (splitGallery) {
                    drawDynamicImages(gallery.images, config, flat = true)
                }
            }
        }
    }
}

private fun Layout.letterContent(body: DynamicPayload, config: DrawConfig, ticket: LetterMedia?, textLimit: Dp?) {
    val title = body.title?.takeIf { it.isNotBlank() }
    if (title != null) drawDynamicTitle(title, body.blocks, config)
    body.blocks.forEachIndexed { index, block ->
        val last = index == body.blocks.lastIndex
        val gap = when {
            // 转发内的图文、非末尾的附件没有纸边缺口，仍要与上一张卡片的简介隔开。
            body.blocks.getOrNull(index - 1) is MediaCardBlock && (block is ImageGridBlock || block is TextBlock) -> {
                Canvas(Modifier().fillMaxWidth().height(46.dp)) { drawLetterDivider(it, config.theme, secondary = true) }
                0.dp
            }
            index > 0 || title != null -> 28.dp
            else -> 0.dp
        }
        if (last && ticket != null && block is MediaCardBlock) {
            ticket.largeCover?.let { letterCover(ticket.block.card, it, config, gap) }
            return@forEachIndexed
        }
        Column(Modifier().fillMaxWidth().margin(top = gap)) {
            when (block) {
                is TextBlock -> drawDynamicContent(block.content, config, textLimit = textLimit)
                is ImageGridBlock -> if (block.images.isNotEmpty()) drawDynamicImages(block.images, config, flat = true)
                is RepostBlock -> letterQuote(block, config, ticket.takeIf { last })
                is MediaCardBlock -> {
                    val media = LetterMedia(block, config)
                    media.largeCover?.let {
                        letterCover(block.card, it, config, 0.dp)
                        Box(Modifier().height(20.dp).fillMaxWidth())
                    }
                    letterTicket(media, config, code = null)
                }
                is PollBlock -> drawDynamicBlocks(listOf(block), config)
            }
        }
    }
}

private fun Layout.letterQuote(block: RepostBlock, config: DrawConfig, ticket: LetterMedia?) {
    val origin = block.embedded
    val theme = config.theme
    if (origin == null) {
        Text("原动态暂不可用", color = theme.mutedTextColor, fontSize = 32.dp)
        return
    }
    val tint = Gradient(
        LayoutAlignment.LEFT, LayoutAlignment.RIGHT,
        listOf(theme.primaryColor.withAlpha(0.09f), theme.primaryColor.withAlpha(0f)),
    )
    val stripe = Gradient(LayoutAlignment.TOP, LayoutAlignment.BOTTOM, listOf(theme.primaryColor, lilac))
    Box(Modifier().fillMaxWidth().background(gradient = tint)) {
        Box(
            Modifier().width(7.dp).height(1.dp)
                .overflowRatioHeight(1f, AxisAlignment.START)
                .radius(4.dp)
                .background(gradient = stripe),
        )
        Column(Modifier().fillMaxWidth().padding(top = 18.dp, left = 34.dp, bottom = 18.dp, right = 8.dp)) {
            val author = origin.publisher
            Row(Modifier().fillMaxWidth().margin(bottom = 16.dp)) {
                Avatar(
                    face = config.image(author.avatar),
                    badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) },
                    faceBorderWidth = 2.dp,
                    modifier = Modifier().width(56.dp).height(56.dp).margin(right = 16.dp),
                )
                Text(
                    author.name, theme.linkColor, 34.dp,
                    alignment = LayoutAlignment.LEFT,
                    modifier = Modifier().fillWidth().margin(right = 12.dp),
                )
                Text(
                    origin.occurredAtEpochSeconds.formatTime("yyyy.MM.dd  HH:mm"), theme.mutedTextColor, 26.dp,
                    alignment = LayoutAlignment.RIGHT,
                )
            }
            val body = when (val payload = origin.payload) {
                is LivePayload -> payload.asLayoutBody(includeLiveStatus = true)
                is DynamicPayload -> payload.visibleLayoutBody(repost = true)
            }
            letterContent(body, config, ticket, textLimit = 34.dp)
        }
    }
}

private fun Layout.letterAuthor(
    author: PublisherInfo,
    time: Long,
    label: String?,
    config: DrawConfig,
    code: InlineQrCode?,
    logo: PlatformLogo?,
) {
    val theme = config.theme
    // 头像和文字单独居中，二维码只参与作者栏高度计算。
    val right = when {
        code != null -> code.side.toDp() + headerCodeInset + 24.dp
        logo != null -> 260.dp
        else -> 40.dp
    }
    Box(Modifier().fillMaxWidth().padding(bottom = if (code == null) 36.dp else 22.dp)) {
        if (code != null) drawLetterCode(code, theme, inHeader = true)
        Row(
            Modifier().fillMaxWidth().padding(top = 30.dp, left = 35.dp, right = right),
            alignment = LayoutAlignment.LEFT_TOP,
        ) {
            letterAuthorDetails(author, time, label, config, code, logo)
        }
    }
}

private fun Layout.letterAuthorDetails(
    author: PublisherInfo,
    time: Long,
    label: String?,
    config: DrawConfig,
    code: InlineQrCode?,
    logo: PlatformLogo?,
) {
    val theme = config.theme
    val badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) }
    val pendant = author.pendant?.let(config::image)
    Box(Modifier().width(124.dp).height(124.dp).margin(right = 32.dp), alignment = LayoutAlignment.LEFT) {
        val ring = Gradient(
            LayoutAlignment.LEFT_BOTTOM, LayoutAlignment.RIGHT_TOP, listOf(lilac, theme.primaryColor, peach),
        )
        Box(Modifier().fillMaxSize().circle().background(gradient = ring))
        val size = if (pendant == null) 115.dp else 142.dp
        Avatar(
            face = config.image(author.avatar), pendant = pendant, badge = badge,
            alignment = LayoutAlignment.CENTER,
            modifier = Modifier().width(size).height(size),
        )
        if (badge == null && pendant == null) {
            Canvas(Modifier().width(42.dp).height(42.dp).offset(x = 8.dp, y = 3.dp), LayoutAlignment.RIGHT_BOTTOM) {
                drawAvatarStar(it, theme)
            }
        }
    }
    Column(Modifier().fillWidth(), alignment = LayoutAlignment.LEFT) {
        // 小倍率的长链接需要更宽的二维码，剩余窄栏里分行显示时间和类型。
        val compact = code != null && code.side > 330.px
        Row(Modifier().fillMaxWidth()) {
            if (code != null && code.stamp == null && logo != null) {
                Canvas(Modifier().width(50.dp).height(44.dp).margin(right = 10.dp), LayoutAlignment.LEFT) {
                    drawLogoImage(logo.image, it, theme.linkColor.takeIf { logo.wordmark })
                }
            }
            Text(
                text = author.name,
                color = theme.textColor,
                fontSize = if (compact) 38.dp else 46.dp,
                maxLinesCount = if (compact) 2 else 1,
                textEmphasis = TextEmphasis(1.65f.dp),
                modifier = Modifier().fillWidth(),
            )
        }
        if (compact) {
            Text(time.formatTime("yyyy.MM.dd  HH:mm"), theme.mutedTextColor, 26.dp,
                modifier = Modifier().fillMaxWidth().margin(top = 4.dp))
            if (label != null) Text(label, theme.linkColor, 26.dp, modifier = Modifier().fillMaxWidth())
        } else {
            Row(Modifier().fillMaxWidth().margin(top = 4.dp)) {
                Text(time.formatTime("yyyy.MM.dd  HH:mm:ss"), theme.mutedTextColor, 29.dp)
                if (label != null) {
                    Text("  ·  $label", theme.linkColor, 29.dp, modifier = Modifier().fillWidth())
                }
            }
        }
    }
}
