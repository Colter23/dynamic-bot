package top.colter.dynamic.draw

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Image
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.layout.asLayoutBody
import top.colter.dynamic.draw.layout.folio.FolioHeading
import top.colter.dynamic.draw.layout.folio.folioCover
import top.colter.dynamic.draw.layout.folio.folioHeading
import top.colter.dynamic.loadTestImage
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testMedia

class FolioDrawLayoutTest {
    private val cover = testMedia("cover", MediaKind.COVER)
    private val video = MediaCardBlock(
        card = DynamicMediaCard(
            kind = DynamicMediaCardKind.VIDEO,
            title = "夜游璃月港",
            cover = cover,
            durationSeconds = 576,
            metrics = listOf(DynamicMetric("play", display = "24.6万")),
        ),
        style = MediaCardStyle.LARGE,
    )
    private val live = LivePayload(roomId = "88", title = "弹唱电台", cover = cover, status = LiveStatus.OPEN)
    private val text = TextBlock(DynamicContent.text("今晚八点见！"))
    private val grid = ImageGridBlock(List(9) { ImageItem(testMedia("photo-$it", MediaKind.IMAGE)) })

    private fun render(update: SourceUpdate, config: DrawConfig): Image = when (update.payload) {
        is LivePayload -> renderLiveImage(update, config)
        is DynamicPayload -> renderDynamicImage(update, config)
    }

    // 用同一次运行中正常内容的渲染结果作对照，避免绑定特定系统字体的快照。
    private fun renderedBytes(payload: SourcePayload, resolver: DynamicImageResolver): ByteArray {
        val update = testDynamicUpdate(payload = payload).copy(link = "https://example.com/dynamic/123")
        val config = DrawConfig(
            platform = PlatformDescriptor.of("demo", "示例"),
            settings = DrawSettings(layout = "folio", ornament = DrawOrnament.QRCODE, scale = 0.5),
            imageResolver = resolver,
        )
        return render(update, config).use { image -> image.encodeToData()!!.use { it.bytes } }
    }

    @Test
    fun `empty posts and quoted posts prefer platform warnings and otherwise show a fallback`() {
        val empty = DynamicPayload(blocks = listOf(TextBlock(DynamicContent.text(" \n")), ImageGridBlock(emptyList())))
        val warning = DynamicLabel("该动态已被删除", DynamicLabelKind.WARNING)
        val hidden = empty.copy(labels = listOf(DynamicLabel("置顶"), warning, warning))
        fun message(value: String) = DynamicPayload(blocks = listOf(TextBlock(DynamicContent.text(value))))
        fun repost(body: DynamicPayload): DynamicPayload {
            val origin = testDynamicUpdate(payload = body)
            return DynamicPayload(blocks = listOf(text, RepostBlock(DynamicReferenceKind.ORIGIN, origin.key, embedded = origin)))
        }
        loadTestImage("image", "avatar1.jpg").use { avatar ->
            val resolver = DynamicImageResolver { avatar }
            fun checkBody(expected: DynamicPayload, actual: DynamicPayload) {
                assertTrue(renderedBytes(expected, resolver).contentEquals(renderedBytes(actual, resolver)))
            }
            checkBody(message(warning.text), hidden)
            checkBody(repost(message(warning.text)), repost(hidden))
            checkBody(message("动态暂不可用"), empty)
            checkBody(repost(message("原动态暂不可用")), repost(empty))
            checkBody(message("正常正文"), hidden.copy(blocks = message("正常正文").blocks))
        }
    }

    @Test
    fun `unavailable covers render like absent covers for video and live`() {
        loadTestImage("image", "avatar1.jpg").use { avatar ->
            val resolver = object : DynamicImageResolver {
                override fun image(image: MediaRef) = avatar
                override fun imageOrNull(image: MediaRef): Image? = null
            }
            val exclusive = video.copy(card = video.card.copy(badge = "充电专属"))
            val post = DynamicPayload(blocks = listOf(text, exclusive))
            val noCover = post.copy(blocks = listOf(text, exclusive.copy(card = exclusive.card.copy(cover = null))))
            assertTrue(renderedBytes(noCover, resolver).contentEquals(renderedBytes(post, resolver)))
            assertTrue(renderedBytes(live.copy(cover = null), resolver).contentEquals(renderedBytes(live, resolver)))
        }
    }

    @Test
    fun `featured video shows meaningful badges alongside duration and omits generic types`() {
        loadTestImage("image", "avatar1.jpg").use { image ->
            val resolver = DynamicImageResolver { image }
            fun sample(badge: String?, duration: Long = 576): ByteArray {
                val block = video.copy(card = video.card.copy(badge = badge, durationSeconds = duration))
                return renderedBytes(DynamicPayload(blocks = listOf(block)), resolver)
            }
            val plain = sample(null)
            for (label in listOf("视频", "投稿视频", "Video", "09:36")) {
                assertTrue(plain.contentEquals(sample(label)), label)
            }
            val exclusive = sample("充电专属")
            assertFalse(plain.contentEquals(exclusive))
            assertFalse(exclusive.contentEquals(sample("充电专属", 321)))
        }
    }

    @Test
    fun `masthead follows the outer post and ignores attached media`() {
        fun heading(vararg blocks: DynamicBlock) = DynamicPayload(blocks = blocks.toList()).folioHeading()
        val photo = grid.copy(images = grid.images.take(1))
        val attachment = video.copy(role = DynamicBlockRole.ADDITIONAL)
        val original = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(grid)))
        val repost = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)

        assertEquals(FolioHeading("Notes"), heading(text, attachment))
        assertEquals(FolioHeading("Photo"), heading(text, photo, attachment))
        assertEquals(FolioHeading("Gallery", "9 张图片"), heading(text, grid, attachment))
        assertEquals(FolioHeading("Repost"), heading(text, photo, repost))
        val withVideo = DynamicPayload(blocks = listOf(text, video, repost))
        assertEquals(FolioHeading("Repost"), withVideo.folioHeading())
        assertNull(withVideo.folioCover())
        assertEquals(FolioHeading("Video"), heading(text, video.copy(card = video.card.copy(cover = null))))
        val room = live.copy(cover = null, statusText = "轮播中", status = LiveStatus.ROUND)
        assertEquals(FolioHeading("Live", "轮播中"), room.asLayoutBody().folioHeading(room))
    }

    @Test
    fun `only a primary covered video or live room gets the magazine masthead`() {
        assertTrue(DrawLayoutRegistry.hasSuite("folio"))
        assertEquals(video, DynamicPayload(blocks = listOf(text, video)).folioCover())
        assertEquals(DynamicMediaCardKind.LIVE, live.asLayoutBody().folioCover()?.card?.kind)
        assertNull(live.copy(cover = null).asLayoutBody().folioCover())
        assertNull(DynamicPayload(blocks = listOf(grid, video)).folioCover())
        for (block in listOf(
            video.copy(role = DynamicBlockRole.ADDITIONAL),
            video.copy(style = MediaCardStyle.SMALL),
            video.copy(card = video.card.copy(kind = DynamicMediaCardKind.ARTICLE)),
            video.copy(card = video.card.copy(cover = null)),
            video.copy(card = video.card.copy(cover = testMedia("", MediaKind.COVER))),
        )) {
            assertNull(DynamicPayload(blocks = listOf(text, block)).folioCover())
        }
    }

    @Test
    fun `a tall photo spread decodes without enhanced scanning and keeps photo order`() {
        val intro = TextBlock(DynamicContent.text((1..11).joinToString("\n") { "第 $it 期的照片与随笔" }))
        val post = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(intro, grid)))
        loadTestImage("image", "avatar1.jpg").use { image ->
            val photos = mutableListOf<MediaRef>()
            val config = DrawConfig(
                platform = PlatformDescriptor.of("demo", "示例"),
                settings = DrawSettings(layout = "folio", ornament = DrawOrnament.QRCODE, scale = 1.0),
                imageResolver = DynamicImageResolver { ref ->
                    if (ref.kind == MediaKind.IMAGE) photos += ref
                    image
                },
            )
            renderDynamicImage(post, config).use { page ->
                assertEquals(grid.images.map { it.image }, photos)
                assertEquals(post.link, page.decodeQrCode(tryHarder = false).text)
            }
        }
    }

    @Test
    fun `header and media codes stay readable and point to the outer post across scales`() {
        val reservation = MediaCardBlock(
            card = DynamicMediaCard(title = "直播预约：周末音乐会", description = "05-15 22:00 直播\n65人预约"),
            style = MediaCardStyle.MINI,
            role = DynamicBlockRole.ADDITIONAL,
        )
        fun post(vararg blocks: DynamicBlock) = testDynamicUpdate(payload = DynamicPayload(blocks = blocks.toList()))
        fun repost(original: SourceUpdate) = post(
            text, RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original),
        )
        val original = post(text, reservation).copy(link = "https://example.com/original")
        val samples = listOf(
            post(text) to true,
            post(text, grid) to true,
            post(text, video) to false,
            repost(repost(original)) to false,
            testDynamicUpdate(payload = live) to false,
            testDynamicUpdate(payload = live.copy(cover = null)) to false,
        )
        loadTestImage("image", "avatar1.jpg").use { image ->
            for (scale in listOf(0.32, 1.0)) {
                val config = DrawConfig(
                    platform = PlatformDescriptor.of("demo", "示例"),
                    settings = DrawSettings(layout = "folio", ornament = DrawOrnament.QRCODE, scale = scale),
                    imageResolver = DynamicImageResolver { image },
                )
                for ((sample, inHeader) in samples) {
                    val update = sample.copy(link = "https://example.com/dynamic/12345678901234")
                    render(update, config).use {
                        assertEquals((1000 * scale).toInt(), it.width)
                        val code = it.decodeQrCode()
                        assertEquals(update.link, code.text)
                        val centerY = code.resultPoints.map { point -> point.y }.average()
                        assertEquals(inHeader, centerY < it.height / 2.0, "二维码落点错误，倍率 $scale")
                    }
                }
            }
        }
    }
}
