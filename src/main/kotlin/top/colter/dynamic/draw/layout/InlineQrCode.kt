package top.colter.dynamic.draw.layout

import com.google.zxing.WriterException
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.round
import kotlin.math.roundToInt
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.draw.DrawConfig
import top.colter.dynamic.draw.resource.qrCode
import top.colter.skiko.*
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.layout.Canvas
import top.colter.skiko.layout.Layout

internal fun DrawConfig.inlineQrCode(link: String?, target: Dp, modulesOnly: Boolean = false): Image? {
    if (settings.ornament != DrawOrnament.QRCODE || link.isNullOrBlank()) return null
    // 82 px 可容纳 33 个模块和两侧各 4 格留白，每格 2 px。
    val side = target.px.roundToInt().coerceAtLeast(82)
    val image = try {
        // 传 0 时由 ZXing 输出每格 1 px 的原始矩阵，供需要在布局完成后决定倍率的卡片使用。
        qrCode(link, Color.BLACK, Color.WHITE, size = if (modulesOnly) 0 else side, margin = 4, correction = ErrorCorrectionLevel.M)
    } catch (_: WriterException) {
        return null
    }
    if (image.width <= side) return image
    // ZXing 对过长的链接可能返回比指定尺寸更大的矩阵，此时回退为平台标识。
    image.close()
    return null
}

internal fun Layout.drawInlineQrCode(code: Image) {
    // 直接按整数像素落图，避免图片缩放在二维码模块之间引入灰边。
    val side = code.width.toFloat().toDp()
    Canvas(
        modifier = Modifier().width(side).height(side).margin(left = 21.dp).radius(12.dp),
        alignment = LayoutAlignment.RIGHT,
    ) { bounds ->
        drawImage(code, round(bounds.left), round(bounds.top))
    }
}
