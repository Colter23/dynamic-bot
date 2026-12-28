package top.colter.dynamic.draw.layout

import org.jetbrains.skia.*
import org.jetbrains.skia.Canvas as SkCanvas
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.draw.DrawConfig
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.layout.Canvas
import top.colter.skiko.layout.Layout

internal data class PlatformLogo(val image: Image, val wordmark: Boolean)

internal fun DrawConfig.platformLogo(): PlatformLogo? {
    if (settings.ornament == DrawOrnament.NONE) return null
    platformAssetImage(PlatformDrawAssetKeys.TEXT_LOGO)?.let { return PlatformLogo(it, wordmark = true) }
    return platformAssetImage(PlatformDrawAssetKeys.PRIMARY_LOGO)?.let { PlatformLogo(it, wordmark = false) }
}

internal fun Layout.drawPlatformLogo(logo: Image, tint: Int?, small: Boolean) {
    val width = if (small) 91.dp else 166.dp
    val height = if (small) 37.dp else 90.dp
    Canvas(Modifier().width(width).height(height).margin(right = if (small) 12.dp else 0.dp)
        .bleed(top = height / 2, bottom = height / 2), LayoutAlignment.LEFT) { rect ->
        val bounds = Rect.makeXYWH(rect.left, rect.centerY() - height.px / 2, rect.width, height.px)
        drawLogoImage(logo, bounds, tint)
    }
}

internal fun SkCanvas.drawLogoImage(logo: Image, bounds: Rect, tint: Int?) {
    // 文字标通常带上下透明留白。彩色图标按实际高度约束，保留原有的多色细节。
    val ink = tint?.takeIf { logo.isSingleColorMark() }
    val maxHeight = if (ink != null) bounds.width else bounds.height
    val scale = minOf(bounds.width / logo.width, maxHeight / logo.height)
    val w = logo.width * scale
    val h = logo.height * scale
    val target = Rect.makeXYWH(bounds.left + (bounds.width - w) / 2, bounds.top + (bounds.height - h) / 2, w, h)
    val src = Rect.makeWH(logo.width.toFloat(), logo.height.toFloat())
    val sampling = if (scale < 1f) FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR) else SamplingMode.MITCHELL
    Paint().use { paint ->
        if (ink != null) ColorFilter.makeBlend(ink, BlendMode.SRC_IN).use { paint.colorFilter = it }
        drawImageRect(logo, src, target, sampling, paint, false)
    }
}

// 兼容用 logo.wordmark 提供彩色图标的插件。只采样实色区域，忽略透明边缘和阴影。
private fun Image.isSingleColorMark(): Boolean {
    peekPixels()?.use { return singleColorSamples(it::getColor) }
    return Bitmap.makeFromImage(this).use { singleColorSamples(it::getColor) }
}

private inline fun Image.singleColorSamples(colorAt: (Int, Int) -> Int): Boolean {
    var first: Int? = null
    for (y in 0 until height step maxOf(1, height / 24)) {
        for (x in 0 until width step maxOf(1, width / 24)) {
            val pixel = colorAt(x, y)
            if (pixel ushr 24 < 240) continue
            val rgb = pixel and 0xFFFFFF
            if (first != null && first != rgb) return false
            first = rgb
        }
    }
    return first != null
}
