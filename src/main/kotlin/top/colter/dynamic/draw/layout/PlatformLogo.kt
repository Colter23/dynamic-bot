package top.colter.dynamic.draw.layout

import org.jetbrains.skia.*
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.layout.Canvas
import top.colter.skiko.layout.Layout

internal fun Layout.drawPlatformLogo(logo: Image, tint: Int?, small: Boolean) {
    val width = if (small) 91.dp else 166.dp
    val height = if (small) 37.dp else 90.dp
    Canvas(Modifier().width(width).height(height).margin(right = if (small) 12.dp else 0.dp)
        .bleed(top = height / 2, bottom = height / 2), LayoutAlignment.LEFT) { rect ->
        val scale = minOf(rect.width / logo.width, (if (tint != null) rect.width else rect.height) / logo.height)
        val w = logo.width * scale
        val h = logo.height * scale
        val target = Rect.makeXYWH(rect.left + (rect.width - w) / 2, rect.top + (rect.height - h) / 2, w, h)
        Paint().use { paint ->
            if (tint != null) ColorFilter.makeBlend(tint, BlendMode.SRC_IN).use { paint.colorFilter = it }
            drawImageRect(logo, target, paint)
        }
    }
}
