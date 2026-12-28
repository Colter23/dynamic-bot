package top.colter.dynamic.draw.layout.default.component

import org.jetbrains.skia.Image
import top.colter.dynamic.draw.layout.InlineQrCode
import top.colter.dynamic.draw.layout.drawInlineQrCode
import top.colter.dynamic.draw.layout.drawPlatformLogo
import top.colter.skiko.Dp
import top.colter.skiko.Modifier
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.dp
import top.colter.skiko.fillMaxHeight
import top.colter.skiko.layout.Image
import top.colter.skiko.layout.Layout
import top.colter.skiko.layout.Row
import top.colter.skiko.margin

/** 作者栏右侧优先显示码心标识。密集码的标识单独排在码框左边。 */
internal fun Layout.Decorate(
    image: Image? = null,
    qrCode: InlineQrCode? = null,
    codeInset: Dp = 0.dp,
    modifier: Modifier,
) = Row(modifier, alignment = LayoutAlignment.RIGHT) {
    if (qrCode != null) {
        if (qrCode.stamp == null && image != null) drawPlatformLogo(image, null, small = true)
        drawInlineQrCode(qrCode, Modifier().margin(right = codeInset))
    } else if (image != null) {
        Image(image, alignment = LayoutAlignment.RIGHT, modifier = Modifier().fillMaxHeight())
    }
}
