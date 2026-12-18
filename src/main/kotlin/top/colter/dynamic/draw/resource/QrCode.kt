package top.colter.dynamic.draw.resource

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

internal fun qrCode(
    url: String,
    pointColor: Int = 0xFFFE65A6.toInt(),
    bgColor: Int = 0x00FFFFFF,
    size: Int = 500,
    margin: Int = 2,
    correction: ErrorCorrectionLevel = ErrorCorrectionLevel.H,
): Image {
    val matrix = QRCodeWriter().encode(
        url,
        BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to correction,
            EncodeHintType.MARGIN to margin,
        ),
    )

    // ZXing 在目标尺寸过小时会返回能容纳全部模块的最小矩阵。
    return Surface.makeRasterN32Premul(matrix.width, matrix.height).use { surface ->
        surface.canvas.clear(bgColor)
        Paint().use { pointPaint ->
            pointPaint.color = pointColor
            pointPaint.isAntiAlias = false
            for (y in 0 until matrix.height) {
                var x = 0
                while (x < matrix.width) {
                    while (x < matrix.width && !matrix[x, y]) x++
                    val start = x
                    while (x < matrix.width && matrix[x, y]) x++
                    if (x > start) {
                        surface.canvas.drawRect(
                            Rect.makeXYWH(start.toFloat(), y.toFloat(), (x - start).toFloat(), 1f),
                            pointPaint,
                        )
                    }
                }
            }
        }
        surface.makeImageSnapshot()
    }
}
