package top.colter.dynamic.media

import java.io.IOException
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.tools.loggerFor
import top.colter.dynamic.data.KeywordResponseDefinition
import top.colter.dynamic.data.KeywordResponseOverride
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.repository.KEYWORD_MEDIA_HASH
import top.colter.dynamic.repository.KEYWORD_MEDIA_PREFIX
import top.colter.dynamic.repository.KeywordMediaFile
import top.colter.dynamic.repository.KeywordResponseRepository

public class KeywordResponseMediaService(
    private val configProvider: () -> MainDynamicConfig,
    private val root: Path = Path.of("data", "keyword-media").toAbsolutePath().normalize(),
    private val download: (String, Long, Long) -> ByteArray = ::downloadKeywordImage,
) {
    private val writes = Any()
    private val inUse = mutableMapOf<Path, Int>()
    private val pendingDeletion = mutableSetOf<Path>()
    private val activeStaging = mutableSetOf<Path>()
    private val staging = root.resolve("staging")

    internal suspend fun upload(bytes: ByteArray): KeywordMediaFile = withContext(Dispatchers.IO) {
        val file = describeImage(bytes)
        val temporary = stageFile(bytes)
        try {
            currentCoroutineContext().ensureActive()
            mutate {
                install(file, temporary)
                KeywordResponseRepository.registerDraft(file.relativeToLibrary(), System.currentTimeMillis() / 1000 + DRAFT_TTL_SECONDS)
                file
            }
        } finally {
            releaseStage(temporary)
        }
    }

    internal fun saveDefinition(request: KeywordResponseUpdateRequest): KeywordResponseDefinition = mutate {
        val images = request.defaultBatches.flatMap { it.content }.filterIsInstance<MessageContent.Image>()
        checkImageCount(images.size)
        images.forEach { resolveImage(it.image.uri) }
        KeywordResponseRepository.upsert(request)
    }

    internal suspend fun saveOverride(
        definition: KeywordResponseDefinition,
        target: TargetAddress,
        editorId: String,
        batches: List<MessageBatch>,
        isAdmin: Boolean,
        matchedKeyword: String = definition.keyword,
        botMentioned: Boolean = false,
    ): KeywordResponseOverride = withContext(Dispatchers.IO) {
        checkImageCount(batches.sumOf { batch -> batch.content.count { it is MessageContent.Image } })
        val byUrl = mutableMapOf<String, KeywordMediaFile>()
        val staged = linkedMapOf<KeywordMediaFile, Path>()
        val config = configProvider().imageCache
        val timeoutMillis = (config.downloadTimeoutSeconds * 1000).toLong().coerceIn(1, Int.MAX_VALUE.toLong())
        var totalBytes = 0L
        try {
            val saved = batches.map { batch ->
                MessageBatch(batch.content.map contentMap@{ content ->
                    if (content !is MessageContent.Image) return@contentMap content
                    currentCoroutineContext().ensureActive()
                    val uri = content.image.uri
                    val file = byUrl.getOrPut(uri) {
                        val bytes = download(uri, imageMaxBytes(), timeoutMillis)
                        val image = describeImage(bytes)
                        if (image !in staged) {
                            totalBytes += image.sizeBytes
                            require(totalBytes <= KeywordResponseRepository.MEDIA_QUOTA_BYTES) { "引用图片超过关键词图片库容量" }
                            staged[image] = stageFile(bytes)
                        }
                        image
                    }
                    content.copy(image = MediaRef("$KEYWORD_MEDIA_PREFIX${file.sha256}", MediaKind.IMAGE))
                }, batch.format)
            }
            currentCoroutineContext().ensureActive()
            mutate {
                staged.forEach { (file, temporary) -> install(file, temporary) }
                KeywordResponseRepository.putOverride(
                    definition, target, editorId, saved, isAdmin, staged.keys.map { it.relativeToLibrary() }, matchedKeyword, botMentioned,
                )
            }
        } finally {
            staged.values.forEach(::releaseStage)
        }
    }

    internal suspend fun <T> withMaterialized(batches: List<MessageBatch>, send: suspend (List<MessageBatch>) -> T): T {
        val paths = mutableSetOf<Path>()
        val resolved = synchronized(writes) {
            val materialized = batches.map { batch ->
                MessageBatch(batch.content.map { content ->
                    if (content !is MessageContent.Image) content else {
                        val path = resolveImage(content.image.uri)
                        paths.add(path)
                        content.copy(image = content.image.copy(uri = path.toString()))
                    }
                }, batch.format)
            }
            paths.forEach { inUse[it] = (inUse[it] ?: 0) + 1 }
            materialized
        }
        try {
            return send(resolved)
        } finally {
            synchronized(writes) {
                paths.forEach { path ->
                    val remaining = inUse.getValue(path) - 1
                    if (remaining == 0) {
                        inUse.remove(path)
                        if (pendingDeletion.remove(path)) deleteFile(path)
                    } else inUse[path] = remaining
                }
            }
        }
    }

    private fun resolveImage(uri: String): Path = findImage(uri).path

    private fun findImage(uri: String): KeywordMediaFile {
        val hash = uri.removePrefix(KEYWORD_MEDIA_PREFIX)
        require(uri.startsWith(KEYWORD_MEDIA_PREFIX) && KEYWORD_MEDIA_HASH.matches(hash)) { "请先上传关键词图片" }
        val file = KeywordResponseRepository.mediaFile(hash) ?: throw NoSuchElementException("关键词图片已失效，请重新上传")
        val path = root.resolve(file.path).toAbsolutePath().normalize()
        if (path.parent != root.toAbsolutePath().normalize() || !Files.isRegularFile(path, NOFOLLOW_LINKS)) {
            throw NoSuchElementException("关键词图片已失效，请重新上传")
        }
        return file.copy(path = path)
    }

    internal suspend fun readImage(uri: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
        synchronized(writes) {
            val file = findImage(uri)
            require(Files.size(file.path) <= imageMaxBytes()) { "关键词图片超过单张大小限制" }
            Files.readAllBytes(file.path) to file.contentType
        }
    }

    internal fun deleteDefinition(id: Int): Boolean = mutate { KeywordResponseRepository.deleteDefinition(id) }

    internal fun clearOverride(id: Int): Boolean = mutate { KeywordResponseRepository.clearOverride(id) }

    internal fun clearOverride(keyword: String, target: TargetAddress): Boolean? = mutate {
        KeywordResponseRepository.clearOverride(keyword, target)
    }

    internal fun cleanup(nowEpochSeconds: Long = System.currentTimeMillis() / 1000): Int = mutate {
        if (Files.isDirectory(staging, NOFOLLOW_LINKS)) {
            Files.list(staging).use { paths ->
                paths.filter { STAGING_FILE_NAME.matches(it.fileName.toString()) && it !in activeStaging }
                    .forEach(::deleteFile)
            }
        }
        KeywordResponseRepository.cleanup(nowEpochSeconds)
    }

    private fun <T> mutate(action: () -> T): T = synchronized(writes) {
        try {
            action()
        } finally {
            runCatching { deleteUnreferencedFiles() }.onFailure { logger.warn(it) { "清理关键词图片失败" } }
        }
    }

    private fun describeImage(bytes: ByteArray): KeywordMediaFile {
        require(bytes.size.toLong() <= imageMaxBytes()) { "关键词图片超过单张大小限制" }
        val format = runCatching {
            Data.makeFromBytes(bytes).use { data -> Codec.makeFromData(data).use { it.encodedImageFormat } }
        }.getOrNull()
        val subtype = when (format) {
            EncodedImageFormat.PNG -> "png"
            EncodedImageFormat.JPEG -> "jpeg"
            EncodedImageFormat.GIF -> "gif"
            EncodedImageFormat.WEBP -> "webp"
            else -> throw IllegalArgumentException("仅支持 PNG、JPEG、GIF 和 WebP 图片")
        }
        val extension = if (subtype == "jpeg") "jpg" else subtype
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
        return KeywordMediaFile(hash, root.resolve("$hash.$extension"), bytes.size.toLong(), "image/$subtype")
    }

    private fun stageFile(bytes: ByteArray): Path {
        val path = synchronized(writes) {
            Files.createDirectories(staging)
            Files.createTempFile(staging, "image-", ".tmp").also { activeStaging.add(it) }
        }
        try {
            Files.write(path, bytes)
            return path
        } catch (error: Exception) {
            releaseStage(path)
            throw error
        }
    }

    private fun releaseStage(path: Path) = synchronized(writes) {
        activeStaging.remove(path)
        deleteFile(path)
    }

    private fun install(file: KeywordMediaFile, temporary: Path) {
        if (!Files.isRegularFile(file.path, NOFOLLOW_LINKS)) Files.move(temporary, file.path)
    }

    private fun KeywordMediaFile.relativeToLibrary(): KeywordMediaFile = copy(path = path.fileName)

    private fun deleteUnreferencedFiles() {
        if (!Files.isDirectory(root)) return
        val referenced = KeywordResponseRepository.allMediaPaths().mapTo(hashSetOf()) { root.resolve(it).toAbsolutePath().normalize() }
        pendingDeletion.removeAll(referenced)
        Files.list(root).use { paths ->
            paths.filter { Files.isRegularFile(it, NOFOLLOW_LINKS) && KEYWORD_MEDIA_HASH.matches(it.fileName.toString().substringBefore('.')) }
                .map { it.toAbsolutePath().normalize() }
                .filter { it !in referenced }
                .forEach { if (it in inUse) pendingDeletion.add(it) else deleteFile(it) }
        }
    }

    private fun deleteFile(path: Path) {
        runCatching { Files.deleteIfExists(path) }.onFailure { logger.warn { "清理关键词图片文件失败" } }
    }

    private fun checkImageCount(count: Int) {
        require(count <= 20) { "单条关键词内容最多保存 20 张图片" }
    }

    internal fun imageMaxBytes(): Long = configProvider().imageCache.maxImageBytes.coerceAtMost(KeywordResponseRepository.MEDIA_QUOTA_BYTES)

    private companion object {
        private val logger = loggerFor<KeywordResponseMediaService>()
        private const val DRAFT_TTL_SECONDS = 15 * 60L
        private val STAGING_FILE_NAME = Regex("image-[0-9]+\\.tmp")
    }
}

private val keywordImageClient = OkHttpClient.Builder()
    .proxy(Proxy.NO_PROXY)
    .followRedirects(false)
    .followSslRedirects(false)
    // Validate the addresses returned to the actual connection, including after redirects.
    .dns { host ->
        val addresses = Dns.SYSTEM.lookup(host)
        if (addresses.isEmpty() || addresses.any { !it.isPublicKeywordMediaAddress() }) throw UnknownHostException("不可访问的图片地址")
        addresses
    }
    .build()

private fun downloadKeywordImage(uri: String, maxBytes: Long, timeoutMillis: Long): ByteArray {
    var url = uri.toHttpUrlOrNull() ?: throw IllegalArgumentException("引用图片缺少可下载地址")
    try {
        repeat(4) {
            require(url.encodedUsername.isEmpty() && url.encodedPassword.isEmpty() && url.port == if (url.isHttps) 443 else 80) {
                "引用图片地址无效"
            }
            val host = url.host
            if (':' in host || host.all { it in '0'..'9' || it == '.' }) {
                require(InetAddress.getByName(host).isPublicKeywordMediaAddress()) { "不可访问的图片地址" }
            }
            val request = Request.Builder().url(url).header("Accept", "image/*").build()
            val call = keywordImageClient.newCall(request)
            call.timeout().timeout(timeoutMillis, TimeUnit.MILLISECONDS)
            call.execute().use { response ->
                if (response.isRedirect) {
                    url = response.header("Location")?.let(url::resolve) ?: throw IOException()
                } else {
                    if (!response.isSuccessful) throw IOException()
                    val body = response.body
                    val limit = maxBytes.coerceAtMost(Int.MAX_VALUE.toLong() - 1)
                    require(body.contentLength() <= limit) { "关键词图片超过单张大小限制" }
                    val bytes = body.byteStream().readNBytes((limit + 1).toInt())
                    require(bytes.size.toLong() <= limit) { "关键词图片超过单张大小限制" }
                    return bytes
                }
            }
        }
    } catch (_: IOException) {
        throw IllegalArgumentException("无法下载引用图片")
    }
    throw IllegalArgumentException("引用图片重定向次数过多")
}

internal fun InetAddress.isPublicKeywordMediaAddress(): Boolean {
    if (isAnyLocalAddress || isLoopbackAddress || isLinkLocalAddress || isSiteLocalAddress || isMulticastAddress) return false
    val bytes = address.map { it.toInt() and 0xff }
    val (first, second, third, fourth) = bytes
    return when (bytes.size) {
        4 -> first in 1..223 && !(first == 100 && second in 64..127) && !(first == 192 && (second == 0 || second == 88 && third == 99)) &&
            !(first == 198 && (second in 18..19 || second == 51 && third == 100)) && !(first == 203 && second == 0 && third == 113)
        16 -> first in 0x20..0x3f && !(first == 0x20 && second == 1 && (third == 0x0d && fourth == 0xb8 || third == 0 && fourth <= 1)) &&
            !(first == 0x20 && second == 2) && !(first == 0x3f && second == 0xff && third < 0x10)
        else -> false
    }
}
