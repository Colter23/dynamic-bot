package top.colter.dynamic.draw

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.link.LinkKinds
import top.colter.dynamic.core.link.LinkPreview
import top.colter.dynamic.draw.layout.soundfield.sleeve
import top.colter.dynamic.draw.layout.soundfield.soundFieldBody
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testMedia

class SoundFieldDrawLayoutTest {
    private val photo = testMedia("photo", MediaKind.IMAGE)
    private val grid = ImageGridBlock(listOf(ImageItem(photo)))
    private val video = MediaCardBlock(
        DynamicMediaCard(kind = DynamicMediaCardKind.VIDEO, title = "海边散步",
            cover = testMedia("cover", MediaKind.COVER), durationSeconds = 576),
        MediaCardStyle.LARGE,
    )

    private fun config(image: Image, scale: Double) = DrawConfig(
        platform = PlatformDescriptor.of("demo", "示例"),
        settings = DrawSettings(layout = "soundfield", ornament = DrawOrnament.QRCODE, scale = scale),
        imageResolver = DynamicImageResolver { image },
    )

    @Test
    fun `cover and single photo leave the spine clear and reach the right edge of the sleeve`() {
        Surface.makeRasterN32Premul(320, 180).use { surface ->
            surface.canvas.clear(Color.GREEN)
            surface.makeImageSnapshot().use { image ->
                val config = config(image, 1.0)
                for (block in listOf(video, grid)) {
                    val post = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(block)))
                    renderDynamicImage(post, config).use { page ->
                        Bitmap.makeFromImage(page).use { pixels ->
                            // 纯色图中线的左右边界可以检测居中布局误吞半条侧标的问题。
                            val row = (0 until page.width).filter { pixels.getColor(it, 400) == Color.GREEN }
                            assertTrue(row.first() in 124..128, "左边需要留出 52dp 页边和 74dp 侧标")
                            assertTrue(row.last() in 945..949, "右侧应与作者栏对齐")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `wide banners and photos keep their aspect ratio with a single page spine`() {
        Surface.makeRasterN32Premul(960, 100).use { surface ->
            surface.canvas.clear(Color.GREEN)
            surface.makeImageSnapshot().use { image ->
                val config = config(image, 1.0)
                val banner = buildLinkPreviewSourceUpdate(LinkPreview(
                    platformId = PlatformId.of("demo"), kind = LinkKinds.USER, id = "42",
                    url = "https://example.com/42", title = "用户主页", cover = video.card.cover,
                ))
                val post = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(grid)))
                for (update in listOf(banner, post)) {
                    val sleeve = update.payload.soundFieldBody().sleeve(config, update)
                    assertFalse(sleeve.onPicture)
                    renderDynamicImage(update, config).use { page ->
                        Bitmap.makeFromImage(page).use { pixels ->
                            val rows = (0 until page.height).filter { pixels.getColor(500, it) == Color.GREEN }
                            // 作者栏下直接接 822dp 宽的原比例横幅，避免留出整条竖标的高度。
                            assertTrue(rows.first() in 180..225)
                            assertTrue(rows.size in 83..88)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `only link previews use the trailing card to classify a long description`() {
        val config = DrawConfig(platform = PlatformDescriptor.of("demo", "示例"))
        for ((kind, expected) in listOf(LinkKinds.VIDEO to "视频", LinkKinds.USER to "用户",
            "article" to "专栏", "other" to "链接")) {
            val preview = LinkPreview(
                platformId = PlatformId.of("demo"), kind = kind, id = "42",
                url = "https://example.com/42", title = "长简介", description = "正文".repeat(100),
            )
            val update = buildLinkPreviewSourceUpdate(preview)
            val body = update.payload.soundFieldBody()
            assertEquals(DynamicBlockRole.ADDITIONAL, body.blocks.last().role)
            assertEquals(expected, body.sleeve(config, update).label)
            assertEquals("随笔", body.sleeve(config, testDynamicUpdate(payload = body)).label)
        }
    }

    @Test
    fun `publisher colors tint both the paper and the spine in each brightness mode`() {
        val post = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(TextBlock(DynamicContent.text("随笔")))))
        Surface.makeRasterN32Premul(32, 32).use { surface ->
            surface.makeImageSnapshot().use { image ->
                val config = config(image, 1.0)
                fun colors(hex: String): Pair<Int, Int> {
                    val theme = DrawThemeFactory.fromThemeColorText(hex)
                    return renderDynamicImage(post, config.copy(theme = theme)).use { page ->
                        Bitmap.makeFromImage(page).use { it.getColor(10, 10) to it.getColor(960, 10) }
                    }
                }
                for ((a, b) in listOf("#FE65A6" to "#BFFAFF", "#451022" to "#103544")) {
                    val first = colors(a)
                    val second = colors(b)
                    assertNotEquals(first.first, second.first, "侧标应随主题色变化")
                    assertNotEquals(first.second, second.second, "纸面应随主题色变化")
                }
            }
        }
    }

    @Test
    fun `footer codes point to the outer post on photo pages and reposted reservations`() {
        val reservation = MediaCardBlock(
            DynamicMediaCard(title = "直播预约：周末音乐会", description = "05-15 22:00 直播\n65人预约"),
            MediaCardStyle.MINI, DynamicBlockRole.ADDITIONAL,
        )
        val original = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(grid, reservation)))
            .copy(link = "https://example.com/original")
        val quote = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)
        val link = "https://example.com/dynamic/12345678901234"
        Surface.makeRasterN32Premul(128, 128).use { surface ->
            surface.canvas.clear(Color.WHITE)
            surface.makeImageSnapshot().use { image ->
                for (scale in listOf(0.32, 1.0)) {
                    val config = config(image, scale)
                    for (blocks in listOf(listOf(grid), listOf(grid, reservation), listOf(quote))) {
                        val post = testDynamicUpdate(payload = DynamicPayload(blocks = blocks)).copy(link = link)
                        renderDynamicImage(post, config).use { page ->
                            val code = page.decodeQrCode(tryHarder = false)
                            assertEquals(link, code.text)
                            assertTrue(code.resultPoints.all { it.x > page.width / 2 && it.y > page.height / 2 })
                        }
                    }
                }
            }
        }
    }
}
