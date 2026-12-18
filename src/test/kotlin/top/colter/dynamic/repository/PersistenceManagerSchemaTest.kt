package top.colter.dynamic.repository

import java.sql.DriverManager
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import top.colter.dynamic.core.data.DeliveryStatus
import top.colter.dynamic.core.data.Message
import top.colter.dynamic.core.data.MessageBatch
import top.colter.dynamic.core.data.MessageContent
import top.colter.dynamic.core.plugin.MessageSendResult
import top.colter.dynamic.data.KeywordMemoryExpiry
import top.colter.dynamic.data.KeywordMemoryPolicy
import top.colter.dynamic.data.KeywordResponseUpdateRequest
import top.colter.dynamic.testTargetAddress

class PersistenceManagerSchemaTest {
    @Test
    fun initMigratesLegacyKeywordRulesWithoutChangingSavedMemoryExpiry() {
        val dbPath = createTempDirectory("keyword-rule-migration").resolve("test.db").toString()
        val target = testTargetAddress("test-platform")
        val defaultReply = listOf(MessageBatch(listOf(MessageContent.Text("default"))))
        val savedReply = listOf(MessageBatch(listOf(MessageContent.Text("saved"))))
        PersistenceManager.init(dbPath)
        val rule = KeywordResponseRepository.upsert(KeywordResponseUpdateRequest(
            keyword = "plan", defaultBatches = defaultReply, memory = KeywordMemoryPolicy(),
        ))
        val saved = KeywordResponseRepository.putOverride(rule, target, "admin", savedReply, isAdmin = true)

        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { sql ->
                sql.executeUpdate("ALTER TABLE keyword_response DROP COLUMN memory_json")
                sql.executeUpdate("ALTER TABLE keyword_response DROP COLUMN aliases_json")
                sql.executeUpdate("ALTER TABLE keyword_response DROP COLUMN require_bot_mention")
                sql.executeUpdate("ALTER TABLE keyword_response ADD COLUMN override_ttl_seconds INTEGER NOT NULL DEFAULT 3600")
                sql.executeUpdate("ALTER TABLE keyword_response ADD COLUMN allow_all_members_update BOOLEAN NOT NULL DEFAULT 1")
                sql.executeUpdate("ALTER TABLE keyword_response ADD COLUMN expired_text TEXT NOT NULL DEFAULT '已过期'")
                sql.executeUpdate("ALTER TABLE keyword_response ADD COLUMN expiry_mode VARCHAR(20) NOT NULL DEFAULT 'FIXED_TIME'")
                sql.executeUpdate("ALTER TABLE keyword_response ADD COLUMN default_expires_at_epoch_seconds INTEGER DEFAULT 1")
                sql.executeUpdate("DELETE FROM schema_migration WHERE id = 'keyword-response-memory-policy'")
            }
        }
        PersistenceManager.init(createTempDirectory("keyword-rule-switch").resolve("test.db").toString())
        KeywordResponseRepository.warmKeywordIndex()
        PersistenceManager.init(dbPath)

        val migrated = assertNotNull(KeywordResponseRepository.findDefinition(rule.id))
        assertEquals(KeywordMemoryPolicy(KeywordMemoryExpiry.AfterSave(3600), true, "已过期"), migrated.memory)
        assertEquals(emptyList(), migrated.aliases)
        assertFalse(migrated.requireBotMention)
        assertEquals(saved, KeywordResponseRepository.findAll().second.single().override)
        assertEquals(savedReply, KeywordResponseRepository.findMatch("plan", target, saved.expiresAtEpochSeconds - 1)?.batches)
        assertEquals(defaultReply, KeywordResponseRepository.findMatch("plan", target, saved.expiresAtEpochSeconds)?.batches)
    }

    @Test
    fun initAddsPlatformReferenceToLegacyReceipts() {
        val dbPath = createTempDirectory("keyword-receipt-migration").resolve("test.db").toString()
        PersistenceManager.init(dbPath)
        val target = testTargetAddress("qq")
        val message = Message("legacy", 1L, targets = listOf(target), batches = listOf(MessageBatch(listOf(MessageContent.Text("text")))))
        val delivery = MessageDeliveryRepository.enqueue(message).newDeliveries.single()
        MessageSinkReceiptRepository.recordSent(delivery, message, listOf(
            MessageSendResult.receipt("platform-message", sinkAccountId = "bot-a", sinkTransportId = "onebot"),
        ))
        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { sql ->
                sql.executeQuery("PRAGMA index_list(message_sink_receipt)").use { indexes ->
                    buildList { while (indexes.next()) add(indexes.getString("name")) }
                }.filter { it.contains("platform_reference_id") }.forEach { sql.executeUpdate("DROP INDEX \"$it\"") }
                sql.executeUpdate("ALTER TABLE message_sink_receipt DROP COLUMN platform_reference_id")
                sql.executeUpdate("DELETE FROM schema_migration WHERE id = 'message-sink-receipt-platform-reference-id'")
            }
        }
        PersistenceManager.init(createTempDirectory("keyword-receipt-switch").resolve("test.db").toString())
        PersistenceManager.init(dbPath)

        val receipt = assertNotNull(MessageSinkReceiptRepository.findByPlatformMessage(target.platformId, target, "platform-message", "bot-a"))
        assertEquals("legacy", receipt.messageId)
        assertNull(receipt.platformReferenceId)
        assertNull(MessageSinkReceiptRepository.findByPlatformMessage(target.platformId, target, "platform-message", "bot-a", "platform-message"))
    }

    @Test
    fun initShouldKeepLegacyIncomingAuditsDeduplicated() {
        val dbPath = createTempDirectory("incoming-dispatch-migration").resolve("test.db").toString()
        PersistenceManager.init(dbPath)
        val request = IncomingAuditWriteRequest(
            sourcePlugin = "onebot",
            message = top.colter.dynamic.core.data.IncomingMessage(
                platformId = top.colter.dynamic.core.data.PlatformId.of("onebot"),
                target = top.colter.dynamic.core.data.TargetAddress.of("onebot", top.colter.dynamic.core.data.TargetKind.GROUP, "100"),
                senderId = "sender", messageId = "legacy", text = "/db help",
            ),
            traceId = "legacy", replyToMessageId = "legacy",
            intent = top.colter.dynamic.core.plugin.IncomingMessageIntent.Command,
            recordPolicy = top.colter.dynamic.core.data.IncomingMessageRecordPolicy.Audit,
            receivedAtEpochSeconds = 1,
        )
        IncomingMessageAuditRepository.recordMessage(request)
        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { it.executeUpdate("ALTER TABLE incoming_message_audit DROP COLUMN dispatch_state") }
        }
        PersistenceManager.init(createTempDirectory("incoming-dispatch-switch").resolve("test.db").toString())

        PersistenceManager.init(dbPath)

        assertFalse(IncomingMessageAuditRepository.tryBeginDispatch("legacy"))
        IncomingMessageAuditRepository.recordMessage(request.copy(traceId = "new"))
        assertTrue(IncomingMessageAuditRepository.tryBeginDispatch("new"))
    }

    @Test
    fun initShouldCreateFreshSchemaTables() {
        val tempDir = createTempDirectory("dynamic-bot-core-schema-db").toFile()
        PersistenceManager.init(tempDir.resolve("test.db").path)

        assertTrue(PublisherRepository.findAll().isEmpty())
        assertTrue(SubscriptionRepository.findAll().isEmpty())
        assertTrue(DynamicFilterRuleRepository.findAll().isEmpty())
        assertTrue(PublisherLiveStatusRepository.findAll().isEmpty())
        assertTrue(PublisherLiveRecordRepository.findAll().isEmpty())
        assertEquals(0, MessageDeliveryRepository.countByStatus(DeliveryStatus.PENDING))
    }

    @Test
    fun initShouldMigrateLegacyDynamicFilterRules() {
        val tempDir = createTempDirectory("dynamic-bot-core-schema-migration-db").toFile()
        val dbPath = tempDir.resolve("test.db").path
        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    CREATE TABLE dynamic_filter_rule (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        subscription_id INTEGER NOT NULL,
                        condition_json TEXT NOT NULL,
                        created_at TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO dynamic_filter_rule (subscription_id, condition_json, created_at)
                    VALUES (1, '{"type":"HAS_BLOCK_KIND","kind":"VIDEO"}', '2026-01-01T00:00:00Z')
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO dynamic_filter_rule (subscription_id, condition_json, created_at)
                    VALUES (1, '{"type":"HAS_REFERENCE","kind":"ORIGIN"}', '2026-01-01T00:00:00Z')
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO dynamic_filter_rule (subscription_id, condition_json, created_at)
                    VALUES (1, '{"type":"TEXT_CONTAINS","value":"抽奖","ignoreCase":true}', '2026-01-01T00:00:00Z')
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO dynamic_filter_rule (subscription_id, condition_json, created_at)
                    VALUES (1, '{"type":"TEXT_REGEX","pattern":"foo\\s+bar"}', '2026-01-01T00:00:00Z')
                    """.trimIndent(),
                )
            }
        }

        PersistenceManager.init(dbPath)

        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery(
                    "SELECT action, condition_json FROM dynamic_filter_rule ORDER BY id",
                ).use { result ->
                    assertTrue(result.next())
                    assertEquals("BLOCK", result.getString("action"))
                    assertEquals("""{"type":"HAS_ELEMENT","kind":"VIDEO"}""", result.getString("condition_json"))
                    assertTrue(result.next())
                    assertEquals("BLOCK", result.getString("action"))
                    assertEquals("""{"type":"HAS_ELEMENT","kind":"REPOST"}""", result.getString("condition_json"))
                    assertTrue(result.next())
                    assertEquals("BLOCK", result.getString("action"))
                    assertEquals(
                        """{"type":"TEXT_MATCH","mode":"CONTAINS","text":"抽奖","ignoreCase":true}""",
                        result.getString("condition_json"),
                    )
                    assertTrue(result.next())
                    assertEquals("BLOCK", result.getString("action"))
                    assertEquals(
                        """{"type":"TEXT_MATCH","mode":"REGEX","ignoreCase":false,"text":"foo\\s+bar"}""",
                        result.getString("condition_json"),
                    )
                }
            }
        }
    }

    @Test
    fun initShouldBackfillMessageDeliveryOutboundMetadata() {
        val tempDir = createTempDirectory("dynamic-bot-delivery-metadata-migration-db").toFile()
        val dbPath = tempDir.resolve("test.db").path
        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    CREATE TABLE message_outbox (
                        message_id VARCHAR(255) PRIMARY KEY,
                        message_json TEXT NOT NULL,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    CREATE TABLE message_delivery (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        message_id VARCHAR(255) NOT NULL,
                        source_update_key_json TEXT NULL,
                        render_variant VARCHAR(80) NULL,
                        platform_id VARCHAR(50) NOT NULL,
                        target_kind VARCHAR(30) NOT NULL,
                        target_id VARCHAR(120) NOT NULL,
                        target_key TEXT NOT NULL,
                        scope_id VARCHAR(120) NULL,
                        thread_id VARCHAR(120) NULL,
                        account_id VARCHAR(120) NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
                        attempts INTEGER NOT NULL DEFAULT 0,
                        sink_message_id VARCHAR(255) NULL,
                        sink_route_id VARCHAR(160) NULL,
                        sink_account_id VARCHAR(120) NULL,
                        last_error VARCHAR(500) NULL,
                        next_attempt_at TEXT NULL,
                        locked_until TEXT NULL,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO message_outbox (message_id, message_json, created_at, updated_at)
                    VALUES (
                        'legacy-transient',
                        '{"id":"legacy-transient","time":100,"kind":"PROGRESS","importance":"LOW","visibility":"INTERNAL","recordPolicy":{"type":"TRANSIENT","retentionSeconds":30},"targets":[{"platformId":"qq","kind":"GROUP","externalId":"10001","scopeId":null,"threadId":null,"accountId":null}],"batches":[{"content":[{"type":"TEXT","fallbackText":"hello"}]}]}',
                        '2026-01-01 00:00:00.000',
                        '2026-01-01 00:00:00.000'
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO message_delivery (
                        message_id, render_variant, platform_id, target_kind, target_id, target_key,
                        status, attempts, created_at, updated_at
                    ) VALUES (
                        'legacy-transient', 'default', 'qq', 'GROUP', '10001', 'qqGROUP10001',
                        'SENT', 1, '2026-01-01 00:00:00.000', '2026-01-01 00:00:00.000'
                    )
                    """.trimIndent(),
                )
            }
        }

        PersistenceManager.init(dbPath)

        val delivery = assertNotNull(MessageDeliveryRepository.findByMessageId("legacy-transient").singleOrNull())
        assertEquals("PROGRESS", delivery.messageKind.name)
        assertEquals("LOW", delivery.messageImportance.name)
        assertEquals("INTERNAL", delivery.messageVisibility.name)
        assertEquals("TRANSIENT", delivery.messageRecordPolicyType.name)
        assertEquals(130L, delivery.transientExpiresAtEpochSeconds)
    }

    @Test
    fun initShouldCreateLinkParsePlatformTableAndPreserveLegacyTargetConfig() {
        val tempDir = createTempDirectory("dynamic-bot-link-parse-platform-migration-db").toFile()
        val dbPath = tempDir.resolve("test.db").path
        val address = top.colter.dynamic.core.data.TargetAddress.of("qq", top.colter.dynamic.core.data.TargetKind.GROUP, "10001")
        DriverManager.getConnection("jdbc:sqlite:$dbPath").use { connection ->
            connection.createStatement().use { statement ->
                statement.executeUpdate(
                    """
                    CREATE TABLE link_parse_target_config (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        platform_id VARCHAR(50) NOT NULL,
                        kind VARCHAR(30) NOT NULL DEFAULT 'OTHER',
                        external_id VARCHAR(120) NOT NULL,
                        target_key TEXT NOT NULL UNIQUE,
                        scope_id VARCHAR(120) NULL,
                        thread_id VARCHAR(120) NULL,
                        account_id VARCHAR(120) NULL,
                        trigger_mode VARCHAR(30) NOT NULL DEFAULT 'MENTION_ONLY',
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        updated_by VARCHAR(120) NULL
                    )
                    """.trimIndent(),
                )
                statement.executeUpdate(
                    """
                    INSERT INTO link_parse_target_config (
                        platform_id, kind, external_id, target_key, trigger_mode, created_at, updated_at, updated_by
                    ) VALUES (
                        'qq', 'GROUP', '10001', '${address.stableValue()}', 'ALWAYS',
                        '2026-01-01 00:00:00.000', '2026-01-01 00:00:00.000', 'legacy'
                    )
                    """.trimIndent(),
                )
            }
        }

        PersistenceManager.init(dbPath)

        val legacy = assertNotNull(LinkParseTargetConfigRepository.findByAddress(address))
        assertEquals(top.colter.dynamic.LinkParseTriggerMode.ALWAYS, legacy.triggerMode)
        assertTrue(legacy.platformTriggerModes.isEmpty())

        LinkParseTargetConfigRepository.upsertPlatformTriggerMode(
            address = address,
            resolverPlatformId = "heibox",
            triggerMode = top.colter.dynamic.LinkParseTriggerMode.MENTION_ONLY,
            updatedBy = "test",
        )
        val updated = assertNotNull(LinkParseTargetConfigRepository.findByAddress(address))
        assertEquals(top.colter.dynamic.LinkParseTriggerMode.ALWAYS, updated.triggerMode)
        assertEquals(
            mapOf("heibox" to top.colter.dynamic.LinkParseTriggerMode.MENTION_ONLY),
            updated.platformTriggerModes,
        )
    }
}
