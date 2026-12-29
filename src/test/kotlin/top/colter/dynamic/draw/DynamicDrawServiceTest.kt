package top.colter.dynamic.draw

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Paths
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Image
import top.colter.dynamic.DrawOutputFormat
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.ImageCacheConfig
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.draw.image.DynamicImageLoader
import top.colter.dynamic.testDynamicUpdate

class DynamicDrawServiceTest {
    @Test
    fun `default render output is png image`() = runTest {
        val renderedRoot = createTempDirectory("dynamic-draw-png")
        val service = drawService(renderedRoot = renderedRoot)

        val media = service.render(testDynamicUpdate(externalId = "png-default"), storedPublisher = null)
        val path = Paths.get(media.uri)
        val bytes = path.readBytes()

        assertEquals(MediaKind.IMAGE, media.kind)
        assertTrue(path.fileName.toString().endsWith(".png"))
        assertTrue(Files.isRegularFile(path))
        assertTrue(bytes.isPng())
        assertImageDimensions(media, bytes)
    }

    @Test
    fun `webp render output remains available when configured`() = runTest {
        val renderedRoot = createTempDirectory("dynamic-draw-webp")
        val service = drawService(
            renderedRoot = renderedRoot,
            outputFormat = DrawOutputFormat.WEBP,
        )

        val media = service.render(testDynamicUpdate(externalId = "webp-configured"), storedPublisher = null)
        val path = Paths.get(media.uri)
        val bytes = path.readBytes()

        assertEquals(MediaKind.IMAGE, media.kind)
        assertTrue(path.fileName.toString().endsWith(".webp"))
        assertTrue(Files.isRegularFile(path))
        assertTrue(bytes.isWebP())
        assertImageDimensions(media, bytes)
    }

    @Test
    fun `different layouts render to distinct files without overwriting each other`() = runTest {
        val renderedRoot = createTempDirectory("dynamic-draw-layouts")
        val sourceRoot = createTempDirectory("dynamic-draw-layouts-source")
        val update = testDynamicUpdate(externalId = "same-dynamic")
        val paths = listOf("default", "starletter", "folio").map { layout ->
            val service = DefaultDynamicDrawService(
                configProvider = {
                    MainDynamicConfig(
                        imageCache = ImageCacheConfig(
                            sourceRoot = sourceRoot.toString(),
                            renderedRoot = renderedRoot.toString(),
                        ),
                        draw = DrawSettings(
                            layout = layout,
                            autoTheme = false,
                            outputFormat = DrawOutputFormat.PNG,
                        ),
                    )
                },
                imageLoader = DynamicImageLoader { },
            )
            Paths.get(service.render(update, storedPublisher = null).uri)
        }

        assertEquals(3, paths.distinct().size)
        assertEquals("same-dynamic.png", paths[0].fileName.toString())
        assertEquals("same-dynamic__starletter.png", paths[1].fileName.toString())
        assertEquals("same-dynamic__folio.png", paths[2].fileName.toString())
        assertTrue(paths.all { Files.isRegularFile(it) })
    }

    @Test
    fun `effective layout resolves in publisher then plugin then global order`() = runTest {
        top.colter.dynamic.initTestDatabase("draw-layout-priority")
        val renderedRoot = createTempDirectory("dynamic-draw-priority")
        val sourceRoot = createTempDirectory("dynamic-draw-priority-source")
        val publisher = top.colter.dynamic.testPublisher(id = 42)
        val biliUpdate = testDynamicUpdate(
            publisher = publisher.toInfo(),
            externalId = "prio-bili",
        )
        val otherUpdate = testDynamicUpdate(
            publisher = top.colter.dynamic.testPublisherInfo(
                key = top.colter.dynamic.testPublisherKey(platformId = "heibox", externalId = "7"),
            ),
            externalId = "prio-heibox",
        )
        var publisherLayout: String? = null
        val service = DefaultDynamicDrawService(
            configProvider = {
                MainDynamicConfig(
                    imageCache = ImageCacheConfig(
                        sourceRoot = sourceRoot.toString(),
                        renderedRoot = renderedRoot.toString(),
                    ),
                    draw = DrawSettings(
                        layout = "default",
                        platformLayouts = mapOf("Bilibili" to "folio"),
                        autoTheme = false,
                        outputFormat = DrawOutputFormat.PNG,
                    ),
                )
            },
            imageLoader = DynamicImageLoader { },
            publisherLayoutResolver = { id -> if (id == publisher.id) publisherLayout else null },
        )

        // 仅命中全局
        val otherPath = Paths.get(service.render(otherUpdate, storedPublisher = null).uri)
        assertEquals("prio-heibox.png", otherPath.fileName.toString())

        // 无发布者覆盖时命中插件层
        val pluginPath = Paths.get(service.render(biliUpdate, storedPublisher = publisher).uri)
        assertEquals("prio-bili__folio.png", pluginPath.fileName.toString())

        // storedPublisher == null 时跳过发布者层，仍命中插件层
        publisherLayout = "starletter"
        val nullPubPath = Paths.get(service.render(biliUpdate, storedPublisher = null).uri)
        assertEquals("prio-bili__folio.png", nullPubPath.fileName.toString())

        // 发布者覆盖优先级最高，压过插件层与全局层
        val pubPath = Paths.get(service.render(biliUpdate, storedPublisher = publisher).uri)
        assertEquals("prio-bili__starletter.png", pubPath.fileName.toString())
    }

    @Test
    fun `link preview renderer follows publisher then plugin then global layout order`() = runTest {
        val renderedRoot = createTempDirectory("dynamic-draw-preview-priority")
        val sourceRoot = createTempDirectory("dynamic-draw-preview-priority-source")
        top.colter.dynamic.initTestDatabase("draw-preview-layout-priority")
        val publisher = top.colter.dynamic.repository.PublisherRepository.upsertInfo(
            top.colter.dynamic.testPublisherInfo(
                key = top.colter.dynamic.testPublisherKey(platformId = "bilibili", externalId = "99"),
            ),
        ).value
        val drawService = DefaultDynamicDrawService(
            configProvider = {
                MainDynamicConfig(
                    imageCache = ImageCacheConfig(
                        sourceRoot = sourceRoot.toString(),
                        renderedRoot = renderedRoot.toString(),
                    ),
                    draw = DrawSettings(
                        layout = "default",
                        platformLayouts = mapOf("bilibili" to "folio"),
                        autoTheme = false,
                        outputFormat = DrawOutputFormat.PNG,
                    ),
                )
            },
            imageLoader = DynamicImageLoader { },
        )
        val renderer = DefaultLinkPreviewRenderer(
            configProvider = {
                MainDynamicConfig(
                    imageCache = ImageCacheConfig(
                        sourceRoot = sourceRoot.toString(),
                        renderedRoot = renderedRoot.toString(),
                    ),
                    draw = DrawSettings(
                        layout = "default",
                        platformLayouts = mapOf("bilibili" to "folio"),
                        autoTheme = false,
                        outputFormat = DrawOutputFormat.PNG,
                    ),
                )
            },
            drawService = drawService,
        )
        val preview = top.colter.dynamic.core.link.LinkPreview(
            platformId = top.colter.dynamic.core.data.PlatformId.of("bilibili"),
            kind = top.colter.dynamic.core.link.LinkKinds.VIDEO,
            id = "BV1prio",
            url = "https://www.bilibili.com/video/BV1prio",
            title = "优先级测试",
            publisher = publisher.toInfo(),
        )

        val pluginRendered = Paths.get(renderer.render(preview).uri)
        assertTrue(pluginRendered.fileName.toString().endsWith("__folio.png"))

        top.colter.dynamic.repository.PublisherDrawLayoutRepository.upsert(publisher.id, "starletter")
        val publisherRendered = Paths.get(renderer.render(preview).uri)
        assertTrue(publisherRendered.fileName.toString().endsWith("__starletter.png"))
    }

    private fun assertImageDimensions(media: MediaRef, bytes: ByteArray) {
        Image.makeFromEncoded(bytes).use { image ->
            assertEquals(image.width, media.width)
            assertEquals(image.height, media.height)
        }
    }

    private fun drawService(
        renderedRoot: java.nio.file.Path,
        outputFormat: DrawOutputFormat = DrawOutputFormat.PNG,
    ): DefaultDynamicDrawService {
        val sourceRoot = createTempDirectory("dynamic-draw-source")
        return DefaultDynamicDrawService(
            configProvider = {
                MainDynamicConfig(
                    imageCache = ImageCacheConfig(
                        sourceRoot = sourceRoot.toString(),
                        renderedRoot = renderedRoot.toString(),
                    ),
                    draw = DrawSettings(
                        autoTheme = false,
                        outputFormat = outputFormat,
                    ),
                )
            },
            imageLoader = DynamicImageLoader { },
        )
    }

    private fun ByteArray.isWebP(): Boolean {
        return size >= 12 &&
            String(copyOfRange(0, 4), StandardCharsets.US_ASCII) == "RIFF" &&
            String(copyOfRange(8, 12), StandardCharsets.US_ASCII) == "WEBP"
    }

    private fun ByteArray.isPng(): Boolean {
        return size >= 4 &&
            this[0] == 0x89.toByte() &&
            String(copyOfRange(1, 4), StandardCharsets.US_ASCII) == "PNG"
    }
}
