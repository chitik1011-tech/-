package com.chitik.telegram.nativebridge

import com.chitik.telegram.ChatInviteLinkOperation

internal sealed interface ChatInviteLinkNativeEvent {
    data class Exported(val chatId: Long, val link: String) : ChatInviteLinkNativeEvent {
        override fun toString(): String = "Exported(chatId=$chatId, link=[REDACTED])"
    }
    data class Revoked(val chatId: Long) : ChatInviteLinkNativeEvent
    data class Failed(
        val chatId: Long,
        val operation: ChatInviteLinkOperation,
    ) : ChatInviteLinkNativeEvent
}

internal fun parseChatInviteLinkNativeEvent(
    type: String,
    payload: String,
): ChatInviteLinkNativeEvent? = runCatching {
    val body = org.json.JSONObject(payload).optJSONObject("payload") ?: return@runCatching null
    val chatId = body.optLong("chat_id", 0L)
    if (chatId == 0L) return@runCatching null
    when (type) {
        "chat_invite_link_exported" -> {
            val link = body.optString("link").takeIf(String::isNotBlank) ?: return@runCatching null
            ChatInviteLinkNativeEvent.Exported(chatId, link)
        }
        "chat_invite_link_revoked" -> ChatInviteLinkNativeEvent.Revoked(chatId)
        else -> null
    }
}.getOrNull()
