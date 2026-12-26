package com.chitik.telegram.nativebridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatInviteLinkNativeEventTest {
    @Test
    fun parsesExportedLinkAsOneShotEventAndRedactsDebugText() {
        val secret = "https://t.me/+sensitive-token"
        val event = parseChatInviteLinkNativeEvent(
            "chat_invite_link_exported",
            """{"type":"chat_invite_link_exported","payload":{"chat_id":-42,"link":"$secret"}}""",
        )

        assertEquals(ChatInviteLinkNativeEvent.Exported(-42, secret), event)
        assertFalse(event.toString().contains(secret))
    }

    @Test
    fun parsesRevokedResultWithoutCarryingLink() {
        assertEquals(
            ChatInviteLinkNativeEvent.Revoked(-42),
            parseChatInviteLinkNativeEvent(
                "chat_invite_link_revoked",
                """{"type":"chat_invite_link_revoked","payload":{"chat_id":-42}}""",
            ),
        )
    }

    @Test
    fun rejectsMalformedOrUnrelatedEvents() {
        assertNull(parseChatInviteLinkNativeEvent("chat_invite_link_exported", "{}"))
        assertNull(
            parseChatInviteLinkNativeEvent(
                "chat_invite_link_exported",
                """{"payload":{"chat_id":0,"link":"https://t.me/+secret"}}""",
            ),
        )
        assertNull(
            parseChatInviteLinkNativeEvent(
                "chat_invite_link_exported",
                """{"payload":{"chat_id":-42,"link":" "}}""",
            ),
        )
        assertNull(
            parseChatInviteLinkNativeEvent(
                "profile_updated",
                """{"payload":{"chat_id":-42,"link":"https://t.me/+secret"}}""",
            ),
        )
    }
}
