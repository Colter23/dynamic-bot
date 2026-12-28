package top.colter.dynamic.draw.layout.minimal

import org.jetbrains.skia.Image
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.LivePayload
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DRAW_BASE_WIDTH_DP
import top.colter.dynamic.draw.layout.default.DynamicRenderMode
import top.colter.dynamic.draw.layout.default.authorCode
import top.colter.dynamic.draw.layout.default.authorOrnament
import top.colter.dynamic.draw.layout.default.authorTime
import top.colter.dynamic.draw.layout.default.component.AuthorContent
import top.colter.dynamic.draw.layout.default.component.minimalAuthorContentStyle
import top.colter.dynamic.draw.layout.default.component.minimalCodeSize
import top.colter.dynamic.draw.layout.default.drawDynamicBlocks
import top.colter.dynamic.draw.layout.default.drawDynamicTitle
import top.colter.dynamic.draw.layout.default.drawLiveMediaCard
import top.colter.dynamic.draw.layout.default.orderDynamicBlocksForLayout
import top.colter.skiko.Dp
import top.colter.skiko.Modifier
import top.colter.skiko.background
import top.colter.skiko.border
import top.colter.skiko.data.Gradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.dp
import top.colter.skiko.fillMaxWidth
import top.colter.skiko.height
import top.colter.skiko.layout.Column
import top.colter.skiko.layout.Layout
import top.colter.skiko.layout.View
import top.colter.skiko.margin
import top.colter.skiko.padding
import top.colter.skiko.width

private val scenePadding: Dp = 20.dp
private val contentSpacing: Dp = 20.dp
private val cardPadding: Dp = 20.dp
private val cardBorderWidth: Dp = 3.dp
private val cardRadius: Dp = 15.dp

internal fun renderMinimalDynamic(update: SourceUpdate, config: DrawConfig): Image {
    val payload = update.payload as? DynamicPayload
    val title = payload?.title?.takeIf { it.isNotBlank() }
    val blocks = orderDynamicBlocksForLayout(payload?.blocks.orEmpty())
    return minimalCard(update, config, update.occurredAtEpochSeconds, title != null || blocks.isNotEmpty()) {
        title?.let {
            drawDynamicTitle(
                title = it,
                blocks = blocks,
                config = config,
                bottomSpacing = if (blocks.isNotEmpty()) contentSpacing else 0.dp,
            )
        }
        if (blocks.isNotEmpty()) drawDynamicBlocks(blocks, config, DynamicRenderMode.ROOT)
    }
}

internal fun renderMinimalLive(update: SourceUpdate, config: DrawConfig): Image {
    val live = update.payload as? LivePayload
    val time = live?.startedAtEpochSeconds ?: update.occurredAtEpochSeconds
    return minimalCard(update, config, time, live != null) {
        if (live != null) {
            drawLiveMediaCard(
                live = live,
                cover = live.cover?.let(config::image),
                config = config,
                modifier = Modifier().fillMaxWidth(),
            )
        }
    }
}

private fun minimalCard(
    update: SourceUpdate,
    config: DrawConfig,
    time: Long,
    hasContent: Boolean,
    content: Layout.() -> Unit,
): Image = config.authorCode(update.link, minimalCodeSize).use { code ->
    val style = minimalAuthorContentStyle(code != null, config.theme)
    val publisher = update.publisher
    View(
        fontRegistry = config.fontRegistry,
        modifier = Modifier()
            .width(DRAW_BASE_WIDTH_DP)
            .padding(scenePadding)
            .background(gradient = Gradient(LayoutAlignment.LEFT_TOP, LayoutAlignment.RIGHT_BOTTOM, config.theme.backgroundColors)),
    ) {
        Column(
            modifier = Modifier()
                .fillMaxWidth()
                .padding(cardPadding)
                .background(config.theme.cardColor)
                .border(cardBorderWidth, cardRadius, config.theme.borderColor),
        ) {
            AuthorContent(
                face = config.image(publisher.avatar),
                pendant = publisher.pendant?.let(config::image),
                ornament = config.authorOrnament(code),
                qrCode = code,
                name = publisher.name,
                time = time.authorTime(code),
                badge = publisher.avatarBadgeKey?.let { config.platformAssetImage(it, width = 100, height = 100) },
                style = style,
                modifier = Modifier().fillMaxWidth().height(code?.slot ?: style.height)
                    .margin(bottom = if (hasContent) contentSpacing else 0.dp),
            )
            content()
        }
    }
}
