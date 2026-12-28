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
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.core.data.*
import top.colter.dynamic.core.link.LinkPreview
import top.colter.dynamic.core.plugin.PlatformDrawAssetKeys
import top.colter.dynamic.draw.layout.schedule
import top.colter.dynamic.draw.layout.starletter.LetterMedia
import top.colter.dynamic.draw.layout.starletter.compactDetails
import top.colter.dynamic.draw.layout.ticketDetails
import top.colter.dynamic.draw.layout.trailingCard
import top.colter.dynamic.draw.layout.visibleLayoutBody
import top.colter.dynamic.draw.resource.PlatformDrawAssetResolver
import top.colter.dynamic.loadTestImage
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testMedia

class StarLetterDrawLayoutTest {
    @Test
    fun `reservation keeps a single count and short reward notice`() {
        val reward = "预约有奖：纪念挂件十份"
        val block = MediaCardBlock(
            DynamicMediaCard(
                title = "直播预约：周年庆典", badge = "已预约", info = reward,
                description = "12-29 19:30 直播\n1.4万人预约\n$reward\n14334人预约",
            ), MediaCardStyle.MINI,
        )
        val media = LetterMedia(block, DrawConfig(platform = PlatformDescriptor.of("demo", "示例")))
        assertEquals("14334人预约  ·  预约有奖", media.compactDetails().description)
        assertEquals("", media.compactDetails().summary)
    }

    @Test
    fun `unavailable cover moves duration back to the caption and blank reposts have a message`() {
        val missing = object : DynamicImageResolver {
            override fun image(image: MediaRef): Image = error("不应加载占位图")
            override fun imageOrNull(image: MediaRef): Image? = null
        }
        val config = DrawConfig(platform = PlatformDescriptor.of("demo", "示例"), imageResolver = missing)
        val block = MediaCardBlock(
            DynamicMediaCard(
                kind = DynamicMediaCardKind.VIDEO, title = "合奏", cover = testMedia("bad", MediaKind.COVER),
                description = "首场\n回放", durationSeconds = 29,
            ), MediaCardStyle.LARGE,
        )
        val media = LetterMedia(block, config)
        assertNull(media.largeCover)
        assertEquals("首场 回放", media.compactDetails().description)
        assertEquals("00:29", media.compactDetails().summary)
        val empty = ImageGridBlock(emptyList())
        val blank = DynamicPayload(blocks = listOf(empty))
        val message = assertIs<TextBlock>(blank.visibleLayoutBody(repost = true).blocks.single())
        assertEquals("原动态暂不可用", message.content.plainText)
        val post = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(block, empty)))
        val quote = RepostBlock(DynamicReferenceKind.REPOST, post.key, embedded = post)
        assertEquals(block, DynamicPayload(blocks = listOf(quote)).trailingCard())
    }

    @Test
    fun `dense codes decode in the full page without enhanced scanning`() {
        loadTestImage("image", "avatar1.jpg").use { avatar ->
            val update = testDynamicUpdate().copy(link = "https://example.com/video/".padEnd(208, 'a'))
            val card = MediaCardBlock(DynamicMediaCard(title = "回放"), MediaCardStyle.LARGE)
            for (scale in listOf(0.32, 0.68)) {
                val config = DrawConfig(
                    platform = PlatformDescriptor.of("demo", "示例"), imageResolver = DynamicImageResolver { avatar },
                    settings = DrawSettings(layout = "starletter", ornament = DrawOrnament.QRCODE, scale = scale),
                )
                for (sample in listOf(update, update.copy(payload = DynamicPayload(blocks = listOf(card))))) {
                    renderDynamicImage(sample, config).use { assertEquals(update.link, it.decodeQrCode(false).text) }
                }
            }
        }
    }

    @Test
    fun `avatar and code are positioned independently from the paper edges`() {
        val update = testDynamicUpdate().copy(link = "https://example.com/post/1234567890")
        loadTestImage("image", "avatar1.jpg").use { avatar ->
            val config = DrawConfig(
                platform = PlatformDescriptor.of("demo", "示例"),
                settings = DrawSettings(layout = "starletter", ornament = DrawOrnament.QRCODE, themeColors = "#24182D"),
                imageResolver = DynamicImageResolver { avatar },
            )
            renderDynamicImage(update, config).use { page ->
                val code = page.decodeQrCode(tryHarder = false)
                assertEquals(update.link, code.text)
                val points = code.resultPoints.take(3)
                val center = (points.minOf { it.y } + points.maxOf { it.y }) / 2
                Bitmap.makeFromImage(page).use { pixels ->
                    val paper = pixels.getColor(500, 45)
                    val ring = (45..201).filter { pixels.getColor(128, it) != paper }
                    assertEquals(31f + 30 + 62, (ring.first() + ring.last()) / 2f, 2f)
                    val box = (700..962).filter { pixels.getColor(it, center.toInt()) != paper }
                    assertEquals(148, box.size)
                    val top = (32..150).first { pixels.getColor((box.first() + box.last()) / 2, it) != paper }
                    assertEquals(31 + 12, top)
                    assertEquals(page.width - box.last() - 1, top)
                }
            }
        }
    }

    @Test
    fun `post code includes a centered platform mark and decodes on light and dark paper`() {
        val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(
            TextBlock(DynamicContent.text("图文动态")),
            ImageGridBlock(listOf(ImageItem(testMedia("photo", MediaKind.IMAGE)))),
        ))).copy(link = "https://example.com/post/1234567890123")
        loadTestImage("image", "avatar1.jpg").use { avatar ->
            Surface.makeRasterN32Premul(32, 32).use { surface ->
                surface.canvas.clear(Color.RED)
                surface.makeImageSnapshot().use { logo ->
                    val assets = object : PlatformDrawAssetResolver {
                        override fun image(platformId: PlatformId, key: String, width: Int?, height: Int?): Image? =
                            logo.takeIf { key == PlatformDrawAssetKeys.PRIMARY_LOGO }
                    }
                    for (scale in listOf(0.32, 0.5, 1.0)) for (theme in listOf("#FC90A8", "#24182D")) {
                        val config = DrawConfig(
                            platform = PlatformDescriptor.of("demo", "示例"), assetResolver = assets,
                            settings = DrawSettings(layout = "starletter", ornament = DrawOrnament.QRCODE,
                                themeColors = theme, scale = scale),
                            imageResolver = DynamicImageResolver { avatar },
                        )
                        renderDynamicImage(update, config).use { page ->
                            val result = page.decodeQrCode(tryHarder = false)
                            assertEquals(update.link, result.text)
                            val points = result.resultPoints.take(3)
                            val x = (points.minOf { it.x } + points.maxOf { it.x }) / 2
                            val y = (points.minOf { it.y } + points.maxOf { it.y }) / 2
                            assertEquals(page.width - x, y, 0.5f)
                            Bitmap.makeFromImage(page).use { pixels ->
                                assertEquals(Color.RED, pixels.getColor(x.toInt(), y.toInt()))
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `video caption and single photo have a divider in both posts and quotes`() {
        val video = MediaCardBlock(
            DynamicMediaCard(kind = DynamicMediaCardKind.VIDEO, title = "视频", description = "视频简介",
                cover = testMedia("cover", MediaKind.COVER)), MediaCardStyle.LARGE,
        )
        val photo = ImageGridBlock(listOf(ImageItem(testMedia("photo", MediaKind.IMAGE))))
        val original = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(video, photo)))
        val quote = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)
        val repost = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(quote)))
        Surface.makeRasterN32Premul(320, 180).use { surface ->
            surface.canvas.clear(Color.GREEN)
            surface.makeImageSnapshot().use { image ->
                val config = DrawConfig(
                    platform = PlatformDescriptor.of("demo", "示例"),
                    settings = DrawSettings(layout = "starletter", ornament = DrawOrnament.NONE),
                    imageResolver = DynamicImageResolver { image },
                )
                for (sample in listOf(original, repost)) {
                    renderDynamicImage(sample, config).use { page ->
                        Bitmap.makeFromImage(page).use { pixels ->
                            val x = if (sample === original) 500 else 513
                            val photos = (0 until page.height).filter { pixels.getColor(x, it) == Color.GREEN }
                            val gap = photos.zipWithNext().single { (start, end) -> end - start > 10 }
                            val divider = (gap.first..gap.second).any { pixels.getColor(x, it) == config.theme.primaryColor }
                            assertTrue(divider, "视频说明和图片之间应有星形分隔线")
                        }
                    }
                }
            }
        }
    }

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
            fun captionHeight(card: DynamicMediaCard): Int {
                val original = testDynamicUpdate(
                    externalId = "video",
                    payload = DynamicPayload(blocks = listOf(MediaCardBlock(card, MediaCardStyle.SMALL))),
                )
                val repost = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)
                val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(repost)))
                    .copy(link = "https://example.com/dynamic/12345678901234")
                // 二维码可能比文案更高。只量缩略图右侧的文字，避开折线、角标和二维码。
                return renderDynamicImage(update, config).use { page ->
                    Bitmap.makeFromImage(page).use { pixels ->
                        val paper = pixels.getColor(400, page.height - 45)
                        val rows = (page.height - 245 until page.height - 65).filter { y ->
                            (300..465).any { x -> pixels.getColor(x, y) != paper }
                        }
                        rows.last() - rows.first()
                    }
                }
            }
            assertTrue(captionHeight(withStats) >= captionHeight(video) + 20, "统计行应有独立的绘制空间")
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
