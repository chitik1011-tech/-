package com.chitik.telegram.nativebridge

import com.chitik.telegram.ChatInviteLinkOperation

internal sealed interface ChatInviteLinkNativeEvent {
    data class Exported(val chatId: Long, val link: String) : ChatInviteLinkNativeEvent
    data class Revoked(val chatId: Long) : ChatInviteLinkNativeEvent
    data class Failed(
        val chatId: Long,
        val operation: ChatInviteLinkOperation,
    ) : ChatInviteLinkNativeEvent
}
