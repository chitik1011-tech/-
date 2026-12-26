package com.chitik.telegram

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatInviteLinkUiSupportTest {
    @Test
    fun onlyGroupProfilesWithExplicitInvitePermissionCanManageLinks() {
        assertTrue(canManageChatInviteLinks(profile("supergroup", true)))
        assertTrue(canManageChatInviteLinks(profile("basic_group", true)))
        assertTrue(canManageChatInviteLinks(profile("channel", true)))
        assertFalse(canManageChatInviteLinks(profile("supergroup", false)))
        assertFalse(canManageChatInviteLinks(profile("supergroup", null)))
        assertFalse(canManageChatInviteLinks(profile("user", true)))
    }

    @Test
    fun exportCommandRequiresKnownPermissionAndValidChat() {
        assertNull(exportChatInviteLinkCommand(-42, null))
        assertNull(exportChatInviteLinkCommand(-42, false))
        assertNull(exportChatInviteLinkCommand(0, true))

        val command = JSONObject(checkNotNull(exportChatInviteLinkCommand(-42, true)))
        assertEquals("export_chat_invite_link", command.getString("type"))
        assertEquals(-42L, command.getJSONObject("payload").getLong("chat_id"))
    }

    @Test
    fun revokeCommandRequiresKnownPermissionAndNonEmptyLink() {
        assertNull(revokeChatInviteLinkCommand(-42, "https://t.me/+token", null))
        assertNull(revokeChatInviteLinkCommand(-42, "https://t.me/+token", false))
        assertNull(revokeChatInviteLinkCommand(-42, "  ", true))
        assertNull(revokeChatInviteLinkCommand(0, "https://t.me/+token", true))

        val command = JSONObject(
            checkNotNull(revokeChatInviteLinkCommand(-42, "https://t.me/+token", true)),
        )
        assertEquals("revoke_chat_invite_link", command.getString("type"))
        assertEquals(-42L, command.getJSONObject("payload").getLong("chat_id"))
        assertEquals("https://t.me/+token", command.getJSONObject("payload").getString("link"))
    }

    @Test
    fun inviteLinkFailureDetectionUsesSafeOperationMarker() {
        assertTrue(isChatInviteLinkFailure("chat invite link operation failed"))
        assertTrue(isChatInviteLinkFailure("Telegram invite link export is unavailable"))
        assertFalse(isChatInviteLinkFailure("network connection failed"))
    }

    private fun profile(kind: String, canInviteUsers: Boolean?) = PeerProfileUi(
        peerId = -42,
        kind = kind,
        displayName = "Group",
        firstName = null,
        lastName = null,
        username = null,
        bio = null,
        memberCount = null,
        members = null,
        membersTruncated = false,
        presence = null,
        isBot = null,
        isVerified = null,
        isPremium = null,
        canSendMessages = null,
        canInviteUsers = canInviteUsers,
        canChangeInfo = null,
        canPostMessages = null,
        avatarFileId = null,
        avatarLocalPath = null,
    )
}
