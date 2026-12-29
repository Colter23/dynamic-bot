package top.colter.dynamic.draw

import java.nio.file.Files
import java.nio.file.Paths
import org.jetbrains.skia.EncodedImageFormat
import top.colter.dynamic.DrawOutputFormat
import top.colter.dynamic.DrawSettings
import top.colter.dynamic.MainDynamicConfig
import top.colter.dynamic.core.data.DynamicPayload
import top.colter.dynamic.core.data.LivePayload
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.PlatformDescriptor
import top.colter.dynamic.core.data.Publisher
import top.colter.dynamic.core.data.SourceUpdate
import top.colter.dynamic.draw.image.CachedDynamicImageLoader
import top.colter.dynamic.draw.image.DynamicImageLoader
import top.colter.dynamic.draw.resource.EmptyPlatformDrawAssetResolver
import top.colter.dynamic.draw.resource.PlatformDrawAssetResolver
import top.colter.dynamic.repository.PublisherDrawLayoutRepository

public fun interface DynamicDrawService {
    public suspend fun render(update: SourceUpdate, storedPublisher: Publisher?): MediaRef

    public fun withConfig(config: MainDynamicConfig): DynamicDrawService = this

    /** 测试台已经解析过本次预览的布局，渲染时直接使用这份快照。 */
    public fun withFixedLayout(layout: ResolvedDrawLayout): DynamicDrawService = this
}

public class DefaultDynamicDrawService(
    private val configProvider: () -> MainDynamicConfig,
    imageLoader: DynamicImageLoader? = null,
    private val assetResolver: PlatformDrawAssetResolver = EmptyPlatformDrawAssetResolver,
    private val themeService: PublisherDrawThemeService = PublisherDrawThemeService(),
    private val publisherLayoutResolver: (Int) -> String? = { publisherId ->
        PublisherDrawLayoutRepository.findByPublisherId(publisherId)?.layout
    },
) : DynamicDrawService {
    private val runtimeImageLoader: DynamicImageLoader by lazy {
        imageLoader ?: CachedDynamicImageLoader(configProvider().imageCache)
    }

    override fun withConfig(config: MainDynamicConfig): DynamicDrawService = DefaultDynamicDrawService(
        configProvider = { config },
        imageLoader = runtimeImageLoader,
        assetResolver = assetResolver,
        themeService = themeService,
        publisherLayoutResolver = publisherLayoutResolver,
    )

    override suspend fun render(update: SourceUpdate, storedPublisher: Publisher?): MediaRef {
        val config = configProvider()
        val layout = config.draw.resolveDrawLayout(update.platformId.value, storedPublisher?.id?.let(publisherLayoutResolver))
        return renderResolved(update, storedPublisher, config, layout.layout)
    }

    override fun withFixedLayout(layout: ResolvedDrawLayout): DynamicDrawService = DynamicDrawService { update, publisher ->
        renderResolved(update, publisher, configProvider(), layout.layout)
    }

    private suspend fun renderResolved(
        update: SourceUpdate,
        storedPublisher: Publisher?,
        config: MainDynamicConfig,
        layout: String,
    ): MediaRef {
        runtimeImageLoader.load(update)
        val theme = themeService.resolveTheme(
            update = update,
            storedPublisher = storedPublisher,
            settings = config.draw,
        )
        val effectiveDrawSettings = if (layout == config.draw.layout) config.draw else config.draw.copy(layout = layout)
        return renderToFile(
            update = update,
            config = config,
            drawSettings = effectiveDrawSettings,
            theme = theme,
        )
    }

    private fun renderToFile(
        update: SourceUpdate,
        config: MainDynamicConfig,
        drawSettings: DrawSettings,
        theme: DrawTheme,
    ): MediaRef {
        val outputDir = Paths.get(config.imageCache.renderedRoot)
            .resolve(update.platformId.value)
            .resolve(update.publisher.externalId.ifBlank { "unknown" })
        Files.createDirectories(outputDir)

        val output = drawSettings.outputFormat.toRenderedImageOutput()
        val layoutSuffix = drawSettings.layout
            .trim()
            .takeIf { it.isNotBlank() && it != "default" }
            ?.let { "__${safeFileName(it)}" }
            .orEmpty()
        val outputPath = outputDir
            .resolve(safeFileName(update.key.externalId) + layoutSuffix + ".${output.extension}")
            .toAbsolutePath()
            .normalize()
        return renderImage(
            update = update,
            config = DrawConfig(
                platform = PlatformDescriptor(
                    id = update.platformId,
                    displayName = update.platformId.value,
                ),
                settings = drawSettings,
                theme = theme,
                assetResolver = assetResolver,
            ),
        ).use { image ->
            val data = image.encodeToData(output.format, output.quality) ?: error("动态图片编码失败")
            data.use { Files.write(outputPath, it.bytes) }
            MediaRef(uri = outputPath.toString(), kind = MediaKind.IMAGE, width = image.width, height = image.height)
        }
    }

    private fun renderImage(update: SourceUpdate, config: DrawConfig): org.jetbrains.skia.Image {
        return when (update.payload) {
            is DynamicPayload -> renderDynamicImage(update, config)
            is LivePayload -> renderLiveImage(update, config)
        }
    }

    private fun safeFileName(value: String): String {
        return value.replace(Regex("[^a-zA-Z0-9._-]+"), "_").trim('_').ifBlank { "dynamic" }
    }

    private fun DrawOutputFormat.toRenderedImageOutput(): RenderedImageOutput {
        return when (this) {
            DrawOutputFormat.WEBP -> RenderedImageOutput(
                format = EncodedImageFormat.WEBP,
                quality = WEBP_QUALITY,
                extension = "webp",
            )
            DrawOutputFormat.PNG -> RenderedImageOutput(
                format = EncodedImageFormat.PNG,
                quality = PNG_QUALITY,
                extension = "png",
            )
        }
    }

    private data class RenderedImageOutput(
        val format: EncodedImageFormat,
        val quality: Int,
        val extension: String,
    )

    private companion object {
        private const val WEBP_QUALITY: Int = 90
        private const val PNG_QUALITY: Int = 100
    }
}
