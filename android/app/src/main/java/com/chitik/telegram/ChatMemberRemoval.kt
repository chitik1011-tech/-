package com.chitik.telegram

import org.json.JSONObject

/**
 * A member may be removed from a group only when Telegram's latest capability
 * snapshot explicitly grants ban rights and the target is a different ordinary member.
 */
internal fun canRemovePeerProfileMember(
    profile: PeerProfileUi,
    member: ChatMemberUi,
    canBanUsers: Boolean?,
    accountUserId: Long?,
): Boolean =
    profile.peerId != 0L &&
        profile.kind in setOf("basic_group", "supergroup") &&
        canBanUsers == true &&
        accountUserId != null &&
        accountUserId > 0L &&
        member.userId > 0L &&
        member.userId != accountUserId &&
        member.role.equals("member", ignoreCase = true) &&
        profile.members?.any { candidate ->
            candidate.userId == member.userId &&
                candidate.role.equals("member", ignoreCase = true)
        } == true

/**
 * Builds the canonical core command only when the cached profile and current capability
 * snapshot still agree with the requested removal.
 */
internal fun chatMemberRemovalCommand(
    chatId: Long,
    profile: PeerProfileUi?,
    userId: Long,
    canBanUsers: Boolean?,
    accountUserId: Long?,
): String? {
    val currentProfile = profile?.takeIf { it.peerId == chatId && chatId != 0L } ?: return null
    val member = currentProfile.members?.firstOrNull { it.userId == userId } ?: return null
    if (!canRemovePeerProfileMember(currentProfile, member, canBanUsers, accountUserId)) return null
    return JSONObject()
        .put("type", "kick_chat_member")
        .put(
            "payload",
            JSONObject()
                .put("chat_id", chatId)
                .put("user_id", userId),
        )
        .toString()
}
