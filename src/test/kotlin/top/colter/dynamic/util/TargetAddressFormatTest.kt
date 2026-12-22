package top.colter.dynamic.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import top.colter.dynamic.core.data.TargetAddress
import top.colter.dynamic.core.data.TargetKind

class TargetAddressFormatTest {
    @Test
    fun `displayValue formats all scope and thread combinations without unit separator`() {
        val plain = TargetAddress.of("qq-official", TargetKind.GROUP, "1C42DDE232A84403E90BC2F520A5FD58")
        val withScope = TargetAddress.of("discord", TargetKind.CHANNEL, "200", scopeId = "guild-1")
        val withThread = TargetAddress.of("discord", TargetKind.CHANNEL, "200", threadId = "thread-9")
        val withBoth = TargetAddress.of("discord", TargetKind.CHANNEL, "200", scopeId = "guild-1", threadId = "thread-9")

        assertEquals("qq-official:GROUP:1C42DDE232A84403E90BC2F520A5FD58", plain.displayValue())
        assertEquals("discord:CHANNEL:200:guild-1", withScope.displayValue())
        assertEquals("discord:CHANNEL:200::thread-9", withThread.displayValue())
        assertEquals("discord:CHANNEL:200:guild-1:thread-9", withBoth.displayValue())
        listOf(plain, withScope, withThread, withBoth).forEach { address ->
            assertFalse('\u001F' in address.displayValue())
        }
    }
}
