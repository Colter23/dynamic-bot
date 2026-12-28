package top.colter.dynamic.draw.layout.default

import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PathBuilder
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.layout.default.component.Media
import top.colter.dynamic.draw.layout.default.component.MediaCardColors
import top.colter.dynamic.draw.layout.default.component.MediaLabelText
import top.colter.dynamic.draw.layout.default.component.MediaMini
import top.colter.dynamic.draw.layout.default.component.MediaSmall
import top.colter.dynamic.draw.layout.default.component.mediaCardColors
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Ratio
import top.colter.skiko.data.Shadow
import top.colter.skiko.layout.*

private val attachmentSpacing: Dp = 20.dp
private val mediaCardSpacing: Dp = 28.dp
private const val singleLongImagePreviewRatio: Float = 1f / 2f

internal fun Layout.drawDynamicBlocks(
    blocks: List<DynamicBlock>,
    config: DrawConfig,
    mode: DynamicRenderMode = DynamicRenderMode.ROOT,
    bottomSpacing: Dp = 0.dp,
) {
    blocks.forEachIndexed { index, block ->
        val blockBottomSpacing = blockBottomSpacing(
            block = block,
            nextBlock = blocks.getOrNull(index + 1),
            isLast = index == blocks.lastIndex,
            bottomSpacing = bottomSpacing,
        )
        val modifier = Modifier()
            .fillMaxWidth()
            .margin(bottom = blockBottomSpacing)

        when (block) {
            is TextBlock -> drawDynamicContent(block.content, config, bottomSpacing = blockBottomSpacing)
            is ImageGridBlock -> drawDynamicImages(block.images, config, modifier)
            is MediaCardBlock -> drawDynamicMediaCard(block, config, modifier)
            is PollBlock -> drawDynamicPoll(block, config, modifier)
            is RepostBlock -> block.embedded?.let { origin ->
                Column(modifier = modifier) {
                    DefaultDynamicView(
                        update = origin,
                        config = config,
                        mode = DynamicRenderMode.FORWARD,
                        topSpacing = 0.dp,
                    )
                }
            }
        }
    }
}

private fun blockBottomSpacing(
    block: DynamicBlock,
    nextBlock: DynamicBlock?,
    isLast: Boolean,
    bottomSpacing: Dp,
): Dp {
    if (isLast) return bottomSpacing
    return if (block is MediaCardBlock && nextBlock is MediaCardBlock) {
        mediaCardSpacing
    } else {
        attachmentSpacing
    }
}


internal fun Layout.drawDynamicImages(
    pics: List<ImageItem>,
    config: DrawConfig,
    modifier: Modifier = Modifier().fillMaxWidth(),
    flat: Boolean = false,
    cornerRadius: Dp = if (pics.size == 1) 24.dp else 15.dp,
) {
    val colors = mediaCardColors(config.theme)
    val imgModifier = Modifier()
    if (!flat) {
        imgModifier.background(colors.cardColor).border(2.dp, 10.dp, colors.borderColor).shadows(Shadow.ELEVATION_1)
    }
    if (pics.size == 1) imgModifier.fillMaxWidth()
    val lineCount = if (pics.size == 1) 1 else if (pics.size == 2 || pics.size == 4) 2 else 3
    Grid(
        maxLineCount = lineCount,
        space = if (flat) 11.dp else 15.dp,
        lockRatio = pics.size != 1,
        modifier = modifier
    ) {
        for (pic in pics) {
            drawDynamicImageTile(
                pic = pic,
                image = pic.tileImage(config),
                lineCount = lineCount,
                colors = colors,
                flatRadius = cornerRadius.takeIf { flat },
                modifier = imgModifier
            )
        }
    }
}

internal fun ImageItem.tileImage(config: DrawConfig): Image? =
    if (isVideoTile) image.takeIf { it.uri.isNotBlank() }?.let(config.imageResolver::imageOrNull)
    else config.image(image)

internal fun Layout.drawDynamicImageTile(
    pic: ImageItem,
    image: Image?,
    lineCount: Int,
    colors: MediaCardColors,
    flatRadius: Dp?,
    modifier: Modifier,
) = Box(modifier = modifier) {
    val badge = pic.badge
    val cropTop = image != null && pic.isLongImage(image)
    val ratio = when {
        lineCount > 1 -> Ratio.SQUARE
        cropTop -> singleLongImagePreviewRatio
        else -> 0f
    }
    val imgModifier = if (flatRadius != null) {
        Modifier().radius(flatRadius)
    } else {
        Modifier().border(2.dp, 10.dp, colors.coverBorderColor)
    }

    if (image == null) {
        // 视频封面缺失时保留原位置和播放标识，单独的视频只占一行。
        if (lineCount == 1) imgModifier.height(90.dp) else imgModifier.aspectRatio(Ratio.SQUARE)
        Box(imgModifier.fillMaxWidth().background(colors.accentColor.withAlpha(0.12f)))
    } else {
        if (ratio == 0f && image.height > image.width * 2) imgModifier.maxHeight(2000.dp)
        Image(
            image = image,
            ratio = ratio,
            cropAlignment = if (cropTop) LayoutAlignment.TOP else LayoutAlignment.CENTER,
            modifier = imgModifier,
        )
    }

    // 绘制右下角标签
    if (!badge.isNullOrBlank()) {
        val badgeFontSize = (36 - 6 * lineCount).dp
        val badgeLineHeight = (48 - 8 * lineCount).dp
        Row(
            alignment = if (image == null) LayoutAlignment.CENTER else LayoutAlignment.RIGHT_BOTTOM,
            modifier = Modifier()
                .margin((25 - 5 * lineCount).dp)
                .padding(horizontal = (20 - 3 * lineCount).dp)
                .background(color = colors.overlayPillColor)
                .radius((13 - 2 * lineCount).dp)
        ) {
            if (pic.isVideoTile) playIcon(colors.overlayTextColor, badgeFontSize)
            MediaLabelText(
                text = badge,
                fontSize = badgeFontSize,
                lineHeight = badgeLineHeight,
                color = colors.overlayTextColor,
                maxWidth = 500.dp,
            )
        }
    }
}

internal fun Layout.playIcon(color: Int, size: Dp = 30.dp) {
    Canvas(Modifier().width(size * 0.73f).height(size * 0.83f).margin(right = size * 0.4f), LayoutAlignment.LEFT) { rect ->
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

private fun ImageItem.isLongImage(image: Image): Boolean {
    val width = width ?: image.width
    val height = height ?: image.height
    return width > 0 && height > width * 2
}

private fun Layout.drawDynamicMediaCard(
    block: MediaCardBlock,
    config: DrawConfig,
    modifier: Modifier = Modifier().fillMaxWidth(),
) {
    val card = block.card
    val cover = card.cover?.let(config::image)
    val duration = card.durationSeconds?.toDurationText().orEmpty()
    val colors = mediaCardColors(config.theme)
    val info = card.info ?: listOf(card.metricText("play", "播放"), card.metricText("danmaku", "弹幕"))
        .filter { it.isNotBlank() }
        .joinToString(" ")
    when (block.style) {
        MediaCardStyle.LARGE -> {
            if (cover == null) {
                MediaSmall(
                    cover = null,
                    title = card.title,
                    desc = card.description,
                    duration = duration,
                    badge = card.badge.orEmpty(),
                    colors = colors,
                    modifier = modifier,
                )
            } else {
                Media(
                    cover = cover,
                    title = card.title,
                    desc = card.description,
                    duration = duration,
                    badge = card.badge.orEmpty(),
                    info = info,
                    coverRatio = card.coverRatio ?: Ratio.COVER_1,
                    colors = colors,
                    modifier = modifier,
                )
            }
        }
        MediaCardStyle.SMALL -> MediaSmall(
            cover = cover,
            title = card.title,
            desc = card.description,
            duration = duration,
            badge = card.badge.orEmpty(),
            coverRatio = card.coverRatio ?: Ratio.COVER_2,
            colors = colors,
            modifier = modifier,
        )
        MediaCardStyle.MINI -> MediaMini(
            cover = cover,
            title = card.title,
            desc = card.description,
            badge = card.badge.orEmpty(),
            coverRatio = card.coverRatio ?: Ratio.COVER_2,
            colors = colors,
            modifier = modifier,
        )
    }
}

private fun Layout.drawDynamicPoll(
    poll: PollBlock,
    config: DrawConfig,
    modifier: Modifier = Modifier().fillMaxWidth(),
) {
    val options = poll.options.joinToString("\n") { option ->
        listOfNotNull(option.text, option.displayVotes).joinToString(" ")
    }.ifBlank { poll.status.name }
    MediaSmall(
        cover = null,
        title = poll.title,
        desc = options,
        badge = "投票",
        colors = mediaCardColors(config.theme),
        modifier = modifier,
    )
}

private fun DynamicMediaCard.metricText(key: String, suffix: String): String {
    val value = metrics.firstOrNull { it.key == key }?.display.orEmpty()
    return if (value.isBlank()) "" else "$value$suffix"
}

internal fun Long.toDurationText(): String {
    val minutes = this / 60
    val seconds = this % 60
    return "%02d:%02d".format(minutes, seconds)
}
