package top.colter.dynamic.draw

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import top.colter.dynamic.DrawOrnament
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.core.data.*
import top.colter.dynamic.draw.layout.relay.RelayType
import top.colter.dynamic.draw.layout.relay.relaySection
import top.colter.dynamic.testDynamicUpdate
import top.colter.dynamic.testMedia

class RelayDrawLayoutTest {
    private val grid = ImageGridBlock(listOf(ImageItem(testMedia("photo", MediaKind.IMAGE))))
    private val clip = MediaCardBlock(
        DynamicMediaCard(kind = DynamicMediaCardKind.VIDEO, title = "四号谷地", cover = testMedia("sunset", MediaKind.COVER),
            durationSeconds = 576, metrics = listOf(DynamicMetric("play", display = "24.6万"))),
        MediaCardStyle.LARGE,
    )
    private val reservation = MediaCardBlock(
        DynamicMediaCard(kind = DynamicMediaCardKind.LINK, title = "直播预约：夜巡", description = "06-13 20:00 直播\n83人预约"),
        MediaCardStyle.MINI, DynamicBlockRole.ADDITIONAL,
    )

    @Test
    fun `outer content decides whether the page gets a media footer`() {
        val extra = clip.copy(role = DynamicBlockRole.ADDITIONAL)
        fun section(vararg blocks: DynamicBlock) = DynamicPayload(blocks = blocks.toList()).relaySection()
        assertEquals(RelayType.EVENT, section(reservation).type)
        assertEquals(RelayType.PHOTO, section(grid, reservation).type)
        assertEquals(RelayType.ALBUM, section(grid, grid).type)
        assertNull(section(grid, extra).featured)
        assertNull(section(extra).featured)
        assertEquals(clip, section(clip, reservation).featured)
        val original = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(clip)))
        val quote = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)
        assertEquals(RelayType.REPOST, section(clip, quote).type)
        assertNull(section(quote, extra).featured)
    }

    @Test
    fun `long posts scan as a whole at ordinary and reduced scales`() {
        val gallery = ImageGridBlock(List(9) { grid.images.single() })
        withArtwork { image ->
            for ((scale, rows) in listOf(0.32 to 40, 0.5 to 20, 0.5 to 26, 1.0 to 36)) {
                val text = TextBlock(DynamicContent.text("日落以后，桥上的灯亮了。\n".repeat(rows)))
                val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(text, gallery)))
                    .copy(link = "https://example.com/dynamic/12345678901234")
                renderDynamicImage(update, config(image, scale)).use { page ->
                    assertEquals(update.link, page.decodeQrCode(tryHarder = false).text, "scale=$scale")
                }
            }
        }
    }

    @Test
    fun `quoted videos use the same caption with either card style even if the cover fails`() {
        withArtwork { artwork ->
            val config = config(artwork, 0.5).copy(imageResolver = object : DynamicImageResolver {
                override fun image(image: MediaRef) = artwork
                override fun imageOrNull(image: MediaRef) = artwork.takeUnless { image.uri == "missing" }
            })
            fun render(video: MediaCardBlock): ByteArray {
                val original = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(video)))
                val quote = RepostBlock(DynamicReferenceKind.ORIGIN, original.key, embedded = original)
                val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(quote)))
                return renderDynamicImage(update, config).use { it.encodeToData()!!.use { data -> data.bytes } }
            }
            for (cover in listOf(clip.card.cover, null, testMedia("missing", MediaKind.COVER))) {
                val clean = clip.copy(card = clip.card.copy(cover = cover, metrics = emptyList()))
                val expected = render(clean)
                for (style in listOf(MediaCardStyle.SMALL, MediaCardStyle.LARGE)) {
                    val video = clip.copy(style = style, card = clip.card.copy(cover = cover, badge = "投稿视频"))
                    assertContentEquals(expected, render(video))
                }
                assertTrue(!expected.contentEquals(render(clean.copy(card = clean.card.copy(durationSeconds = null)))))
            }
        }
    }

    @Test
    fun `an attached poll gives a text post its own type without overriding the main content`() {
        val text = TextBlock(DynamicContent.text("投票决定吧"))
        val poll = PollBlock(title = "下期想看什么？", status = PollStatus.OPEN, role = DynamicBlockRole.ADDITIONAL)
        fun section(vararg blocks: DynamicBlock) = DynamicPayload(blocks = blocks.toList()).relaySection()
        assertEquals(RelayType.POLL, section(text, poll).type)
        assertEquals(RelayType.PHOTO, section(text, grid, poll).type)
        assertEquals(clip, section(clip, poll).featured)
        assertEquals(RelayType.POLL, section(poll.copy(role = DynamicBlockRole.BODY)).type)
        withArtwork { image ->
            val config = config(image, 0.5)
            fun render(status: PollStatus): ByteArray {
                val payload = DynamicPayload(blocks = listOf(text, poll.copy(status = status)))
                return renderDynamicImage(testDynamicUpdate(payload = payload), config).use { page ->
                    page.encodeToData()!!.use { it.bytes }
                }
            }
            assertTrue(!render(PollStatus.OPEN).contentEquals(render(PollStatus.CLOSED)))
        }
    }

    @Test
    fun `photo and repost codes stay in the header and point to the outer post`() {
        val original = testDynamicUpdate(externalId = "original", payload = DynamicPayload(blocks = listOf(clip)))
        val quote = RepostBlock(DynamicReferenceKind.REPOST, original.key, embedded = original)
        val gallery = ImageGridBlock(List(9) { grid.images.single() })
        withArtwork { image ->
            for (scale in listOf(0.32, 1.0)) {
                val config = config(image, scale)
                for (block in listOf(grid, gallery, quote)) {
                    val update = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(block, reservation)))
                        .copy(link = "https://example.com/dynamic/12345678901234")
                    renderDynamicImage(update, config).use { page ->
                        val code = page.decodeQrCode(tryHarder = false)
                        assertEquals(update.link, code.text)
                        assertTrue(code.resultPoints.all { it.x > page.width * 0.65 && it.y < page.width * 0.3 })
                    }
                }
            }
        }
    }

    @Test
    fun `video and live codes follow the cover even when there is an extra reservation`() {
        val video = testDynamicUpdate(payload = DynamicPayload(blocks = listOf(clip, reservation)))
        val live = video.copy(payload = LivePayload("0613", "夜巡", cover = clip.card.cover, status = LiveStatus.OPEN))
        withArtwork { image ->
            for (scale in listOf(0.32, 1.0)) {
                val config = config(image, scale)
                for (update in listOf(video, live)) {
                    val result = if (update === live) renderLiveImage(update, config) else renderDynamicImage(update, config)
                    result.use { page ->
                        val code = page.decodeQrCode(tryHarder = false)
                        assertEquals(update.link, code.text)
                        assertTrue(code.resultPoints.all { it.x > page.width * 0.65 && it.y > page.width * 0.65 })
                    }
                }
            }
        }
    }

    @Test
    fun `missing or disabled qr reclaims the header and post metrics do not add a footer`() {
        val body = DynamicPayload(blocks = listOf(grid))
        val update = testDynamicUpdate(payload = body)
        withArtwork { image ->
            val config = config(image, 1.0)
            val noCode = config.copy(settings = config.settings.copy(ornament = DrawOrnament.NONE))
            val compact = renderDynamicImage(update, noCode).use { it.height }
            val withCounts = body.copy(metrics = listOf(DynamicMetric("like", display = "99")))
            assertEquals(compact, renderDynamicImage(update.copy(payload = withCounts), noCode).use { it.height })
            assertEquals(compact, renderDynamicImage(update.copy(link = null), config).use { it.height })
            assertTrue(renderDynamicImage(update, config).use { it.height } > compact)
        }
    }

    private fun config(image: Image, scale: Double) = DrawConfig(
        platform = PlatformDescriptor.of("demo", "示例"),
        settings = DrawSettings(layout = "relay", ornament = DrawOrnament.QRCODE, scale = scale),
        imageResolver = DynamicImageResolver { image },
    )

    private fun withArtwork(block: (Image) -> Unit) {
        Surface.makeRasterN32Premul(320, 180).use { surface ->
            surface.canvas.clear(Color.GREEN)
            surface.makeImageSnapshot().use(block)
        }
    }
}
