package top.colter.dynamic.media

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.data.KeywordMemoryPolicy
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.initTestDatabase
import top.colter.dynamic.repository.KeywordResponseRepository
import top.colter.dynamic.testTargetAddress

class KeywordResponseMediaServiceTest {
    @Test
    fun keywordDownloadsRequirePublicNetworkAddresses() {
        val blocked = listOf(
            "0.0.0.0", "10.2.3.4", "100.64.0.1", "127.0.0.1", "169.254.169.254",
            "172.16.1.1", "192.168.1.1", "198.18.0.1", "224.0.0.1", "::1",
            "::ffff:127.0.0.1", "fc00::1", "fe80::1", "2001:db8::1", "2002:7f00:1::1",
        )
        for (address in blocked) {
            assertFalse(InetAddress.getByName(address).isPublicKeywordMediaAddress(), address)
        }
        assertTrue(InetAddress.getByName("1.1.1.1").isPublicKeywordMediaAddress())
        assertTrue(InetAddress.getByName("2606:4700:4700::1111").isPublicKeywordMediaAddress())
    }

    @Test
    fun dailyCleanupCollectsLeftoverStagedImages() {
        initTestDatabase("keyword-staging-cleanup")
        val root = createTempDirectory("keyword-media-root")
        val staging = Files.createDirectory(root.resolve("staging"))
        val interrupted = Files.createTempFile(staging, "image-", ".tmp")
        val unrelated = Files.createFile(staging.resolve("unrelated.txt"))

        KeywordResponseMediaService({ MainDynamicConfig() }, root).cleanup()

        assertFalse(Files.exists(interrupted))
        assertTrue(Files.exists(unrelated))
    }

    @Test
    fun rememberedImagesKeepTheirOrderAndRemainReadableDuringSend() = runBlocking {
        initTestDatabase("keyword-memory-images")
        val root = createTempDirectory("keyword-memory-images")
        val target = testTargetAddress("qq")
        val first = "https://example.test/first.png" to png(0xff8800)
        val second = "https://example.test/second.png" to png(0x3388ff)
        val images = mapOf(first, second)
        val downloads = mutableListOf<String>()
        val media = KeywordResponseMediaService({ MainDynamicConfig() }, root) { uri, _, _ ->
            downloads += uri
            images.getValue(uri)
        }
        val definition = media.saveDefinition(KeywordResponseUpdateRequest(keyword = "schedule", memory = KeywordMemoryPolicy()))
        val sources = listOf(first.first, second.first, first.first)
        val batch = MessageBatch(listOf(MessageContent.Text("weekly schedule")) + sources.map { uri ->
            MessageContent.Image("", MediaRef(uri, MediaKind.IMAGE))
        })

        val saved = media.saveOverride(definition, target, "admin", listOf(batch), isAdmin = true)

        assertEquals(listOf(first.first, second.first), downloads)
        val reply = assertNotNull(KeywordResponseRepository.findMatch("schedule", target)?.batches)
        assertEquals(saved.batches, reply)
        assertEquals(first.second.size.toLong() + second.second.size, KeywordResponseRepository.mediaBytesUsed())
        val paths = media.withMaterialized(reply) { materialized ->
            val content = materialized.single().content
            assertEquals("weekly schedule", assertIs<MessageContent.Text>(content.first()).fallbackText)
            val files = content.drop(1).map { Path.of(assertIs<MessageContent.Image>(it).image.uri) }
            assertTrue(media.clearOverride(saved.id))
            files.zip(sources).forEach { (path, source) -> assertContentEquals(images.getValue(source), Files.readAllBytes(path)) }
            files
        }
        assertTrue(paths.none { Files.exists(it) })
        assertEquals(0L, KeywordResponseRepository.mediaBytesUsed())
    }

    private fun png(rgb: Int): ByteArray {
        val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)
        image.setRGB(0, 0, rgb)
        return ByteArrayOutputStream().use { output ->
            check(ImageIO.write(image, "png", output))
            output.toByteArray()
        }
    }
}
