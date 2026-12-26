package com.chitik.telegram

import com.chitik.telegram.nativebridge.GlobalMessageSearchUiState

/** Polite status updates for search completion/failure when the user keeps focus in the query field. */
internal fun globalMessageSearchAnnouncement(state: GlobalMessageSearchUiState): String? = when {
    state.loading -> "Searching messages…"
    !state.error.isNullOrBlank() -> state.error
    state.query.isBlank() -> null
    state.results.isEmpty() -> "No matching messages found."
    state.results.size == 1 -> "Found 1 matching message."
    else -> "Found ${state.results.size} matching messages."
}
