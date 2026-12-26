package com.chitik.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatAboutEditPolicyTest {
    @Test
    fun editControlRequiresSupportedChatAndExplicitPermission() {
        assertTrue(canEditChatAbout("basic_group", true))
        assertTrue(canEditChatAbout("supergroup", true))
        assertTrue(canEditChatAbout("channel", true))
        assertFalse(canEditChatAbout("user", true))
        assertFalse(canEditChatAbout("supergroup", false))
        assertFalse(canEditChatAbout("channel", null))
        assertFalse(canEditChatAbout(null, true))
    }

    @Test
    fun saveRequiresChangedNonBusyDraftWithinTelegramLimit() {
        assertTrue(chatAboutSaveEnabled("Old", "New", busy = false))
        assertFalse(chatAboutSaveEnabled("Same", "Same", busy = false))
        assertFalse(chatAboutSaveEnabled(null, "", busy = false))
        assertFalse(chatAboutSaveEnabled("Old", "New", busy = true))
        assertFalse(chatAboutSaveEnabled(null, "x".repeat(MAX_CHAT_ABOUT_CHARS + 1), busy = false))
        assertTrue(chatAboutSaveEnabled(null, "🙂".repeat(MAX_CHAT_ABOUT_CHARS), busy = false))
        assertFalse(chatAboutSaveEnabled(null, "🙂".repeat(MAX_CHAT_ABOUT_CHARS + 1), busy = false))
    }

    @Test
    fun serverChangeUpdatesOnlyKnownProfileAndClearingUsesNullBio() {
        val profile = profile(peerId = 42, bio = "Old")
        val profiles = mapOf(42L to profile)

        val change = parseChatAboutChange("""{"payload":{"chat_id":42,"about":"  New  "}}""")
            ?: error("valid chat-about result should parse")
        val changed = applyChatAboutChange(profiles, change)
        assertEquals("New", changed.getValue(42).bio)
        assertEquals("Old", profiles.getValue(42).bio)

        val clear = parseChatAboutChange("""{"payload":{"chat_id":42,"about":""}}""")
            ?: error("valid clear result should parse")
        val cleared = applyChatAboutChange(changed, clear)
        assertEquals(null, cleared.getValue(42).bio)
        assertEquals(profiles, applyChatAboutChange(profiles, ChatAboutChange(99, "ignored")))
        assertEquals(null, parseChatAboutChange("""{"payload":{"chat_id":0,"about":"bad"}}"""))
        assertEquals(42L, pendingChatAboutAfterEvent(42L, 99L))
        assertEquals(null, pendingChatAboutAfterEvent(42L, 42L))
    }

    private fun profile(peerId: Long, bio: String?) = PeerProfileUi(
        peerId = peerId,
        kind = "supergroup",
        displayName = "Group",
        firstName = null,
        lastName = null,
        username = null,
        bio = bio,
        memberCount = null,
        members = null,
        membersTruncated = false,
        presence = null,
        isBot = null,
        isVerified = null,
        isPremium = null,
        canSendMessages = null,
        canInviteUsers = null,
        canChangeInfo = null,
        canPostMessages = null,
        avatarFileId = null,
        avatarLocalPath = null,
    )
}
