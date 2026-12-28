package top.colter.dynamic.draw.layout.folio

import top.colter.dynamic.core.data.ImageItem
import top.colter.dynamic.draw.DRAW_BASE_WIDTH_DP
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.layout.default.component.mediaCardColors
import top.colter.dynamic.draw.layout.default.drawDynamicImageTile
import top.colter.dynamic.draw.layout.default.drawDynamicImages
import top.colter.dynamic.draw.layout.default.tileImage
import top.colter.skiko.*
import top.colter.skiko.layout.Column
import top.colter.skiko.layout.Layout
import top.colter.skiko.layout.Row

internal fun Layout.folioImages(pics: List<ImageItem>, config: DrawConfig) {
    if (pics.size < 3 || pics.size == 4) {
        drawDynamicImages(pics, config, flat = true, cornerRadius = 0.dp)
        return
    }

    // 首图跨两列，右侧两张自上而下，后面的图片从左到右接排。
    val gap = 11.dp
    val side = (DRAW_BASE_WIDTH_DP - pageEdge * 2 - gap * 2) / 3
    val colors = mediaCardColors(config.theme)
    fun Layout.tile(pic: ImageItem, columns: Int, modifier: Modifier) {
        drawDynamicImageTile(pic, pic.tileImage(config), columns, colors, 0.dp, modifier)
    }
    Row(Modifier().fillMaxWidth()) {
        tile(pics[0], 2, Modifier().width(side * 2 + gap))
        Column(Modifier().width(side).margin(left = gap)) {
            tile(pics[1], 3, Modifier().fillMaxWidth())
            tile(pics[2], 3, Modifier().fillMaxWidth().margin(top = gap))
        }
    }

    // 末行只剩一张时，最后四张改为两行两列。
    val rest = pics.drop(3)
    val pairs = when (rest.size % 3) {
        1 -> 4
        2 -> 2
        else -> 0
    }
    fun Layout.rows(items: List<ImageItem>) {
        if (items.isEmpty()) return
        drawDynamicImages(items, config, Modifier().fillMaxWidth().margin(top = gap), flat = true, cornerRadius = 0.dp)
    }
    rows(rest.dropLast(pairs))
    rows(rest.takeLast(pairs))
}
