package com.chitik.telegram

import com.chitik.telegram.nativebridge.GlobalMessageSearchResultUi
import com.chitik.telegram.nativebridge.GlobalMessageSearchUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlobalMessageSearchAnnouncementTest {
    @Test
    fun announcesSearchProgressAndCompletion() {
        assertEquals(
            "Searching messages…",
            globalMessageSearchAnnouncement(GlobalMessageSearchUiState(loading = true)),
        )
        assertEquals(
            "No matching messages found.",
            globalMessageSearchAnnouncement(
                GlobalMessageSearchUiState(query = "missing", results = emptyList()),
            ),
        )
        assertEquals(
            "Found 1 matching message.",
            globalMessageSearchAnnouncement(
                GlobalMessageSearchUiState(
                    query = "hello",
                    results = listOf(result(messageId = 1)),
                ),
            ),
        )
        assertEquals(
            "Found 2 matching messages.",
            globalMessageSearchAnnouncement(
                GlobalMessageSearchUiState(
                    query = "hello",
                    results = listOf(result(messageId = 1), result(messageId = 2)),
                ),
            ),
        )
    }

    @Test
    fun announcesSearchFailureAndSkipsIdleState() {
        assertEquals(
            "Telegram search failed",
            globalMessageSearchAnnouncement(
                GlobalMessageSearchUiState(error = "Telegram search failed"),
            ),
        )
        assertNull(globalMessageSearchAnnouncement(GlobalMessageSearchUiState()))
    }

    private fun result(messageId: Long) = GlobalMessageSearchResultUi(
        messageId = messageId,
        chatId = 42,
        senderId = 7,
        text = "Result",
        timestampUnix = 1,
    )
}
