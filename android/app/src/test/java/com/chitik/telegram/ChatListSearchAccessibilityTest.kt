package com.chitik.telegram

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatListSearchAccessibilityTest {
    @Test
    fun chatSearchInputHasAnAccessibleLabel() {
        assertEquals(
            "Search loaded chats",
            chatListSearchInputAccessibilityLabel(),
        )
    }
}
