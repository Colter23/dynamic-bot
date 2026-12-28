package top.colter.dynamic.draw.layout.default

import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.DynamicBlock
import top.colter.dynamic.core.data.DynamicBlockRole
import top.colter.dynamic.core.data.DynamicMediaCardKind
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.ImageGridBlock
import top.colter.dynamic.core.data.ImageItem
import top.colter.dynamic.core.data.MediaCardBlock
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.link.LinkKinds
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DRAW_BASE_WIDTH_DP
import top.colter.dynamic.draw.layout.InlineQrCode
import top.colter.dynamic.draw.layout.default.component.defaultCodeSize
import top.colter.dynamic.draw.linkPreviewKind
import top.colter.dynamic.util.formatTime
import top.colter.skiko.Dp
import top.colter.skiko.Modifier
import top.colter.skiko.background
import top.colter.skiko.border
import top.colter.skiko.data.Gradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.dp
import top.colter.skiko.fillMaxWidth
import top.colter.skiko.layout.Column
import top.colter.skiko.layout.Layout
import top.colter.skiko.layout.View
import top.colter.skiko.margin
import top.colter.skiko.padding
import top.colter.skiko.width

internal enum class DynamicRenderMode {
    ROOT,
    FORWARD,
}

private val scenePadding: Dp = 20.dp
private val contentSpacing: Dp = 20.dp
private val cardPadding: Dp = 20.dp
private val cardBorderWidth: Dp = 3.dp
private val cardRadius: Dp = 15.dp

internal fun renderDefaultDynamic(update: SourceUpdate, config: DrawConfig): Image =
    config.authorCode(update.link, defaultCodeSize).use { code ->
        View(
            fontRegistry = config.fontRegistry,
            modifier = Modifier()
                .width(DRAW_BASE_WIDTH_DP)
                .padding(scenePadding)
                .background(
                    gradient = Gradient(
                        LayoutAlignment.LEFT_TOP,
                        LayoutAlignment.RIGHT_BOTTOM,
                        config.theme.backgroundColors,
                    )
                )
        ) {
            DefaultDynamicView(update, config, code = code)
        }
    }

internal fun Layout.DefaultDynamicView(
    update: SourceUpdate,
    config: DrawConfig,
    mode: DynamicRenderMode = DynamicRenderMode.ROOT,
    topSpacing: Dp = contentSpacing,
    code: InlineQrCode? = null,
) {
    val payload = update.payload as? DynamicPayload ?: return
    val title = payload.title?.takeIf { it.isNotBlank() }
    val blocks = orderDynamicBlocksForLayout(payload.blocks)
    val hasBlocks = blocks.isNotEmpty()
    val hasBodyContent = title != null || hasBlocks
    val drawBlocksWithoutContentCard = shouldDrawBlocksWithoutContentCard(update, title, blocks, mode)

    Column(modifier = Modifier().fillMaxWidth()) {
        if (mode == DynamicRenderMode.ROOT) {
            drawPublisher(
                publisher = update.publisher,
                time = update.occurredAtEpochSeconds.authorTime(code),
                code = code,
                config = config,
                mode = mode,
            )
        }

        if (hasBodyContent || mode == DynamicRenderMode.FORWARD) {
            if (drawBlocksWithoutContentCard) {
                Column(
                    modifier = Modifier()
                        .fillMaxWidth()
                        .margin(top = topSpacing)
                ) {
                    drawDynamicBlocks(blocks, config, mode)
                }
            } else {
                Column(
                    modifier = Modifier()
                        .fillMaxWidth()
                        .margin(top = topSpacing)
                        .padding(cardPadding)
                        .background(config.theme.cardColor)
                        .border(cardBorderWidth, cardRadius, config.theme.borderColor)
                ) {
                    if (mode == DynamicRenderMode.FORWARD) {
                        drawPublisher(
                            publisher = update.publisher,
                            time = update.occurredAtEpochSeconds.formatTime,
                            config = config,
                            mode = mode,
                        )
                    }

                    title?.let {
                        drawDynamicTitle(
                            title = it,
                            blocks = blocks,
                            config = config,
                            bottomSpacing = if (hasBlocks) contentSpacing else 0.dp,
                        )
                    }
                    if (hasBlocks) {
                        drawDynamicBlocks(blocks, config, mode)
                    }
                }
            }
        }
    }
}

private fun shouldDrawBlocksWithoutContentCard(
    update: SourceUpdate,
    title: String?,
    blocks: List<DynamicBlock>,
    mode: DynamicRenderMode,
): Boolean {
    if (mode != DynamicRenderMode.ROOT || title != null || blocks.size != 1) return false
    val kind = update.linkPreviewKind ?: return false
    if (kind != LinkKinds.VIDEO && kind != LinkKinds.LIVE) return false

    val card = blocks.singleOrNull() as? MediaCardBlock ?: return false
    return card.card.kind == DynamicMediaCardKind.VIDEO || card.card.kind == DynamicMediaCardKind.LIVE
}

internal fun orderDynamicBlocksForLayout(blocks: List<DynamicBlock>): List<DynamicBlock> {
    val ordered = blocks.filterNot { it.role == DynamicBlockRole.ADDITIONAL } +
        blocks.filter { it.role == DynamicBlockRole.ADDITIONAL }
    if (ordered.none { it.isInlineVideo() }) return ordered

    // 只转换绘图副本。普通图片和视频封面共用一个网格，卡片、正文和引用均结束当前组。
    return buildList {
        var index = 0
        while (index < ordered.size) {
            val start = index
            val role = ordered[start].role
            var hasVideo = false
            while (index < ordered.size && ordered[index].role == role) {
                val block = ordered[index]
                if (block.isInlineVideo()) hasVideo = true else if (block !is ImageGridBlock) break
                index++
            }
            if (index == start) add(ordered[index++])
            else if (!hasVideo) addAll(ordered.subList(start, index))
            else add(ImageGridBlock(ordered.subList(start, index).flatMap { it.galleryItems() }, role = role))
        }
    }
}

private fun DynamicBlock.isInlineVideo(): Boolean =
    this is MediaCardBlock && card.kind == DynamicMediaCardKind.VIDEO && sourceKind == "inline.video"

private fun DynamicBlock.galleryItems(): List<ImageItem> {
    if (this is ImageGridBlock) return images
    val video = (this as MediaCardBlock).card
    val cover = video.cover?.copy(kind = MediaKind.COVER) ?: MediaRef("", MediaKind.COVER)
    val duration = video.durationSeconds?.takeIf { it > 0 }?.toDurationText()
    return listOf(ImageItem(cover, badge = duration ?: "视频"))
}

internal val ImageItem.isVideoTile: Boolean get() = image.kind == MediaKind.COVER
