package top.colter.dynamic.draw.layout

import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.roundToInt
import org.jetbrains.skia.Canvas as SkCanvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.resource.qrCode
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.layout.Canvas
import top.colter.skiko.layout.Layout

internal const val codeMargin = 2

internal class InlineQrCode(
    val matrix: Image,
    val side: Float,
    val paper: Int,
    val stamp: PlatformLogo? = null,
    val stampTint: Int = Color.BLACK,
) : AutoCloseable {
    val modulePixels = side / matrix.width
    val slot get() = side.toDp()

    // 长图的扫码行距可能超过定位点中央黑块的高度。优先在外框留白内对齐码点。
    fun scanShift(top: Float, pageHeight: Float, limit: Int = modulePixels.toInt() + 1): Int {
        val step = maxOf(3, pageHeight.toInt() * 3 / (4 * 97))
        if (3 * modulePixels >= step + 2) return 0
        // 采样始于 step - 1，命中后再隔两行确认。小码额外容许一像素的取整误差。
        val center = top + (codeMargin + 3.5f) * modulePixels
        val nearest = (center / step).roundToInt() * step
        return (nearest - center.roundToInt()).coerceIn(-limit, limit)
    }

    override fun close() = matrix.close()
}

internal fun DrawConfig.inlineQrCode(
    link: String?, target: Dp, stamp: PlatformLogo? = null,
    ink: Int = Color.BLACK, paper: Int = Color.WHITE, integerLimit: Dp? = null,
): InlineQrCode? {
    if (settings.ornament != DrawOrnament.QRCODE || link.isNullOrBlank()) return null
    fun encode(level: ErrorCorrectionLevel): Image? = try {
        // 原始矩阵每格一个像素，绘制时按实际码框缩放，避免编码器增加整圈空白。
        qrCode(link, ink, paper, size = 0, margin = codeMargin, correction = level)
    } catch (_: WriterException) {
        null
    }

    if (stamp != null) {
        encode(ErrorCorrectionLevel.Q)?.let { matrix ->
            // 仅在版本 2 至 6 的中央数据区嵌标，避开格式信息和高版本的校正图案。
            if (matrix.width - 2 * codeMargin in 25..41) {
                val tint = if (theme.mode == DrawThemeMode.DARK) ink else theme.readableAccentColor
                val side = maxOf(target.px.roundToInt(), matrix.width * 2)
                return InlineQrCode(matrix, side.toFloat(), paper, stamp, tint)
            }
            matrix.close()
        }
    }
    val matrix = encode(ErrorCorrectionLevel.M) ?: return null
    // 小倍率下每格至少保留两个物理像素，超出排版宽度时回退到平台标识。
    val minimum = matrix.width * 2
    if (minimum > minOf(414.px, maxOf(166.px, 132f))) {
        matrix.close()
        return null
    }
    val side = if (integerLimit == null) {
        maxOf(target.px.roundToInt(), minimum)
    } else {
        val module = (target.px / matrix.width).roundToInt()
            .coerceAtMost(integerLimit.px.roundToInt() / matrix.width).coerceAtLeast(2)
        matrix.width * module
    }
    return InlineQrCode(matrix, side.toFloat(), paper)
}

internal fun Layout.drawInlineQrCode(code: InlineQrCode, modifier: Modifier = Modifier().margin(left = 21.dp)) {
    val page = generateSequence(this) { it.parentLayout }.last()
    Canvas(modifier.width(code.slot).height(code.slot), LayoutAlignment.RIGHT) { bounds ->
        val x = bounds.left.roundToInt().toFloat()
        val y = bounds.top.roundToInt().toFloat()
        drawCodeMatrix(code, x, y, page.height.px, radius = 12.px)
    }
}

internal fun SkCanvas.drawCodeMatrix(code: InlineQrCode, x: Float, y: Float, pageHeight: Float, radius: Float) {
    val shift = code.scanShift(y, pageHeight).toFloat()
    val box = RRect.makeXYWH(x, y, code.side, code.side, minOf(radius, code.modulePixels * 3.5f))
    save()
    clipRRect(box, true)
    if (shift != 0f) {
        Paint().use { paint ->
            paint.color = code.paper
            drawRect(box, paint)
        }
        translate(0f, shift)
    }
    drawImageRect(code.matrix, box)
    drawCodeStamp(code, box)
    restore()
}

internal fun SkCanvas.drawCodeStamp(code: InlineQrCode, bounds: Rect) {
    val logo = code.stamp ?: return
    // 码心和定位点均按整格对齐，避免在标识边缘留下半格碎点。
    val cells = when (code.matrix.width - 2 * codeMargin) {
        25 -> 5
        29 -> 7
        else -> 9
    }
    val size = cells * code.modulePixels
    val x = bounds.centerX() - size / 2
    val y = bounds.centerY() - size / 2
    Paint().use { paint ->
        paint.isAntiAlias = true
        paint.color = Color.WHITE
        drawRRect(RRect.makeXYWH(x, y, size, size, size * 0.23f), paint)
    }
    val inset = size * 0.045f
    val target = Rect.makeXYWH(x + inset, y + inset, size - 2 * inset, size - 2 * inset)
    drawLogoImage(logo.image, target, code.stampTint.takeIf { logo.wordmark })
}
