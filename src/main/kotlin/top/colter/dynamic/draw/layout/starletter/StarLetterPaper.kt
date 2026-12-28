package top.colter.dynamic.draw.layout.starletter

import org.jetbrains.skia.*
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.PlatformLogo
import top.colter.dynamic.draw.layout.drawLogoImage
import top.colter.skiko.*

internal val paperInset = 31.dp
internal val lilac = Color.makeRGB(180, 172, 255)
internal val peach = Color.makeRGB(255, 199, 148)

internal val DrawTheme.paperColor: Int
    get() = if (mode == DrawThemeMode.DARK) Color.makeRGB(40, 36, 59) else Color.makeRGB(255, 254, 253)

internal fun Canvas.drawStationery(bounds: Rect, theme: DrawTheme, fold: Float?, logo: PlatformLogo?) {
    val inset = paperInset.px
    val sheet = RRect.makeXYWH(inset, inset, bounds.width - inset * 2, bounds.height - inset * 2, 40.px)
    Paint().use { paint ->
        paint.isAntiAlias = true
        paint.color = Color.WHITE.withAlpha(if (theme.mode == DrawThemeMode.DARK) 0.18f else 0.55f)
        for (line in 0..12) {
            for (col in 0..(12 - line)) {
                val x = (9 + col * 19).px
                val y = (9 + line * 19).px
                drawCircle(x, y, 1.7f.px, paint)
                drawCircle(bounds.right - x, bounds.bottom - y, 1.7f.px, paint)
            }
        }
        save()
        if (fold != null) {
            val radius = 17.px
            for (edge in listOf(sheet.left, sheet.right)) {
                clipRRect(RRect.makeXYWH(edge - radius, fold - radius, 2 * radius, 2 * radius, radius), ClipMode.DIFFERENCE, true)
            }
        }
        paint.color = theme.paperColor
        drawRRect(sheet, paint)
        if (logo != null) {
            // 轨道左端在纸内完整回弯，右端沿纸张的圆角和直边裁切。
            clipRRect(sheet, ClipMode.INTERSECT, true)
            drawLetterLogo(sheet, logo, theme.primaryColor)
        }
        restore()
    }
}

internal fun Canvas.drawLetterDivider(rect: Rect, theme: DrawTheme, secondary: Boolean = false) {
    val x = rect.left + rect.width / 2
    val y = rect.top + rect.height / 2
    Paint().use { paint ->
        paint.isAntiAlias = true
        paint.color = theme.mutedTextColor.withAlpha(if (secondary) 0.24f else 0.40f)
        paint.strokeWidth = if (secondary) 1.6f.px else 2.5f.px
        var offset = if (secondary) 24.px else 36.px
        while (offset + 10.px < rect.width / 2) {
            drawLine(x - offset - 10.px, y, x - offset, y, paint)
            drawLine(x + offset, y, x + offset + 10.px, y, paint)
            offset += 20.px
        }
        paint.color = theme.primaryColor
        star(x, y, if (secondary) 10.px else 17.px, paint)
    }
}

internal fun Canvas.star(x: Float, y: Float, radius: Float, paint: Paint) {
    PathBuilder().use { path ->
        path.moveTo(x, y - radius)
            .quadTo(x, y, x + radius, y)
            .quadTo(x, y, x, y + radius)
            .quadTo(x, y, x - radius, y)
            .quadTo(x, y, x, y - radius)
            .closePath()
        path.detach().use { drawPath(it, paint) }
    }
}

internal fun Canvas.drawAvatarStar(rect: Rect, theme: DrawTheme) {
    val x = rect.left + rect.width / 2
    val y = rect.top + rect.height / 2
    Paint().use { paint ->
        paint.isAntiAlias = true
        paint.color = theme.paperColor
        drawCircle(x, y, 21.px, paint)
        paint.color = theme.primaryColor
        star(x, y, 18.px, paint)
    }
}

private fun Canvas.drawLetterLogo(sheet: RRect, logo: PlatformLogo, accent: Int) {
    val x = sheet.right - 127.px
    val y = sheet.top + 98.px
    Paint().use { paint ->
        paint.isAntiAlias = true
        paint.mode = PaintMode.STROKE
        paint.strokeWidth = 2.px
        paint.color = accent.withAlpha(0.33f)
        save()
        translate(sheet.right - 118.px, sheet.top + 87.px)
        rotate(-19f)
        drawOval(Rect.makeXYWH(-170f.px, -55.5f.px, 340.px, 111.px), paint)
        paint.mode = PaintMode.FILL
        paint.color = lilac
        drawCircle(62.px, -52.px, 4.px, paint)
        paint.color = accent
        drawCircle(-104.px, 48.px, 4.px, paint)
        restore()
        paint.color = lilac
        star(x - 113.px, y - 17.px, 14.px, paint)
        paint.color = peach
        star(x - 81.px, y - 47.px, 6.px, paint)
        paint.color = accent
        star(x + 87.px, y - 51.px, 11.px, paint)
        val bounds = Rect.makeXYWH(x - 84.5f.px, y - 58.px, 169.px, 116.px)
        drawLogoImage(logo.image, bounds, accent.takeIf { logo.wordmark })
    }
}
