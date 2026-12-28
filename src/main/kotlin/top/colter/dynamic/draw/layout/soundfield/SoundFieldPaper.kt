package top.colter.dynamic.draw.layout.soundfield

import org.jetbrains.skia.*
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.dynamic.draw.layout.InlineQrCode
import top.colter.dynamic.draw.layout.drawInlineQrCode
import top.colter.skiko.*
import top.colter.skiko.data.AxisAlignment
import top.colter.skiko.data.Gradient as PaperGradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.TextEmphasis
import top.colter.skiko.layout.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal data class SoundPaper(val theme: DrawTheme, val tint: Int, val haze: Int)

internal enum class SleevePalette(val strip: Int, val lettering: Int) {
    HARBOUR(0xFFACEDDC.toInt(), 0xFF102E37.toInt()),
    SUNSET(0xFFFFE6A0.toInt(), 0xFF37211B.toInt()),
    ROSE(0xFFFFC2D1.toInt(), 0xFF402139.toInt());

    fun paper(base: DrawTheme): SoundPaper {
        val dark = base.mode == DrawThemeMode.DARK
        fun color(light: Int, night: Int) = (if (dark) night else light) or Color.BLACK
        val ink = when (this) {
            HARBOUR -> color(0x11243A, 0xEBF9FF)
            SUNSET -> color(0x301C28, 0xFFF3E7)
            ROSE -> color(0x392338, 0xFFF0F4)
        }
        val text = base.copy(textColor = ink, mutedTextColor = ink.withAlpha(0.78f),
            secondaryTextColor = ink.withAlpha(0.82f), linkColor = color(0x003E72, 0xA7F5EA))
        return when (this) {
            HARBOUR -> SoundPaper(text.copy(cardColor = color(0xEBF5F4, 0x0D1C2C)), color(0xB7DCF0, 0x204362), color(0x82B7DA, 0x175370))
            SUNSET -> SoundPaper(text.copy(cardColor = color(0xFFEFDE, 0x271F2A)), color(0xFFD5AD, 0x6B3842), color(0xF4A897, 0x92504E))
            ROSE -> SoundPaper(text.copy(cardColor = color(0xFFF1ED, 0x2A1C2B)), color(0xFFD7D8, 0x603045), color(0xE5B7D6, 0x633F68))
        }
    }
}

// 固定的小块灰度纹理平铺在纸面上，避免按整张长图逐像素生成噪点。
private val grain by lazy {
    val size = 192
    val random = Random(73)
    val bytes = ByteArray(size * size * 4)
    for (i in bytes.indices step 4) {
        val gray = random.nextInt(256).toByte()
        bytes[i] = gray
        bytes[i + 1] = gray
        bytes[i + 2] = gray
        bytes[i + 3] = -1
    }
    Image.makeRaster(ImageInfo.makeN32Premul(size, size), bytes, size * 4).use {
        it.makeShader(FilterTileMode.REPEAT, FilterTileMode.REPEAT, SamplingMode.DEFAULT, null)
    }
}

// 先薄涂发布者或全局主题色，再铺纸纹。深色纸面降低着色量以保持文字对比度。
private fun Canvas.finishPaper(rect: Rect, theme: DrawTheme, tint: Float) {
    Paint().use { paint ->
        paint.color = theme.primaryColor.withAlpha(tint)
        drawRect(rect, paint)
        paint.shader = grain
        paint.blendMode = BlendMode.SOFT_LIGHT
        paint.color = Color.WHITE.withAlpha(0.28f)
        drawRect(rect, paint)
    }
}

internal fun Layout.soundPaper(paper: SoundPaper) {
    val wash = PaperGradient(LayoutAlignment.LEFT_TOP, LayoutAlignment.RIGHT_BOTTOM,
        listOf(paper.tint, paper.theme.cardColor, paper.theme.cardColor))
    Canvas(Modifier().fillMaxWidth().height(1.dp).overflowRatioHeight(1f, AxisAlignment.START)
        .background(gradient = wash), LayoutAlignment.TOP) { rect ->
        val colors = arrayOf(Color4f(paper.haze), Color4f(paper.haze.withAlpha(0f)))
        val gradient = Gradient(Gradient.Colors(colors, null, FilterTileMode.CLAMP, ColorSpace.sRGB))
        Shader.makeRadialGradient(rect.right, rect.height * 0.41f, rect.width * 0.8f, gradient).use { glow ->
            Paint().use { paint ->
                paint.shader = glow
                drawRect(rect, paint)
            }
        }
        finishPaper(rect, paper.theme, if (paper.theme.mode == DrawThemeMode.DARK) 0.06f else 0.12f)
    }
}

internal fun Layout.sleeveSpine(sleeve: Sleeve, theme: DrawTheme) {
    val ink = sleeve.palette.lettering
    val inset = if (sleeve.onPicture) 26.dp else 50.dp
    val heading = inset + if (sleeve.onAir) 103.dp else 69.dp
    val length = sleeve.end?.let { (it.length * 19).dp.coerceAtMost(166.dp) } ?: 36.dp
    val face = fontRegistry.textTypeface
    // 侧标跟随最终的封面或正文高度，分隔线从实际排出的竖排文字下方开始。
    Box(Modifier().width(spineWidth).overflowRatioHeight(1f, AxisAlignment.START), LayoutAlignment.LEFT_TOP) {
        lateinit var label: Layout
        Canvas(Modifier().fillMaxWidth().height(1.dp).overflowRatioHeight(1f, AxisAlignment.START)
            .background(sleeve.palette.strip), LayoutAlignment.TOP) { rect ->
            finishPaper(rect, theme, 0.22f)
            val x = rect.left + rect.width / 2
            val bottom = rect.bottom - inset.px
            Paint().use { paint ->
                paint.isAntiAlias = true
                paint.color = ink
                paint.strokeCap = PaintStrokeCap.ROUND
                paint.strokeWidth = 4.7f.px
                val y = rect.top + inset.px + 26.px
                for ((i, h) in listOf(8, 16, 25, 14, 21, 12, 8).withIndex()) {
                    val bar = x + (i - 3) * 7.px
                    drawLine(bar, y - h.px, bar, y + h.px, paint)
                }
                if (sleeve.onAir) {
                    paint.color = Color.makeRGB(231, 50, 34)
                    drawCircle(x, y + 53.px, 9.px, paint)
                }
                paint.color = ink.withAlpha(0.6f)
                paint.strokeWidth = 1.7f.px.coerceAtLeast(1f)
                drawLine(x, (label.position.y + label.height + 15.dp).px, x, bottom - length.px - 20.px, paint)
                paint.color = ink
                if (sleeve.end == null) {
                    paint.strokeWidth = 4.px
                    repeat(4) { i ->
                        val line = bottom - i * 9.px
                        drawLine(x - 17.px, line, x + 17.px, line - 12.px, paint)
                    }
                } else {
                    Font(face, 32.px).use { font ->
                        val bounds = font.measureText(sleeve.end)
                        if (bounds.width > 0 && bounds.height > 0) {
                            save()
                            translate(x, bottom - length.px)
                            rotate(90f)
                            scale(length.px / bounds.width, 25.px / bounds.height)
                            drawString(sleeve.end, -bounds.left, -bounds.top - bounds.height / 2, font, paint)
                            restore()
                        }
                    }
                }
            }
        }
        Column(Modifier().fillMaxWidth().margin(top = heading, bottom = length + inset + 53.dp), LayoutAlignment.TOP) {
            label = this
            Text(sleeve.label.toList().joinToString("\n"), ink, 31.dp, maxLinesCount = sleeve.label.length,
                textEmphasis = TextEmphasis(1.4f.dp), intrinsicAlignment = LayoutAlignment.CENTER,
                modifier = Modifier().fillMaxWidth())
        }
    }
}

internal fun Layout.soundSignature(ink: Int, code: InlineQrCode?) {
    Row(Modifier().fillMaxWidth().margin(top = 26.dp)) {
        Canvas(Modifier().fillWidth().height(80.dp), LayoutAlignment.LEFT) { rect ->
            val count = 70
            val step = rect.width / count
            val y = rect.top + rect.height / 2
            Paint().use { paint ->
                paint.color = ink
                paint.strokeCap = PaintStrokeCap.ROUND
                paint.strokeWidth = 4.px
                paint.isAntiAlias = true
                repeat(count) { i ->
                    val x = rect.left + step * (i + 0.5f)
                    val wave = abs(sin(i * 0.27) * cos(i * 0.58)) * (0.45 + 0.55 * sin(i * PI / count))
                    val height = rect.height * (0.05f + 0.4f * wave.toFloat())
                    drawLine(x, y - height, x, y + height, paint)
                }
            }
        }
        if (code != null) drawInlineQrCode(code)
    }
}

internal fun Layout.repeatIcon(ink: Int) {
    Canvas(Modifier().width(39.dp).height(39.dp).margin(right = 16.dp), LayoutAlignment.LEFT) { rect ->
        Paint().use { paint ->
            paint.color = ink
            paint.isAntiAlias = true
            paint.mode = PaintMode.STROKE
            paint.strokeWidth = 2f
            save()
            translate(rect.left, rect.top)
            scale(rect.width / 24, rect.height / 24)
            Path.makeFromSVGString("M2 12V9Q2 5 6 5H20M16 1L20 5L16 9M22 12V15Q22 19 18 19H4M8 15L4 19L8 23")
                .use { drawPath(it, paint) }
            restore()
        }
    }
}
