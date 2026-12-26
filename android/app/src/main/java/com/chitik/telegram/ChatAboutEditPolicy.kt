package com.chitik.telegram

internal const val MAX_CHAT_ABOUT_CHARS = 255

internal fun canEditChatAbout(kind: String?, canChangeInfo: Boolean?): Boolean =
    canChangeInfo == true && kind in setOf("basic_group", "supergroup", "channel")

internal fun chatAboutSaveEnabled(current: String?, draft: String, busy: Boolean): Boolean =
    !busy &&
        draft.codePointCount(0, draft.length) <= MAX_CHAT_ABOUT_CHARS &&
        draft.trim() != current.orEmpty().trim()

internal data class ChatAboutChange(val chatId: Long, val about: String)

internal fun parseChatAboutChange(payload: String): ChatAboutChange? = runCatching {
    val event = org.json.JSONObject(payload).optJSONObject("payload") ?: return null
    val chatId = event.optLong("chat_id").takeIf { it != 0L } ?: return null
    if (!event.has("about")) return null
    ChatAboutChange(chatId, event.optString("about"))
}.getOrNull()

internal fun normalizedChatAbout(value: String): String? =
    value.trim().takeIf(String::isNotEmpty)

internal fun applyChatAboutChange(
    profiles: Map<Long, PeerProfileUi>,
    change: ChatAboutChange,
 ): Map<Long, PeerProfileUi> {
    val profile = profiles[change.chatId] ?: return profiles
    return profiles + (change.chatId to profile.copy(bio = normalizedChatAbout(change.about)))
}

internal fun canStartChatAboutEdit(pendingChatId: Long?): Boolean = pendingChatId == null

internal fun pendingChatAboutAfterEvent(pendingChatId: Long?, eventChatId: Long?): Long? =
    if (pendingChatId != null && pendingChatId == eventChatId) null else pendingChatId
