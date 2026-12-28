package top.colter.dynamic.draw.layout.default

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import top.colter.dynamic.core.data.DynamicBlockRole
import top.colter.dynamic.core.data.DynamicContent
import top.colter.dynamic.core.data.DynamicMediaCard
import top.colter.dynamic.core.data.DynamicMediaCardKind
import top.colter.dynamic.core.data.ImageGridBlock
import top.colter.dynamic.core.data.ImageItem
import top.colter.dynamic.core.data.MediaCardBlock
import top.colter.dynamic.core.data.MediaCardStyle
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.TextBlock

class DefaultDynamicLayoutTest {
    @Test
    fun `inline video joins adjacent photos in order but a standalone submission keeps its caption`() {
        val video = MediaCardBlock(
            DynamicMediaCard(
                kind = DynamicMediaCardKind.VIDEO, sourceKind = "inline.video", title = "正文摘录",
                cover = MediaRef("cover", MediaKind.COVER), durationSeconds = 29, mediaUri = "video.mp4",
            ), MediaCardStyle.LARGE,
        )
        val submission = video.copy(card = video.card.copy(sourceKind = "submission", title = "独立投稿"))
        val photo = ImageGridBlock(listOf(ImageItem(MediaRef("photo", MediaKind.IMAGE), badge = "GIF")))
        val second = video.copy(card = video.card.copy(cover = MediaRef("second", MediaKind.COVER), durationSeconds = null))
        val blocks = orderDynamicBlocksForLayout(listOf(photo, video, photo, second, submission))
        val tiles = assertIs<ImageGridBlock>(blocks.first()).images
        assertEquals(listOf("photo", "cover", "photo", "second"), tiles.map { it.image.uri })
        assertEquals(listOf("GIF", "00:29", "GIF", "视频"), tiles.map { it.badge })
        assertTrue(tiles[1].isVideoTile)
        assertEquals(submission, blocks.last())
        assertEquals(2, blocks.size)
        assertEquals("video.mp4", video.card.mediaUri)
    }

    @Test
    fun `layout should keep additional blocks inside body card and place them at bottom`() {
        val body = TextBlock(DynamicContent.text("body"))
        val additional = additionalCard()

        val blocks = orderDynamicBlocksForLayout(listOf(additional, body))

        assertEquals(listOf(body, additional), blocks)
    }

    @Test
    fun `layout should preserve relative order inside body and additional groups`() {
        val body1 = TextBlock(DynamicContent.text("body1"))
        val body2 = TextBlock(DynamicContent.text("body2"))
        val additional1 = additionalCard("additional1")
        val additional2 = additionalCard("additional2")

        val blocks = orderDynamicBlocksForLayout(listOf(additional1, body1, additional2, body2))

        assertEquals(listOf(body1, body2, additional1, additional2), blocks)
    }

    private fun additionalCard(title: String = "additional"): MediaCardBlock {
        return MediaCardBlock(
            role = DynamicBlockRole.ADDITIONAL,
            style = MediaCardStyle.SMALL,
            card = DynamicMediaCard(
                kind = DynamicMediaCardKind.LINK,
                sourceKind = "bilibili.additional.common",
                title = title,
            ),
        )
    }
}
