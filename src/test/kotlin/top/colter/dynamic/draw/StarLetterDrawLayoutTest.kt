package top.colter.dynamic.draw

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Image
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.link.LinkPreview
import top.colter.dynamic.draw.layout.schedule
import top.colter.dynamic.draw.layout.ticketDetails
import top.colter.dynamic.loadTestImage
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testMedia

class StarLetterDrawLayoutTest {
    @Test
    fun `coverless link keeps metrics once for both compact and long descriptions`() {
        val preview = LinkPreview(
            platformId = PlatformId.of("demo"), kind = "article", id = "123",
            url = "https://www.example.com/read/123", title = "无封面专栏",
            description = "这篇专栏介绍绘图布局。".repeat(9),
            metrics = listOf(DynamicMetric("like", display = "9200"), DynamicMetric("comment", display = "316")),
        )
        val compact = assertIs<DynamicPayload>(buildLinkPreviewSourceUpdate(preview).payload)
        val compactDetails = assertIs<MediaCardBlock>(compact.blocks.single()).ticketDetails()
        assertEquals(preview.description, compactDetails.description)
        assertEquals("9200点赞 / 316评论", compactDetails.summary)

        val long = preview.copy(description = preview.description.repeat(2))
        val expanded = assertIs<DynamicPayload>(buildLinkPreviewSourceUpdate(long).payload)
        assertIs<TextBlock>(expanded.blocks.first())
        val expandedDetails = assertIs<MediaCardBlock>(expanded.blocks.last()).ticketDetails()
        assertEquals("example.com / ${preview.url}", expandedDetails.description)
        assertEquals(compactDetails.summary, expandedDetails.summary)
    }

    @Test
    fun `related video moves the separate duration field without changing timestamps in prose`() {
        val block = MediaCardBlock(
            card = DynamicMediaCard(
                kind = DynamicMediaCardKind.VIDEO, title = "相关视频", durationSeconds = 201,
                description = "从 03:21 回看 / 03:21", cover = testMedia("cover", MediaKind.COVER),
            ),
            style = MediaCardStyle.MINI,
            role = DynamicBlockRole.ADDITIONAL,
        )
        val details = block.ticketDetails()
        assertEquals("从 03:21 回看", details.description)
        assertEquals("03:21", details.summary)
        val large = block.copy(style = MediaCardStyle.LARGE).ticketDetails()
        assertEquals(details.description, large.description)
        assertEquals("", large.summary)
    }

    @Test
    fun `reservation count on the fourth line survives an unrecognized time`() {
        val block = MediaCardBlock(
            card = DynamicMediaCard(
                title = "周末音乐会", description = "直播预约\n今晚八点\n已预约\n1234人预约",
                badge = "已预约", info = "已预约",
            ),
            style = MediaCardStyle.MINI,
            role = DynamicBlockRole.ADDITIONAL,
        )
        assertNull(block.schedule())
        val details = block.ticketDetails()
        assertEquals("直播预约\n今晚八点", details.description)
        assertEquals("1234人预约", details.summary)
    }

    @Test
    fun `reposted video allocates space for statistics below a full description`() {
        val video = DynamicMediaCard(
            kind = DynamicMediaCardKind.VIDEO, title = "合奏回放", description = "第一行\n第二行\n第三行\n第四行",
            cover = testMedia("cover", MediaKind.COVER), badge = "投稿视频",
        )
        val withStats = video.copy(durationSeconds = 201, metrics = listOf(DynamicMetric("play", display = "2.5万")))
        val summary = MediaCardBlock(withStats, MediaCardStyle.SMALL).ticketDetails().summary
        assertTrue("03:21" in summary && "2.5万播放" in summary)

        loadTestImage("image", "avatar1.jpg").use { avatar ->
            val config = DrawConfig(
                platform = PlatformDescriptor.of("demo", "示例"),
                settings = DrawSettings(layout = "starletter", ornament = DrawOrnament.QRCODE),
                imageResolver = DynamicImageResolver { avatar },
            )
            fun height(card: DynamicMediaCard): Int {
                val original = testDynamicUpdate(
                    externalId = "video",
                    payload = DynamicPayload(blocks = listOf(MediaCardBlock(card, MediaCardStyle.SMALL))),
                )
                val repost = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)
                val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(repost)))
                    .copy(link = "https://example.com/dynamic/12345678901234")
                return renderDynamicImage(update, config).use { it.height }
            }
            assertTrue(height(withStats) > height(video), "统计行应有独立的绘制空间")
        }
    }

    @Test
    fun `author and repost ticket codes point to the outer update at small and normal scales`() {
        assertTrue(DrawLayoutRegistry.hasSuite("starletter"))
        val original = testDynamicUpdate(
            externalId = "original",
            payload = DynamicPayload(blocks = listOf(
                MediaCardBlock(
                    card = DynamicMediaCard(
                        title = "直播预约：周末音乐会",
                        description = "05-15 22:00 直播\n65人预约",
                        badge = "已预约",
                    ),
                    style = MediaCardStyle.MINI,
                    role = DynamicBlockRole.ADDITIONAL,
                ),
            )),
        )
        val update = testDynamicUpdate().copy(link = "https://example.com/dynamic/12345678901234")
        val repost = update.copy(payload = DynamicPayload(blocks = listOf(
            TextBlock(DynamicContent.text("周末见！")),
            RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original),
        )))
        loadTestImage("image", "avatar1.jpg").use { avatar ->
            for (scale in listOf(0.32, 1.0)) {
                val config = DrawConfig(
                    platform = PlatformDescriptor.of("demo", "示例"),
                    settings = DrawSettings(layout = "starletter", ornament = DrawOrnament.QRCODE, scale = scale),
                    imageResolver = DynamicImageResolver { avatar },
                )
                for (sample in listOf(update, repost)) {
                    renderDynamicImage(sample, config).use { image ->
                        assertEquals((1000 * scale).toInt(), image.width)
                        assertEquals(update.link, image.decodeQrCode().text)
                    }
                }
            }
        }
    }
}

internal fun Image.decodeQrCode(tryHarder: Boolean = true): com.google.zxing.Result {
    val bitmap = encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
    val pixels = bitmap.getRGB(0, 0, width, height, null, 0, width)
    val source = RGBLuminanceSource(width, height, pixels)
    return QRCodeReader().decode(
        BinaryBitmap(HybridBinarizer(source)),
        if (tryHarder) mapOf(DecodeHintType.TRY_HARDER to true) else emptyMap(),
    )
}
