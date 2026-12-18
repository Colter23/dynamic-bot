package top.colter.dynamic.draw.layout.starletter

import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.roundToInt
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.DRAW_BASE_WIDTH_DP
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawLayoutSuite
import top.colter.dynamic.draw.DrawScene
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.default.*
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.dynamic.draw.resource.qrCode
import top.colter.dynamic.util.formatMetricInfo
import top.colter.dynamic.util.formatTime
import top.colter.skiko.*
import top.colter.skiko.data.AxisAlignment
import top.colter.skiko.data.Gradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal object StarLetterDrawLayoutSuite : DrawLayoutSuite {
    override val id = "starletter"
    override val name = "星笺布局"

    override fun render(scene: DrawScene, config: DrawConfig): Image {
        val update = when (scene) {
            is DrawScene.DynamicScene -> scene.update
            is DrawScene.LiveScene -> scene.update
        }
        val body = update.payload.asLetterBody()
        val ticket = body.trailingCard()
        val link = update.link?.takeIf { config.settings.ornament == DrawOrnament.QRCODE && it.isNotBlank() }
        val code = link?.let { letterQrCode(it, inHeader = ticket == null) }
        return code.use { renderLetter(update, body, ticket, config, it) }
    }
}

private fun letterQrCode(link: String, inHeader: Boolean): Image? {
    // 长图的整图识别采样间隔较大，作者栏给定位图案多留一些像素。
    // 82 px 可容纳 33 个模块和两侧各 4 格留白，每格 2 px。
    val target = if (inHeader) 200.dp else 164.dp
    val side = target.px.roundToInt().coerceAtLeast(82)
    val image = try {
        qrCode(link, Color.BLACK, Color.WHITE, size = side, margin = 4, correction = ErrorCorrectionLevel.M)
    } catch (_: WriterException) {
        return null
    }
    if (image.width <= side) return image
    // ZXing 对过长的链接可能返回比指定尺寸更大的矩阵，此时回退为平台标识。
    image.close()
    return null
}

private fun renderLetter(
    update: SourceUpdate,
    body: DynamicPayload,
    ticket: MediaCardBlock?,
    config: DrawConfig,
    code: Image?,
): Image {
    val theme = config.theme
    val live = update.payload as? LivePayload
    val schedule = ticket?.schedule()
    val gallery = body.blocks.lastOrNull() as? ImageGridBlock
    val splitGallery = gallery != null && gallery.images.size > 1 && (body.blocks.size > 1 || !body.title.isNullOrBlank())
    val label = when {
        live != null && live.cover == null -> live.statusLabel()
        body.blocks.any { it is RepostBlock } -> "转发动态"
        schedule != null && ticket.card.title.startsWith(RESERVATION_PREFIX) -> "直播预约"
        gallery != null && gallery.images.size > 1 -> "${gallery.images.size} 张图片"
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
            drawStationery(bounds, theme, center)
        }
        Column(Modifier().fillMaxWidth().margin(paperInset).padding(left = 34.dp, right = 34.dp, bottom = 34.dp)) {
            letterAuthor(update.publisher, time, label, config, code.takeIf { ticket == null })
            val main = if (splitGallery) body.copy(blocks = body.blocks.dropLast(1)) else body
            letterContent(main, config, ticket)
            if (ticket != null || splitGallery) {
                Box(Modifier().fillMaxWidth().height(74.dp)) { fold = this }
            }
            if (ticket != null) {
                letterTicket(ticket, schedule, config, code)
            } else if (splitGallery) {
                drawDynamicImages(gallery.images, config, flat = true)
            }
        }
    }
}

private fun SourcePayload.asLetterBody(): DynamicPayload = when (this) {
    is DynamicPayload -> copy(blocks = orderDynamicBlocksForLayout(blocks))
    is LivePayload -> {
        val card = DynamicMediaCard(
            kind = DynamicMediaCardKind.LIVE,
            title = title.ifBlank { "直播" },
            description = area.orEmpty(),
            cover = cover,
            badge = statusLabel().takeIf { cover != null },
            info = metrics.formatMetricInfo(),
        )
        DynamicPayload(blocks = listOf(MediaCardBlock(card, MediaCardStyle.LARGE)))
    }
}

// 转发末尾的预约也可以作为整张星笺的票根。中途出现的附件保留在原位置。
private fun DynamicPayload.trailingCard(): MediaCardBlock? = when (val last = blocks.lastOrNull()) {
    is MediaCardBlock -> last
    is RepostBlock -> (last.embedded?.payload as? DynamicPayload)?.asLetterBody()?.trailingCard()
    else -> null
}

private fun Layout.letterContent(body: DynamicPayload, config: DrawConfig, ticket: MediaCardBlock?) {
    val title = body.title?.takeIf { it.isNotBlank() }
    if (title != null) drawDynamicTitle(title, body.blocks, config)
    body.blocks.forEachIndexed { index, block ->
        val last = index == body.blocks.lastIndex
        val gap = if (index > 0 || title != null) 28.dp else 0.dp
        if (last && ticket != null && block is MediaCardBlock) {
            if (ticket.style == MediaCardStyle.LARGE && ticket.card.cover != null) {
                letterCover(ticket.card, config, gap)
            }
            return@forEachIndexed
        }
        Column(Modifier().fillMaxWidth().margin(top = gap)) {
            when (block) {
                is TextBlock -> drawDynamicContent(block.content, config)
                is ImageGridBlock -> if (block.images.isNotEmpty()) drawDynamicImages(block.images, config, flat = true)
                is RepostBlock -> letterQuote(block, config, ticket.takeIf { last })
                is MediaCardBlock -> {
                    if (block.style == MediaCardStyle.LARGE && block.card.cover != null) {
                        letterCover(block.card, config, 0.dp)
                        Box(Modifier().height(20.dp).fillMaxWidth())
                    }
                    letterTicket(block, block.schedule(), config, code = null)
                }
                is PollBlock -> drawDynamicBlocks(listOf(block), config)
            }
        }
    }
}

private fun Layout.letterQuote(block: RepostBlock, config: DrawConfig, ticket: MediaCardBlock?) {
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
            letterContent(origin.payload.asLetterBody(), config, ticket)
        }
    }
}

private fun Layout.letterAuthor(
    author: PublisherInfo,
    time: Long,
    label: String?,
    config: DrawConfig,
    code: Image?,
) {
    val theme = config.theme
    val badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) }
    val pendant = author.pendant?.let(config::image)
    val padding = if (code == null) 36.dp else 18.dp
    Row(Modifier().fillMaxWidth().padding(top = padding, left = 10.dp, right = 6.dp, bottom = padding)) {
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
            Text(
                text = author.name,
                color = theme.textColor,
                fontSize = 46.dp,
                textEmphasis = TextEmphasis(1.65f.dp),
                modifier = Modifier().fillMaxWidth(),
            )
            Row(Modifier().fillMaxWidth().margin(top = 4.dp)) {
                Text(time.formatTime("yyyy.MM.dd  HH:mm:ss"), theme.mutedTextColor, 29.dp)
                if (label != null) {
                    Text("  ·  $label", theme.linkColor, 29.dp, modifier = Modifier().fillWidth())
                }
            }
        }
        when {
            code != null -> letterCode(code)
            config.settings.ornament != DrawOrnament.NONE -> letterLogo(config)
        }
    }
}
