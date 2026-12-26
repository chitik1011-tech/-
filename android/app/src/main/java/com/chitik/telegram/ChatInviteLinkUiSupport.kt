package com.chitik.telegram

import org.json.JSONObject

internal enum class ChatInviteLinkOperation {
    EXPORT,
    REVOKE,
}

internal fun canManageChatInviteLinks(profile: PeerProfileUi?): Boolean =
    profile != null && profile.kind in setOf("basic_group", "supergroup", "channel") &&
        profile.canInviteUsers == true

internal fun exportChatInviteLinkCommand(chatId: Long, canInviteUsers: Boolean?): String? {
    if (chatId == 0L || canInviteUsers != true) return null
    return JSONObject()
        .put("type", "export_chat_invite_link")
        .put("payload", JSONObject().put("chat_id", chatId))
        .toString()
}

internal fun revokeChatInviteLinkCommand(
    chatId: Long,
    link: String,
    canInviteUsers: Boolean?,
): String? {
    if (chatId == 0L || link.isBlank() || canInviteUsers != true) return null
    return JSONObject()
        .put("type", "revoke_chat_invite_link")
        .put(
            "payload",
            JSONObject()
                .put("chat_id", chatId)
                .put("link", link),
        )
        .toString()
}

internal fun isChatInviteLinkFailure(message: String): Boolean =
    message.contains("invite link", ignoreCase = true)
