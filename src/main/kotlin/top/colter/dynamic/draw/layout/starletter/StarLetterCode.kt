package top.colter.dynamic.draw.layout.starletter

import kotlin.math.roundToInt
import org.jetbrains.skia.Color
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.InlineQrCode
import top.colter.dynamic.draw.layout.PlatformLogo
import top.colter.dynamic.draw.layout.codeMargin
import top.colter.dynamic.draw.layout.drawCodeStamp
import top.colter.dynamic.draw.layout.inlineQrCode
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.layout.Canvas
import top.colter.skiko.layout.Layout

internal val headerCodeInset = 12.dp
private val letterCodeInk = Color.makeRGB(19, 14, 34)
private val DrawTheme.codePaper: Int
    get() = if (mode == DrawThemeMode.DARK) Color.makeRGB(251, 249, 255) else paperColor

internal fun DrawConfig.letterCode(link: String?, stamp: PlatformLogo?, inHeader: Boolean): InlineQrCode? =
    if (inHeader) {
        inlineQrCode(link, 148.dp, stamp, ink = letterCodeInk, paper = theme.codePaper)
    } else {
        inlineQrCode(link, 180.dp, ink = letterCodeInk, paper = theme.codePaper, integerLimit = 198.dp)
    }

internal fun Layout.drawLetterCode(code: InlineQrCode, theme: DrawTheme, inHeader: Boolean = false) {
    val module = code.modulePixels
    val side = code.side
    val slot = side.toDp()
    val page = generateSequence(this) { it.parentLayout }.last()
    val frame = if (inHeader) {
        Modifier().width(slot).height(slot).margin(top = headerCodeInset, right = headerCodeInset).bleed(12.dp)
    } else {
        Modifier().width(slot + 14.dp).height(slot - 16.dp).bleed(horizontal = 5.dp, vertical = 18.dp)
    }
    Canvas(frame, if (inHeader) LayoutAlignment.RIGHT_TOP else LayoutAlignment.RIGHT) { rect ->
        val top = (rect.centerY() - side / 2).roundToInt()
        val limit = if (inHeader) module.toInt() else 9.px.roundToInt()
        val shift = code.scanShift(top.toFloat(), page.height.px, limit)
        val y = if (inHeader) top.toFloat() else (top + shift).toFloat()
        // 纸张上、右外边距相同。共用取整后的距离，避免半像素在两个方向上反向舍入。
        val x = if (inHeader) page.width.px.toInt() - y - side else (rect.centerX() - side / 2).roundToInt().toFloat()
        // 星点退到码框对角之外，定位点四周留空。
        Paint().use { paint ->
            paint.isAntiAlias = true
            paint.color = theme.primaryColor
            star(x - 5.px, y + 2.px, 6.px, paint)
            paint.color = lilac
            star(x + side + 5.px, y + side - 2.px, 5.px, paint)
        }
        save()
        val box = RRect.makeXYWH(x, y, side, side, minOf(side * 0.10f, module * 3.5f))
        clipRRect(box, true)
        if (inHeader && shift != 0) {
            Paint().use { paint ->
                paint.color = theme.codePaper
                drawRect(box, paint)
            }
            translate(-shift.toFloat(), shift.toFloat())
        }
        drawImageRect(code.matrix, box)
        // 小尺寸沿用原始定位点，避免圆角抗锯齿影响扫码。
        if (module >= 4) {
            Paint().use { paint ->
                paint.isAntiAlias = true
                fun finder(left: Float, top: Float) {
                    fun square(inset: Int, radius: Float, color: Int) {
                        val start = inset * module
                        val width = (7 - 2 * inset) * module
                        paint.color = color
                        drawRRect(RRect.makeXYWH(left + start, top + start, width, width, radius * module), paint)
                    }
                    square(0, 0f, theme.codePaper)
                    square(0, 1.1f, letterCodeInk)
                    square(0, 1.1f, theme.primaryColor.withAlpha(0.12f))
                    square(1, 0.45f, theme.codePaper)
                    square(2, 0.3f, letterCodeInk)
                }
                val near = codeMargin * module
                val far = side - near - 7 * module
                finder(x + near, y + near)
                finder(x + far, y + near)
                finder(x + near, y + far)
            }
        }
        drawCodeStamp(code, box)
        restore()
    }
}
