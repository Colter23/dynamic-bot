package top.colter.dynamic.draw

import kotlin.test.Test
import kotlin.test.assertEquals
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.draw.resource.PlatformDrawAssetResolver
import top.colter.dynamic.loadTestImage
import top.colter.dynamic.testDynamicUpdate

class AuthorQrCodeTest {
    @Test
    fun `author codes on dark banners and cards keep their platform mark and link`() {
        val post = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(TextBlock(DynamicContent.text("图文动态")))))
            .copy(link = "https://example.com/post/1234567890123")
        val live = post.copy(payload = LivePayload("0613", "夜巡", status = LiveStatus.OPEN))
        loadTestImage("image", "avatar1.jpg").use { face ->
            Surface.makeRasterN32Premul(32, 32).use { surface ->
                surface.canvas.clear(Color.RED)
                surface.makeImageSnapshot().use { mark ->
                    val assets = object : PlatformDrawAssetResolver {
                        override fun image(platformId: PlatformId, key: String, width: Int?, height: Int?): Image? =
                            mark.takeIf { key == PlatformDrawAssetKeys.PRIMARY_LOGO }
                    }
                    for (layout in listOf("default", "minimal")) for (scale in listOf(0.32, 1.0)) {
                        val config = DrawConfig(
                            platform = PlatformDescriptor.of("demo", "示例"),
                            settings = DrawSettings(layout = layout, ornament = DrawOrnament.QRCODE,
                                themeColors = "#24182D", scale = scale),
                            assetResolver = assets,
                            imageResolver = DynamicImageResolver { face },
                        )
                        renderDynamicImage(post, config).use { page ->
                            val result = page.decodeQrCode(false)
                            assertEquals(post.link, result.text)
                            val points = result.resultPoints.take(3)
                            val x = (points.minOf { it.x } + points.maxOf { it.x }) / 2
                            val y = (points.minOf { it.y } + points.maxOf { it.y }) / 2
                            assertEquals(page.width - x, y, 1f)
                            Bitmap.makeFromImage(page).use { pixels ->
                                assertEquals(Color.RED, pixels.getColor(x.toInt(), y.toInt()))
                            }
                        }
                        renderLiveImage(live, config).use { page ->
                            assertEquals(live.link, page.decodeQrCode(false).text)
                        }
                    }
                }
            }
        }
    }
}
