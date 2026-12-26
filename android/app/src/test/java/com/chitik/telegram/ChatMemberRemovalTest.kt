package com.chitik.telegram

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMemberRemovalTest {
    @Test
    fun onlyAuthorizedGroupAdminsCanRemoveAnotherOrdinaryMember() {
        val target = ChatMemberUi(userId = 20, displayName = "Member", username = null, role = "member")
        val group = profile("supergroup", listOf(target))

        assertTrue(canRemovePeerProfileMember(group, target, canBanUsers = true, accountUserId = 10))
        assertFalse(canRemovePeerProfileMember(group, target, canBanUsers = false, accountUserId = 10))
        assertFalse(canRemovePeerProfileMember(group, target, canBanUsers = null, accountUserId = 10))
        assertFalse(canRemovePeerProfileMember(group, target, canBanUsers = true, accountUserId = null))
    }

    @Test
    fun cannotRemoveSelfAdminsChannelsOrInvalidTargets() {
        val ordinary = ChatMemberUi(userId = 20, displayName = "Member", username = null, role = "member")
        val group = profile("basic_group", listOf(ordinary))
        assertFalse(canRemovePeerProfileMember(group, ordinary, true, accountUserId = 20))
        assertFalse(
            canRemovePeerProfileMember(
                profile("supergroup", listOf(ordinary.copy(role = "admin"))),
                ordinary.copy(role = "admin"),
                true,
                accountUserId = 10,
            ),
        )
        assertFalse(
            canRemovePeerProfileMember(
                profile("supergroup", listOf(ordinary.copy(role = "owner"))),
                ordinary.copy(role = "owner"),
                true,
                accountUserId = 10,
            ),
        )
        assertFalse(
            canRemovePeerProfileMember(
                profile("channel", listOf(ordinary)),
                ordinary,
                true,
                accountUserId = 10,
            ),
        )
        assertFalse(
            canRemovePeerProfileMember(
                group,
                ordinary.copy(userId = 0),
                true,
                accountUserId = 10,
            ),
        )
    }

    @Test
    fun kickCommandUsesCanonicalCoreWireShapeAndOnlyForEligibleMembers() {
        val target = ChatMemberUi(userId = 20, displayName = "Member", username = null, role = "member")
        val group = profile("supergroup", listOf(target))
        val encoded = chatMemberRemovalCommand(-42, group, target.userId, true, accountUserId = 10)
        assertNotNull(encoded)

        val command = JSONObject(encoded!!)
        assertEquals("kick_chat_member", command.optString("type"))
        val payload = command.getJSONObject("payload")
        assertEquals(-42L, payload.getLong("chat_id"))
        assertEquals(20L, payload.getLong("user_id"))
        assertNull(chatMemberRemovalCommand(-42, group, target.userId, false, accountUserId = 10))
        assertNull(chatMemberRemovalCommand(-42, group, 999, true, accountUserId = 10))
        assertNull(chatMemberRemovalCommand(-41, group, target.userId, true, accountUserId = 10))
    }

    private fun profile(kind: String, members: List<ChatMemberUi>) = PeerProfileUi(
        peerId = -42,
        kind = kind,
        displayName = "Test Group",
        firstName = null,
        lastName = null,
        username = null,
        bio = null,
        memberCount = members.size,
        members = members,
        membersTruncated = false,
        presence = null,
        isBot = false,
        isVerified = false,
        isPremium = false,
        canSendMessages = true,
        canInviteUsers = true,
        canChangeInfo = true,
        canPostMessages = null,
        avatarFileId = null,
        avatarLocalPath = null,
    )
}
