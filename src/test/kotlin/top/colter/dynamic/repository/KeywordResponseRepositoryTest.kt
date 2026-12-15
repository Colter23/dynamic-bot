package top.colter.dynamic.repository

import java.time.Instant
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.data.MediaKind
import top.colter.dynamic.core.data.MediaRef
import top.colter.dynamic.core.data.TargetKind
import top.colter.dynamic.data.KeywordMemoryExpiry
import top.colter.dynamic.data.KeywordMemoryPolicy
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.data.expiresAt
import top.colter.dynamic.initTestDatabase
import top.colter.dynamic.testTargetAddress

class KeywordResponseRepositoryTest {
    @Test
    fun exactMatchRespectsTargetAndChatType() {
        initTestDatabase("keyword-response-scope")
        val group = testTargetAddress("qq", TargetKind.GROUP, "g1")
        val otherGroup = testTargetAddress("qq", TargetKind.GROUP, "g2")
        val user = testTargetAddress("qq", TargetKind.USER, "u1")
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "Live  Schedule", defaultBatches = text("group"), platformId = "qq", targetKind = TargetKind.GROUP, targetId = "g1"))
        assertEquals(text("group"), KeywordResponseRepository.findMatch(" LIVE  schedule ", group)?.batches)
        assertNull(KeywordResponseRepository.findMatch("Live Schedule", group))
        assertNull(KeywordResponseRepository.findMatch("Live  Schedule!", group))
        assertNull(KeywordResponseRepository.findMatch("Live  Schedule", otherGroup))
        assertNull(KeywordResponseRepository.findMatch("Live  Schedule", user))
    }

    @Test
    fun expiredMemoryFallsBackToPermanentDefault() {
        initTestDatabase("keyword-response-expiry")
        val target = testTargetAddress("qq", TargetKind.GROUP, "g1")
        val request = KeywordResponseUpdateRequest(
            keyword = "schedule", platformId = "qq", targetKind = TargetKind.GROUP, targetId = "g1",
            defaultBatches = text("default"), memory = KeywordMemoryPolicy(KeywordMemoryExpiry.AfterSave(100), expiredText = "过期了"),
        )
        val definition = KeywordResponseRepository.upsert(request)
        val override = KeywordResponseRepository.putOverride(definition, target, "admin", text("override"), isAdmin = true)
        assertEquals(100L, override.expiresAtEpochSeconds - override.updatedAtEpochSeconds)
        assertEquals(text("override"), KeywordResponseRepository.findMatch("schedule", target, override.expiresAtEpochSeconds - 1)?.batches)
        val fallback = assertNotNull(KeywordResponseRepository.findMatch("schedule", target, override.expiresAtEpochSeconds))
        assertEquals(text("default"), fallback.batches)
        assertTrue(fallback.expired)
        val edited = KeywordResponseRepository.upsert(request.copy(id = definition.id, memory = KeywordMemoryPolicy(KeywordMemoryExpiry.AfterSave(1000))))
        assertEquals(override.expiresAtEpochSeconds, KeywordResponseRepository.findAll().second.single().override.expiresAtEpochSeconds)
        assertEquals(text("default"), KeywordResponseRepository.findMatch("schedule", target, override.expiresAtEpochSeconds + 10_000_000)?.batches)
        val replaced = KeywordResponseRepository.putOverride(edited, target, "admin", text("updated"), isAdmin = true)
        assertEquals(1000L, replaced.expiresAtEpochSeconds - replaced.updatedAtEpochSeconds)
    }

    @Test
    fun weeklyExpiryUsesConfiguredZoneAndAlwaysChoosesAFutureOccurrence() {
        val expiry = KeywordMemoryExpiry.Weekly(dayOfWeek = 1, time = "00:00", zoneId = "Asia/Shanghai")
        val monday = Instant.parse("2026-12-13T16:00:00Z").epochSecond
        assertEquals(monday, expiry.expiresAt(Instant.parse("2026-12-10T12:00:00Z").epochSecond))
        assertEquals(monday, expiry.expiresAt(monday - 1))
        assertEquals(monday + 7 * 86400, expiry.expiresAt(monday))
        val spring = KeywordMemoryExpiry.Weekly(dayOfWeek = 7, time = "08:00", zoneId = "America/New_York")
        assertEquals(Instant.parse("2026-03-08T12:00:00Z").epochSecond, spring.expiresAt(Instant.parse("2026-03-07T12:00:00Z").epochSecond))
    }

    @Test
    fun cleanupKeepsPendingMediaUntilUploadExpires() {
        initTestDatabase("keyword-response-pending-media")
        val now = System.currentTimeMillis() / 1000
        val file = java.nio.file.Path.of("draft.png")
        val media = KeywordMediaFile("a".repeat(64), file, 10, "image/png")
        KeywordResponseRepository.registerDraft(media, now + 100)
        KeywordResponseRepository.cleanup(now)
        assertEquals(file, KeywordResponseRepository.mediaFile(media.sha256)?.path)
        KeywordResponseRepository.cleanup(now + 101)
        assertNull(KeywordResponseRepository.mediaFile(media.sha256))
    }

    @Test
    fun keywordWithOnlyAnOverrideUsesThePromptAfterCleanup() {
        initTestDatabase("keyword-override-only")
        val target = testTargetAddress("qq")
        assertNull(KeywordResponseRepository.findMatch("schedule", target))
        val definition = KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(keyword = "schedule", memory = KeywordMemoryPolicy(expiredText = "直播表已失效")),
        )
        assertFalse(assertNotNull(KeywordResponseRepository.findMatch("schedule", target)).expired)
        val override = KeywordResponseRepository.putOverride(definition, target, "admin", text("schedule"), isAdmin = true)
        assertEquals(text("schedule"), KeywordResponseRepository.findMatch("schedule", target)?.batches)

        assertEquals(1, KeywordResponseRepository.cleanup(override.expiresAtEpochSeconds))
        val match = assertNotNull(KeywordResponseRepository.findMatch("schedule", target, override.expiresAtEpochSeconds))
        assertNull(match.batches)
        assertTrue(match.expired)
        assertEquals("直播表已失效", match.definition.memory?.expiredText)
        assertFalse(assertNotNull(KeywordResponseRepository.findMatch("schedule", target.copy(externalId = "never-saved"))).expired)
        assertEquals(0, KeywordResponseRepository.cleanup(override.expiresAtEpochSeconds))
        val expired = KeywordResponseRepository.findAll().second.single()
        assertTrue(expired.expired)
        assertTrue(expired.override.batches.isEmpty())
        assertEquals(true, KeywordResponseRepository.clearOverride("schedule", target))
        assertFalse(assertNotNull(KeywordResponseRepository.findMatch("schedule", target, override.expiresAtEpochSeconds)).expired)
        assertTrue(KeywordResponseRepository.deleteDefinition(definition.id))
        assertNull(KeywordResponseRepository.findMatch("schedule", target))
    }

    @Test
    fun expiredSpecificRuleKeepsItsOwnExpiredPrompt() {
        initTestDatabase("keyword-response-expired-scope-fallback")
        val target = testTargetAddress("qq", TargetKind.GROUP, "g-specific")
        KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(keyword = "schedule", defaultBatches = text("global")),
        )
        val definition = KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(
                keyword = "schedule",
                platformId = "qq",
                targetKind = TargetKind.GROUP,
                targetId = "g-specific",
                memory = KeywordMemoryPolicy(expiredText = "本群活动已结束"),
            ),
        )
        val saved = KeywordResponseRepository.putOverride(definition, target, "admin", text("specific"), isAdmin = true)

        val match = KeywordResponseRepository.findMatch("schedule", target, nowEpochSeconds = saved.expiresAtEpochSeconds)

        assertTrue(match?.expired == true)
        assertEquals("本群活动已结束", match.definition.memory?.expiredText)
    }

    @Test
    fun specificRuleAndItsOverrideStayIsolated() {
        initTestDatabase("keyword-response-override-scope-fallback")
        val target = testTargetAddress("qq", TargetKind.GROUP, "g-specific")
        val global = KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(keyword = "schedule", defaultBatches = text("global-default"), memory = KeywordMemoryPolicy()),
        )
        val specific = KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(
                keyword = "schedule",
                platformId = "qq",
                targetKind = TargetKind.GROUP,
                targetId = "g-specific",
                defaultBatches = text("specific-default"),
                memory = KeywordMemoryPolicy(KeywordMemoryExpiry.AfterSave(100)),
            ),
        )
        val anotherTarget = target.copy(externalId = "g-other")
        KeywordResponseRepository.putOverride(global, anotherTarget, "global-admin", text("global-override"), isAdmin = true)
        val override = KeywordResponseRepository.putOverride(specific, target, "specific-admin", text("specific-override"), isAdmin = true)

        assertEquals(text("global-override"), KeywordResponseRepository.findMatch("schedule", anotherTarget)?.batches)
        assertEquals(text("specific-default"), KeywordResponseRepository.findMatch("schedule", target, override.expiresAtEpochSeconds)?.batches)
        assertEquals(true, KeywordResponseRepository.clearOverride("schedule", target))
        assertEquals(text("specific-default"), KeywordResponseRepository.findMatch("schedule", target)?.batches)
        assertEquals(text("global-override"), KeywordResponseRepository.findMatch("schedule", anotherTarget)?.batches)
    }

    @Test
    fun definitionUpdateCannotOverwriteDifferentScopeId() {
        initTestDatabase("keyword-response-scope-id-guard")
        val original = KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(keyword = "alpha", platformId = "qq", targetKind = TargetKind.GROUP, targetId = "g1", defaultBatches = text("original"), memory = KeywordMemoryPolicy()),
        )
        val other = KeywordResponseRepository.upsert(
            KeywordResponseUpdateRequest(keyword = "beta", platformId = "qq", targetKind = TargetKind.GROUP, targetId = "g2", defaultBatches = text("other")),
        )
        assertFailsWith<IllegalArgumentException> {
            KeywordResponseRepository.upsert(
                KeywordResponseUpdateRequest(id = original.id, keyword = "beta", platformId = "qq", targetKind = TargetKind.GROUP, targetId = "g2", defaultBatches = text("overwrite")),
            )
        }

        assertEquals("alpha", KeywordResponseRepository.findDefinition(original.id)?.keyword)
        assertEquals("beta", KeywordResponseRepository.findDefinition(other.id)?.keyword)
    }

    @Test
    fun changingRuleScopeSuspendsMemoryWithoutRemovingItsImagesOrChangingItsExpiry() {
        initTestDatabase("keyword-response-scope-suspension")
        val request = KeywordResponseUpdateRequest(keyword = "schedule", defaultBatches = text("default"), memory = KeywordMemoryPolicy())
        val definition = KeywordResponseRepository.upsert(request)
        val inScope = testTargetAddress("qq", TargetKind.GROUP, "g1")
        val outOfScope = inScope.copy(externalId = "g2")
        val file = KeywordMediaFile("a".repeat(64), Path.of("schedule.png"), 100, "image/png")
        val image = listOf(MessageBatch(listOf(MessageContent.Image("", MediaRef("$KEYWORD_MEDIA_PREFIX${file.sha256}", MediaKind.IMAGE)))))
        KeywordResponseRepository.putOverride(definition, inScope, "admin", text("kept"), isAdmin = true)
        val original = KeywordResponseRepository.putOverride(definition, outOfScope, "admin", image, isAdmin = true, media = listOf(file))
        val originalRule = request.copy(id = definition.id)
        val restricted = originalRule.copy(platformId = "qq", targetKind = TargetKind.GROUP, targetId = "g1")

        KeywordResponseRepository.upsert(restricted)
        val (rules, memories) = KeywordResponseRepository.findAll()
        assertEquals(1, rules.single().overrideCount)
        val suspended = memories.single { it.override.id == original.id }
        assertTrue(suspended.suspended)
        assertFalse(suspended.expired)
        assertEquals(original, suspended.override)
        assertEquals(file, KeywordResponseRepository.mediaFile(file.sha256))
        assertNull(KeywordResponseRepository.findMatch("schedule", outOfScope))
        assertEquals(text("kept"), KeywordResponseRepository.findMatch("schedule", inScope)?.batches)

        KeywordResponseRepository.upsert(originalRule)
        assertFalse(KeywordResponseRepository.findAll().second.single { it.override.id == original.id }.suspended)
        assertEquals(image, KeywordResponseRepository.findMatch("schedule", outOfScope, original.expiresAtEpochSeconds - 1)?.batches)

        KeywordResponseRepository.upsert(restricted)
        KeywordResponseRepository.cleanup(original.expiresAtEpochSeconds)
        assertNull(KeywordResponseRepository.mediaFile(file.sha256))
        KeywordResponseRepository.upsert(originalRule)
        assertEquals(
            text("default"),
            KeywordResponseRepository.findMatch("schedule", outOfScope, original.expiresAtEpochSeconds)?.batches,
        )
    }

    @Test
    fun quotaCountsDistinctSharedImagesAndKeepsDraftsOnRejectedOverride() {
        initTestDatabase("keyword-response-quota")
        val quota = KeywordResponseRepository.MEDIA_QUOTA_BYTES
        val now = System.currentTimeMillis() / 1000
        val shared = KeywordMediaFile("a".repeat(64), java.nio.file.Path.of("shared.png"), quota - 100, "image/png")
        KeywordResponseRepository.registerDraft(shared, now + 100)
        fun image(file: KeywordMediaFile) = listOf(MessageBatch(listOf(MessageContent.Image("", top.colter.dynamic.core.data.MediaRef("$KEYWORD_MEDIA_PREFIX${file.sha256}", top.colter.dynamic.core.data.MediaKind.IMAGE)))))
        val first = KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "alpha", defaultBatches = image(shared), memory = KeywordMemoryPolicy()))
        KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "beta", defaultBatches = image(shared)))
        val draft = KeywordMediaFile("b".repeat(64), java.nio.file.Path.of("draft.png"), 100, "image/png")
        KeywordResponseRepository.registerDraft(draft, now + 100)
        val target = testTargetAddress("qq")
        KeywordResponseRepository.putOverride(first, target, "admin", text("keep me"), isAdmin = true)
        val extra = KeywordMediaFile("c".repeat(64), java.nio.file.Path.of("new.png"), 1, "image/png")
        assertFailsWith<IllegalArgumentException> {
            KeywordResponseRepository.putOverride(first, target, "admin", image(extra), isAdmin = true, media = listOf(extra))
        }
        assertEquals(quota, KeywordResponseRepository.mediaBytesUsed())
        assertEquals(text("keep me"), KeywordResponseRepository.findMatch("alpha", target)?.batches)
        assertEquals(image(shared), KeywordResponseRepository.findMatch("beta", target)?.batches)
        assertEquals(draft, KeywordResponseRepository.mediaFile(draft.sha256))
        assertNull(KeywordResponseRepository.mediaFile(extra.sha256))
    }

    @Test
    fun aliasesShareTheRuleAreUniqueWithinScopeAndAreReindexedOnEdit() {
        initTestDatabase("keyword-alias-index")
        val channel = testTargetAddress("example", TargetKind.CHANNEL, "c1")
        val global = KeywordResponseUpdateRequest(keyword = "Live", aliases = listOf(" On Air ", "上播"), defaultBatches = text("global"))
        val definition = KeywordResponseRepository.upsert(global)
        assertEquals(definition.id, KeywordResponseRepository.findMatch("ON AIR", channel)?.definition?.id)
        assertNull(KeywordResponseRepository.findMatch("on air!", channel))
        assertFailsWith<IllegalArgumentException> { KeywordResponseRepository.upsert(global.copy(keyword = "上播", aliases = emptyList())) }
        assertFailsWith<IllegalArgumentException> { KeywordResponseRepository.upsert(global.copy(keyword = "other", aliases = listOf("on air"))) }
        assertFailsWith<IllegalArgumentException> { KeywordResponseRepository.upsert(global.copy(id = definition.id, aliases = listOf("LIVE"))) }
        KeywordResponseRepository.upsert(global.copy(keyword = "local", platformId = "example", targetKind = TargetKind.CHANNEL, requireBotMention = true))
        assertNull(KeywordResponseRepository.findMatch("上播", channel))
        assertEquals("local", KeywordResponseRepository.findMatch("上播", channel, botMentioned = true)?.definition?.keyword)
        assertEquals(definition.id, KeywordResponseRepository.findMatch("上播", channel.copy(kind = TargetKind.THREAD))?.definition?.id)
        KeywordResponseRepository.upsert(global.copy(id = definition.id, aliases = listOf("new alias")))
        assertNull(KeywordResponseRepository.findMatch("上播", channel.copy(kind = TargetKind.THREAD)))
        assertEquals(definition.id, KeywordResponseRepository.findMatch("new alias", channel)?.definition?.id)
        KeywordResponseRepository.deleteDefinition(definition.id)
        assertNull(KeywordResponseRepository.findMatch("new alias", channel))
    }

    @Test
    fun staticAndPrivateTargetsCannotBeRemembered() {
        initTestDatabase("keyword-memory-scope")
        val channel = testTargetAddress("example", TargetKind.CHANNEL, "c1")
        assertFailsWith<IllegalArgumentException> { KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(keyword = "empty")) }
        val request = KeywordResponseUpdateRequest(keyword = "plan", defaultBatches = text("default"))
        val static = KeywordResponseRepository.upsert(request)
        assertFailsWith<IllegalArgumentException> { KeywordResponseRepository.putOverride(static, channel, "admin", text("memory"), true) }
        val dynamic = KeywordResponseRepository.upsert(request.copy(id = static.id, memory = KeywordMemoryPolicy()))
        assertFailsWith<IllegalArgumentException> {
            KeywordResponseRepository.putOverride(dynamic, channel.copy(kind = TargetKind.USER), "admin", text("memory"), true)
        }
        KeywordResponseRepository.putOverride(dynamic, channel.copy(scopeId = "guild-a"), "admin", text("memory"), true)
        assertEquals(text("memory"), KeywordResponseRepository.findMatch("plan", channel.copy(scopeId = "guild-a", accountId = "other-bot"))?.batches)
        assertEquals(text("default"), KeywordResponseRepository.findMatch("plan", channel.copy(scopeId = "guild-b"))?.batches)
        KeywordResponseRepository.upsert(request.copy(id = static.id))
        assertEquals(text("default"), KeywordResponseRepository.findMatch("plan", channel.copy(scopeId = "guild-a"))?.batches)
        assertTrue(KeywordResponseRepository.findAll().second.single().suspended)
        KeywordResponseRepository.upsert(request.copy(id = static.id, memory = KeywordMemoryPolicy()))
        assertEquals(text("memory"), KeywordResponseRepository.findMatch("plan", channel.copy(scopeId = "guild-a"))?.batches)
    }

    private fun text(value: String) = listOf(MessageBatch(listOf(MessageContent.Text(value))))
}
