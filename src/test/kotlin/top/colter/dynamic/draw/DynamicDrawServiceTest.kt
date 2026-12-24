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
