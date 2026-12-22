package top.colter.dynamic.draw.layout.relay

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import org.jetbrains.skia.Canvas as SkCanvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Path
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.Rect
import top.colter.dynamic.core.data.PublisherInfo
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.default.component.Avatar
import top.colter.skiko.*
import top.colter.skiko.data.AxisAlignment
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*

internal val relayEdge = 30.dp
internal val signal = Color.makeRGB(255, 237, 0)
private val ink = Color.makeRGB(23, 26, 28)
private val DrawTheme.dark get() = mode == DrawThemeMode.DARK

internal fun DrawTheme.relayPalette(): DrawTheme = copy(
    cardColor = if (dark) Color.makeRGB(36, 40, 44) else Color.makeRGB(245, 245, 241),
    textColor = if (dark) Color.makeRGB(247, 247, 241) else ink,
    secondaryTextColor = if (dark) Color.makeRGB(203, 208, 209) else Color.makeRGB(70, 76, 80),
    mutedTextColor = if (dark) Color.makeRGB(183, 189, 193) else Color.makeRGB(85, 92, 96),
)

// 只在装饰图层内换算坐标。二维码保持原始像素绘制。
private fun Layout.printLayer(
    modifier: Modifier, alignment: LayoutAlignment = LayoutAlignment.LEFT_TOP,
    draw: SkCanvas.(width: Float, height: Float, paint: Paint) -> Unit,
) {
    Canvas(modifier, alignment) { rect ->
        save()
        translate(rect.left, rect.top)
        scale(Dp.factor, Dp.factor)
        Paint().use { paint ->
            paint.isAntiAlias = true
            draw(rect.width / Dp.factor, rect.height / Dp.factor, paint)
        }
        restore()
    }
}

private fun layer() = Modifier().fillMaxWidth().height(1.dp).overflowRatioHeight(1f, AxisAlignment.START)

private fun SkCanvas.trapezoid(x: Float, y: Float, w: Float, h: Float, shift: Float, paint: Paint) {
    PathBuilder().use { path ->
        path.moveTo(x + shift, y)
        path.lineTo(x + w + shift, y)
        path.lineTo(x + w, y + h)
        path.lineTo(x, y + h)
        path.closePath()
        path.detach().use { drawPath(it, paint) }
    }
}

internal fun Layout.headerPrint(theme: DrawTheme) {
    printLayer(layer()) { w, h, paint ->
        paint.color = theme.textColor.withAlpha(0.085f)
        for (i in 0..26) for (j in 1..6) drawCircle(w - 16f * i, 16f * j, 1.1f, paint)
        paint.strokeWidth = 1.1f
        repeat(10) { i -> drawLine(570f + i * 24, 123f, 643f + i * 24, 0f, paint) }
        paint.color = theme.primaryColor.withAlpha(0.045f)
        trapezoid(670f, 0f, 205f, h.coerceAtMost(122f), 70f, paint)
        paint.color = ink
        drawRect(Rect.makeWH(w, 8f), paint)
        paint.color = signal
        trapezoid(-12f, 0f, 294f, 11f, 8f, paint)
        repeat(3) { i -> trapezoid(290f + 16f * i, 0f, 9f, 11f, 8f, paint) }
    }
}

internal fun Layout.contours(theme: DrawTheme) {
    printLayer(Modifier().width(250.dp).height(1.dp).overflowRatioHeight(1f, AxisAlignment.START), LayoutAlignment.RIGHT_TOP) { w, h, paint ->
        val height = h.coerceAtMost(181f)
        paint.color = theme.textColor.withAlpha(0.085f)
        paint.mode = PaintMode.STROKE
        paint.strokeWidth = 1f
        PathBuilder().use { path ->
            repeat(19) { index ->
                val y = h - height * (0.25f + index * 0.023f)
                val wave = height * (0.43f + 0.21f * sin(index * 0.24f))
                path.moveTo(0f, y)
                path.cubicTo(w * 0.42f, y + wave, w * 0.46f, y - wave, w, y - index * 2f)
            }
            path.detach().use { drawPath(it, paint) }
        }
    }
}

internal fun Layout.relayAvatar(author: PublisherInfo, page: DrawConfig) {
    val face = page.image(author.avatar)
    val pendant = author.pendant?.let(page::image)
    val badge = author.avatarBadgeKey?.let { page.platformAssetImage(it, 100, 100) }
    val size = if (pendant == null) 86.dp else 110.dp
    val frame = Modifier().width(size).height(size).margin(right = 22.dp)
    if (pendant != null || badge != null) {
        Avatar(face, pendant, badge, faceBorderWidth = 2.dp, alignment = LayoutAlignment.LEFT, modifier = frame)
    } else {
        Box(frame.background(ink), LayoutAlignment.LEFT) {
            Image(face, ratio = 1f, modifier = Modifier().fillMaxSize().margin(2.dp))
            printLayer(layer()) { w, h, paint ->
                paint.color = page.theme.cardColor
                drawTriangle(w, h, -20f, paint)
                paint.color = signal
                drawTriangle(w, h, -13f, paint)
            }
        }
    }
}

private fun SkCanvas.drawTriangle(x: Float, y: Float, length: Float, paint: Paint) {
    PathBuilder().use { path ->
        path.moveTo(x, y)
        path.lineTo(x + length, y)
        path.lineTo(x, y + length)
        path.closePath()
        path.detach().use { drawPath(it, paint) }
    }
}

internal val relayHeaderCodeSize = 222.dp
internal val relayMediaCodeSize = 196.dp

internal fun Layout.relayCode(code: Image, theme: DrawTheme, target: Dp) {
    val page = generateSequence(this) { it.parentLayout }.last()
    val side = target.px.roundToInt().coerceAtLeast(82)
    val slot = side.toFloat().toDp()
    // 从左侧间隔和上下留白中借用少量空间，长页可以放大二维码，无需再次排版。
    val frame = Modifier().width(slot + 20.dp).height(slot + 8.dp).margin(left = 32.dp)
        .bleed(left = 24.dp, top = 16.dp, bottom = 16.dp)
    Canvas(frame, LayoutAlignment.RIGHT) { rect ->
        // ZXing 默认按整图高度跳行扫描，定位图案中心的黑色区域高 3 格。
        val step = maxOf(3, page.height.px.toInt() * 3 / (4 * 97))
        val maxScale = (side + 24.px.roundToInt()) / code.width
        val scale = maxOf(2, side / code.width, (step + 2) / 3).coerceAtMost(maxScale)
        val pixels = code.width * scale
        val size = maxOf(side, pixels)
        val inset = (size - pixels) / 2
        val x = (rect.right - 3.px - size).roundToInt()
        val top = (rect.centerY() - size / 2f).roundToInt()
        // 定位点中心距外沿 7.5 格（4 格留白 + 3.5 格）。首次命中后还需隔 2 px 再次确认。
        val center = top + inset + 7.5f * scale
        val shift = if (3 * scale >= step + 2) 0 else (center / step).roundToInt() * step - center.roundToInt()
        val y = (top + shift).coerceIn(
            (rect.top + 4.px).roundToInt(), (rect.bottom - 4.px - size).roundToInt(),
        )
        val left = x - 17.px
        val frameTop = y - 4.px
        Paint().use { paint ->
            paint.color = theme.textColor.withAlpha(0.18f)
            drawRect(Rect.makeXYWH(left, frameTop, size + 20.px, size + 8.px), paint)
            paint.color = signal
            drawRect(Rect.makeXYWH(left, frameTop, 11.px, 58.px), paint)
            paint.color = theme.textColor
            repeat(3) { i -> trapezoid(left, frameTop + (65 + 12 * i).px, 8.px, 7.px, 4.px, paint) }
            paint.color = Color.WHITE
            drawRect(Rect.makeXYWH(x.toFloat(), y.toFloat(), size.toFloat(), size.toFloat()), paint)
        }
        drawImageRect(code, Rect.makeXYWH((x + inset).toFloat(), (y + inset).toFloat(), pixels.toFloat(), pixels.toFloat()))
    }
}

internal fun Layout.relayIcon(type: RelayType, color: Int) {
    printLayer(Modifier().width(35.dp).height(35.dp), LayoutAlignment.LEFT) { w, h, paint ->
        scale(w / 24, h / 24)
        paint.mode = PaintMode.STROKE
        paint.strokeWidth = 2f
        paint.color = color
        Path.makeFromSVGString(type.icon).use { drawPath(it, paint) }
    }
}

private fun Layout.tab(type: RelayType, theme: DrawTheme) {
    Box(Modifier().width(318.dp).height(56.dp), LayoutAlignment.LEFT) {
        printLayer(layer()) { _, h, paint ->
            paint.color = signal
            trapezoid(-36f, 0f, 280f, h, 32f, paint)
            paint.color = if (theme.dark) signal else ink
            repeat(3) { i -> trapezoid(249f + 14 * i, 0f, 9f, h, 32f, paint) }
        }
        Row(Modifier().fillMaxWidth().padding(left = 40.dp), LayoutAlignment.LEFT) {
            relayIcon(type, ink)
            Text(type.label, ink, 30.dp, textEmphasis = TextEmphasis(1.4f.dp), modifier = Modifier().margin(left = 11.dp))
            Box(Modifier().width(2.dp).height(23.dp).margin(horizontal = 13.dp).background(ink), LayoutAlignment.LEFT)
            Text(type.caption, ink, 20.dp, textEmphasis = TextEmphasis(0.8f.dp), modifier = Modifier().maxWidth(92.dp))
        }
    }
}

internal fun Layout.sectionStrip(type: RelayType, theme: DrawTheme, status: String?) {
    Row(Modifier().fillMaxWidth().margin(top = 19.dp)) {
        tab(type, theme)
        printLayer(Modifier().fillWidth().height(42.dp), LayoutAlignment.LEFT) { w, h, paint ->
            val mid = h / 2
            paint.color = theme.textColor.withAlpha(0.24f)
            paint.strokeWidth = 1.6f
            drawLine(0f, mid, w, mid, paint)
            drawLine(w - 6, mid - 6, w - 6, mid + 6, paint)
            if (w > 236f) {
                repeat(33) { i ->
                    val bar = 2f + abs(sin(i * 1.73f) * sin(i * 0.32f)) * 12f
                    val x = w - 216 + 5.6f * i
                    paint.color = theme.textColor.withAlpha(if (i % 4 == 0) 0.82f else 0.4f)
                    paint.strokeWidth = 2.4f
                    drawLine(x, mid - bar, x, mid + bar, paint)
                }
            }
        }
        if (!status.isNullOrBlank()) mediaStamp(status, LayoutAlignment.RIGHT)
    }
}

internal fun Layout.coverStrip(type: RelayType, theme: DrawTheme, stamp: String?) {
    Row(Modifier().fillMaxWidth().margin(bottom = 14.dp, right = 48.dp), LayoutAlignment.BOTTOM) {
        tab(type, theme)
        Box(Modifier().fillWidth().height(1.dp))
        if (!stamp.isNullOrBlank()) mediaStamp(stamp, LayoutAlignment.RIGHT)
    }
}

internal fun Layout.mediaStamp(label: String, alignment: LayoutAlignment) {
    Row(Modifier().margin(right = 8.dp, bottom = 6.dp).background(ink.withAlpha(0.92f)), alignment) {
        Text(label, Color.WHITE, 29.dp, textEmphasis = TextEmphasis(0.9f.dp),
            modifier = Modifier().maxWidth(330.dp).margin(horizontal = 16.dp, vertical = 6.dp))
        Box(Modifier().width(5.dp).height(43.dp).background(signal))
    }
}

internal fun Layout.cutCorners(background: Int, viewfinder: Boolean = false) {
    printLayer(layer()) { w, h, paint ->
        val cut = minOf(h / 4, 25f)
        paint.color = background
        save()
        translate(w, 0f)
        scale(-1f, 1f)
        drawTriangle(0f, 0f, cut, paint)
        restore()
        save()
        translate(0f, h)
        scale(1f, -1f)
        drawTriangle(0f, 0f, cut, paint)
        restore()
        if (viewfinder && h > 160f) {
            paint.color = Color.WHITE.withAlpha(0.85f)
            paint.strokeWidth = 2.5f
            drawLine(17f, 17f, 42f, 17f, paint)
            drawLine(17f, 17f, 17f, 42f, paint)
            drawLine(w - 43f, 17f, w - 29f, 17f, paint)
            drawLine(w - 29f, 17f, w - 17f, 29f, paint)
            drawLine(w - 17f, 29f, w - 17f, 43f, paint)
        }
    }
}

internal fun Layout.relayPanel(theme: DrawTheme, nested: Boolean, content: Layout.() -> Unit) {
    if (nested) {
        content()
        return
    }
    val background = if (theme.dark) Color.makeRGB(23, 27, 32) else Color.makeRGB(230, 232, 230)
    Box(Modifier().fillMaxWidth().background(background)) {
        printLayer(layer()) { _, h, paint ->
            paint.color = theme.textColor
            drawRect(Rect.makeWH(6f, h), paint)
            paint.color = signal
            drawRect(Rect.makeWH(6f, 51f), paint)
        }
        Column(Modifier().fillMaxWidth().padding(horizontal = 32.dp, vertical = 26.dp)) { content() }
    }
}

internal fun Layout.datePlate() {
    printLayer(layer()) { w, h, paint ->
        paint.color = signal
        trapezoid(-32f, 0f, w - 3f, h, 30f, paint)
        paint.color = ink
        trapezoid(w - 30f, 0f, 6f, h, 24f, paint)
    }
}

internal fun Layout.relayEnd(theme: DrawTheme) {
    Box(Modifier().fillMaxWidth().height(49.dp).margin(top = 21.dp)) {
        relayBase(theme, large = false)
    }
}

internal fun Layout.relayBase(theme: DrawTheme, large: Boolean) {
    val width = if (large) 229.dp else 202.dp
    printLayer(layer()) { w, h, paint ->
        paint.color = if (theme.dark) Color.makeRGB(15, 18, 21) else ink
        val base = if (large) 0f else h - 8f
        drawRect(Rect.makeXYWH(0f, base, w, h - base), paint)
        val left = if (large) 675f else 720f
        paint.color = theme.mutedTextColor.withAlpha(0.62f)
        paint.strokeWidth = 1.2f
        repeat(62) { i ->
            val x = 18 + i * 10.3f
            val tick = if (i % 5 == 0) 11f else 6f
            drawLine(x, base, x, if (large) tick else base - tick, paint)
        }
        val shift = if (large) 55f else 29f
        paint.color = signal
        trapezoid(left, 0f, w - left, h, shift, paint)
        if (!large && !theme.dark) paint.color = ink
        repeat(3) { i -> trapezoid(left - 16f * (i + 1), 0f, 9f, h, shift, paint) }
    }
    Row(Modifier().width(width).margin(right = 9.dp), LayoutAlignment.RIGHT) {
        val size = if (large) 53.dp else 40.dp
        printLayer(Modifier().width(size).height(size), LayoutAlignment.LEFT) { w, h, paint ->
            scale(w / 78f, h / 78f)
            paint.color = ink
            drawCircle(39f, 31f, 6.5f, paint)
            Path.makeFromSVGString("M39 34L22 69H30L39 49L48 69H56Z").use { drawPath(it, paint) }
            paint.mode = PaintMode.STROKE
            paint.strokeWidth = 5.4f
            Path.makeFromSVGString("M26 18Q13 31 26 44M52 18Q65 31 52 44M17 9Q-5 31 17 53M61 9Q83 31 61 53")
                .use { drawPath(it, paint) }
        }
        Text("RELAY", ink, if (large) 39.dp else 33.dp, textEmphasis = TextEmphasis(2.dp),
            modifier = Modifier().margin(left = 9.dp))
    }
}
