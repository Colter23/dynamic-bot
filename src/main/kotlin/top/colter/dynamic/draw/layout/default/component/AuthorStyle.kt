package top.colter.dynamic.draw.layout.default.component

import org.jetbrains.skia.Color
import top.colter.dynamic.draw.DrawTheme
import top.colter.dynamic.draw.DrawThemeMode
import top.colter.skiko.Dp
import top.colter.skiko.data.Gradient
import top.colter.skiko.data.LayoutAlignment
import top.colter.skiko.data.Shadow
import top.colter.skiko.data.TextShadow
import top.colter.skiko.dp
import top.colter.skiko.withAlpha

private val defaultAuthorAccentColor = Color.makeRGB(251, 114, 153)

/**
 * 作者卡片整体样式。
 *
 * default 布局使用完整卡片、头图背景和阴影；minimal 布局只复用 [AuthorContentStyle]。
 */
internal data class AuthorCardStyle(
    val height: Dp,
    val radius: Dp,
    val shadows: List<Shadow>,
    val content: AuthorContentStyle,
    val headBackground: AuthorHeadBackgroundStyle,
)

/**
 * 作者头图背景样式。
 */
internal sealed interface AuthorHeadBackgroundStyle {
    val radius: Dp
}

/**
 * 无主题对象时的旧版头图样式。
 */
internal data class AuthorFallbackHeadBackgroundStyle(
    override val radius: Dp,
    val imageAlpha: Float,
    val gradient: Gradient,
) : AuthorHeadBackgroundStyle

/**
 * 有主题对象时的头图调和样式。
 */
internal data class AuthorThemedHeadBackgroundStyle(
    override val radius: Dp,
    val baseGradientColors: List<Int>,
    val blur: Dp,
    val blurredImageAlpha: Float,
    val originalImageAlpha: Float,
    val tintGradientColors: List<Int>,
    val washColor: Int,
) : AuthorHeadBackgroundStyle

/**
 * 作者内容行样式，不包含外层卡片、背景、圆角和阴影。
 */
internal data class AuthorContentStyle(
    val height: Dp,
    val avatar: AuthorAvatarStyle,
    val text: AuthorTextBlockStyle,
    val codeInset: Dp = 0.dp,
)

/**
 * 头像区域样式。
 */
internal data class AuthorAvatarStyle(
    val size: Dp,
    val left: Dp,
    val textSpacing: Dp,
)

/**
 * 名称和时间的文字区域样式。
 *
 * 时间行通过名称行高和 [timeTopSpacing] 推导，
 * 避免描边或阴影增大 Text 自身测量尺寸后反过来撑开布局。
 */
internal data class AuthorTextBlockStyle(
    val rightSpacing: Dp,
    val timeTopSpacing: Dp,
    val name: AuthorTextLineStyle,
    val time: AuthorTextLineStyle,
) {
    val timeTop: Dp get() = name.lineHeight + timeTopSpacing
    val height: Dp get() = timeTop + time.lineHeight
}

/**
 * 单行文字的固定行盒样式。
 */
internal data class AuthorTextLineStyle(
    val left: Dp,
    val fontSize: Dp,
    val lineHeight: Dp,
    val color: Int,
    val strokeWidth: Dp,
    val strokeColor: Int,
    val bleedVertical: Dp,
    val shadows: List<TextShadow>,
)

internal val defaultCodeSize = 140.dp
internal val minimalCodeSize = 132.dp
private val defaultCodeInset = 12.dp

internal fun defaultAuthorCardStyle(
    hasQrCode: Boolean,
    theme: DrawTheme? = null,
): AuthorCardStyle {
    val content = defaultAuthorContentStyle(hasQrCode, theme)
    return AuthorCardStyle(
        height = content.height,
        radius = 15.dp,
        shadows = Shadow.ELEVATION_3,
        content = content,
        headBackground = defaultAuthorHeadBackgroundStyle(theme),
    )
}

internal fun defaultAuthorContentStyle(
    hasQrCode: Boolean,
    theme: DrawTheme? = null,
): AuthorContentStyle {
    return defaultAuthorContentStyle(hasQrCode, theme?.primaryColor ?: defaultAuthorAccentColor)
}

internal fun defaultAuthorContentStyle(
    hasQrCode: Boolean,
    accentColor: Int,
): AuthorContentStyle {
    val nameShadows = listOf(
        TextShadow(
            offsetX = 2.dp,
            offsetY = 3.dp,
            blur = 3.dp,
            color = Color.BLACK.withAlpha(0.3f),
        ),
        TextShadow(
            offsetX = 0.dp,
            offsetY = 0.dp,
            blur = 8.dp,
            color = accentColor.withAlpha(0.8f),
        ),
    )

    return AuthorContentStyle(
        height = if (hasQrCode) defaultCodeSize + defaultCodeInset * 2 else 136.dp,
        codeInset = defaultCodeInset,
        avatar = AuthorAvatarStyle(
            size = if (hasQrCode) 120.dp else 104.dp,
            left = 30.dp,
            textSpacing = 22.dp,
        ),
        text = AuthorTextBlockStyle(
            rightSpacing = 16.dp,
            timeTopSpacing = 6.dp,
            name = AuthorTextLineStyle(
                left = (-21).dp,
                fontSize = if (hasQrCode) 46.dp else 43.dp,
                lineHeight = 66.dp,
                color = Color.WHITE.withAlpha(0.94f),
                strokeWidth = 7.dp,
                strokeColor = accentColor,
                bleedVertical = 20.dp,
                shadows = nameShadows,
            ),
            time = AuthorTextLineStyle(
                left = 0.dp,
                fontSize = 31.dp,
                lineHeight = 40.dp,
                color = Color.WHITE.withAlpha(0.9f),
                strokeWidth = 5.dp,
                strokeColor = accentColor.withAlpha(0.6f),
                bleedVertical = 10.dp,
                shadows = authorTimeShadows,
            ),
        ),
    )
}

internal fun minimalAuthorContentStyle(hasQrCode: Boolean, theme: DrawTheme): AuthorContentStyle {
    val nameShadows = listOf(
        TextShadow(
            offsetX = 0.dp,
            offsetY = 0.dp,
            blur = 8.dp,
            color = theme.primaryColor.withAlpha(0.5f),
        ),
    )
    return AuthorContentStyle(
        height = if (hasQrCode) minimalCodeSize else 108.dp,
        avatar = AuthorAvatarStyle(
            size = if (hasQrCode) 112.dp else 100.dp,
            left = 12.dp,
            textSpacing = 22.dp,
        ),
        text = AuthorTextBlockStyle(
            rightSpacing = 16.dp,
            timeTopSpacing = 6.dp,
            name = AuthorTextLineStyle(
                left = (-20).dp,
                fontSize = 43.dp,
                lineHeight = 58.dp,
                color = Color.WHITE.withAlpha(0.94f),
                strokeWidth = 5.dp,
                strokeColor = theme.readableAccentColor,
                bleedVertical = 20.dp,
                shadows = nameShadows,
            ),
            time = AuthorTextLineStyle(
                left = 0.dp,
                fontSize = 30.dp,
                lineHeight = 36.dp,
                color = Color.WHITE.withAlpha(0.9f),
                strokeWidth = 5.dp,
                strokeColor = theme.readableAccentColor.withAlpha(0.6f),
                bleedVertical = 8.dp,
                shadows = authorTimeShadows,
            ),
        ),
    )
}

private fun defaultAuthorHeadBackgroundStyle(theme: DrawTheme?): AuthorHeadBackgroundStyle {
    if (theme == null) {
        return AuthorFallbackHeadBackgroundStyle(
            radius = 15.dp,
            imageAlpha = 0.85f,
            gradient = Gradient(
                LayoutAlignment.LEFT,
                LayoutAlignment.RIGHT,
                listOf(
                    Color.BLACK.withAlpha(0.2f),
                    Color.BLACK.withAlpha(0.2f),
                    Color.BLACK.withAlpha(0f),
                    Color.BLACK.withAlpha(0.2f),
                ),
            ),
        )
    }

    val darkTheme = theme.mode == DrawThemeMode.DARK
    return AuthorThemedHeadBackgroundStyle(
        radius = 15.dp,
        baseGradientColors = theme.backgroundColors,
        blur = 5.dp,
        blurredImageAlpha = if (darkTheme) 0.50f else 0.40f,
        originalImageAlpha = if (darkTheme) 0.12f else 0.08f,
        tintGradientColors = listOf(
            theme.primaryColor.withAlpha(if (darkTheme) 0.16f else 0.09f),
            theme.readableAccentColor.withAlpha(if (darkTheme) 0.09f else 0.07f),
            theme.primaryColor.withAlpha(if (darkTheme) 0.10f else 0.07f),
        ),
        washColor = if (darkTheme) {
            Color.makeRGB(8, 12, 22).withAlpha(0.18f)
        } else {
            Color.WHITE.withAlpha(0.22f)
        },
    )
}

private val authorTimeShadows = listOf(
    TextShadow(
        offsetX = 2.dp,
        offsetY = 2.dp,
        blur = 2.dp,
        color = Color.BLACK.withAlpha(0.2f),
    ),
)
