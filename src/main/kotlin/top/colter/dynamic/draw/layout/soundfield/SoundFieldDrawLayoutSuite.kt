package top.colter.dynamic.draw.layout.soundfield

import org.jetbrains.skia.Image
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.draw.*
import top.colter.dynamic.draw.layout.*
import top.colter.dynamic.draw.layout.default.*
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.dynamic.draw.layout.default.component.mediaCardColors
import top.colter.dynamic.util.formatTime
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

private val edge = 52.dp

internal object SoundFieldDrawLayoutSuite : DrawLayoutSuite {
    override val id = "soundfield"
    override val name = "声场布局"

    override fun render(scene: DrawScene, config: DrawConfig): Image {
        val update = when (scene) {
            is DrawScene.DynamicScene -> scene.update
            is DrawScene.LiveScene -> scene.update
        }
        val body = update.payload.soundFieldBody()
        val live = update.payload as? LivePayload
        val sleeve = body.sleeve(config, update)
        val paper = sleeve.palette.paper(config.theme)
        val page = config.copy(theme = paper.theme)
        val time = live?.startedAtEpochSeconds ?: update.occurredAtEpochSeconds
        val ticket = body.trailingCard() != null
        val left = if (sleeve.onPicture) edge else edge + spineWidth
        val codeSize = when {
            // 单图和图集的长页需要更大的定位图案，以便整页扫码。
            body.blocks.any { it is ImageGridBlock } -> 226.dp
            body.blocks.any { it is RepostBlock } -> 200.dp
            else -> 180.dp
        }
        return config.inlineQrCode(update.link, codeSize).use { code ->
            View(fontRegistry = page.fontRegistry, modifier = Modifier().width(DRAW_BASE_WIDTH_DP)) {
                soundPaper(paper)
                if (!sleeve.onPicture) sleeveSpine(sleeve, page.theme)
                Column(Modifier().fillMaxWidth().padding(left = left, right = edge, top = edge, bottom = 40.dp)) {
                    soundAuthor(update.publisher, time, page)
                    soundBody(body, page, sleeve, code.takeIf { ticket })
                    if (!ticket) soundSignature(page.theme.textColor, code)
                }
            }
        }
    }
}

private fun Layout.soundAuthor(author: PublisherInfo, time: Long, config: DrawConfig) {
    val theme = config.theme
    val size = if (author.pendant == null) 98.dp else 128.dp
    Row(Modifier().fillMaxWidth()) {
        Avatar(
            face = config.image(author.avatar), pendant = author.pendant?.let(config::image),
            badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) },
            faceBorderWidth = 3.dp, alignment = LayoutAlignment.LEFT,
            modifier = Modifier().width(size).height(size).margin(right = 26.dp),
        )
        Column(Modifier().fillWidth().margin(right = 18.dp)) {
            Text(author.name, theme.textColor, 41.dp, textEmphasis = TextEmphasis(1.7f.dp),
                modifier = Modifier().fillMaxWidth())
            Text(time.formatTime("yyyy.MM.dd    HH:mm"), theme.secondaryTextColor, 29.dp,
                modifier = Modifier().fillMaxWidth().margin(top = 7.dp))
        }
        if (config.settings.ornament != DrawOrnament.NONE) {
            val wordmark = config.platformAssetImage(PlatformDrawAssetKeys.TEXT_LOGO)
            val logo = wordmark ?: config.platformAssetImage(PlatformDrawAssetKeys.PRIMARY_LOGO)
            if (logo != null) drawPlatformLogo(logo, theme.textColor.takeIf { wordmark != null }, small = false)
        }
    }
}

private fun Layout.soundBody(
    body: DynamicPayload,
    config: DrawConfig,
    sleeve: Sleeve,
    code: Image?,
    quoted: Boolean = false,
) {
    val theme = config.theme
    val title = body.title?.takeIf(String::isNotBlank)
    if (title != null) {
        Text(title, theme.textColor, if (quoted) 40.dp else 54.dp, maxLinesCount = 2,
            textEmphasis = TextEmphasis(2.dp), modifier = Modifier().fillMaxWidth().margin(top = if (quoted) 18.dp else 46.dp))
    }
    body.blocks.forEachIndexed { index, block ->
        val gap = when {
            index == 0 && title != null -> 22.dp
            index == 0 && quoted -> 18.dp
            index == 0 -> 43.dp
            else -> 33.dp
        }
        val endCode = code.takeIf { index == body.blocks.lastIndex }
        Column(Modifier().fillMaxWidth().margin(top = gap)) {
            when (block) {
                is TextBlock -> drawDynamicContent(block.content, config, textLimit = if (quoted) 35.dp else 39.dp)
                is ImageGridBlock -> {
                    if (block === sleeve.block && sleeve.artwork != null) {
                        // 复用判断侧标位置时解码的单图，沿用图块的长图裁切和角标。
                        sleeveArt(sleeve, theme) {
                            drawDynamicImageTile(block.images.single(), sleeve.artwork, 1, mediaCardColors(theme),
                                flatRadius = 0.dp, modifier = Modifier().fillMaxWidth())
                        }
                    } else {
                        drawDynamicImages(block.images, config, flat = true, cornerRadius = 0.dp)
                    }
                }
                is MediaCardBlock -> soundMedia(block, config, sleeve, endCode)
                is RepostBlock -> soundQuote(block.embedded, config, sleeve, endCode)
                is PollBlock -> drawDynamicBlocks(listOf(block), config)
            }
        }
    }
}

private fun Layout.soundQuote(origin: SourceUpdate?, config: DrawConfig, sleeve: Sleeve, code: Image?) {
    val theme = config.theme
    Box(Modifier().fillMaxWidth().height(2.dp).background(theme.textColor.withAlpha(0.24f)))
    if (origin == null) {
        Text("原动态暂不可用", theme.mutedTextColor, 34.dp, modifier = Modifier().fillMaxWidth().margin(top = 26.dp))
        return
    }
    Row(Modifier().fillMaxWidth().margin(top = 30.dp)) {
        repeatIcon(theme.textColor)
        val author = origin.publisher
        Avatar(
            face = config.image(author.avatar), badge = author.avatarBadgeKey?.let { config.platformAssetImage(it, 100, 100) },
            faceBorderWidth = 2.dp, modifier = Modifier().width(62.dp).height(62.dp).margin(right = 16.dp),
        )
        Text(author.name, theme.textColor, 34.dp, textEmphasis = TextEmphasis(1.dp),
            modifier = Modifier().fillWidth().margin(right = 13.dp))
        Text(origin.occurredAtEpochSeconds.formatTime("MM.dd  HH:mm"), theme.mutedTextColor, 28.dp,
            alignment = LayoutAlignment.RIGHT)
    }
    val body = origin.payload.soundFieldBody(repost = true)
    soundBody(body, config, sleeve, code, quoted = true)
}
