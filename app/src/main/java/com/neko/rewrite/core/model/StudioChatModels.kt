package com.neko.rewrite.core.model

import kotlinx.serialization.Serializable

@Serializable
data class StudioChatMessage(
    val id: String,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val createdAt: Long,
    val elapsedMs: Long = 0L,
    val errorDetail: String? = null
)

@Serializable
data class StudioChatSession(
    val id: String,
    val title: String,
    val isCustomTitle: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val messages: List<StudioChatMessage> = emptyList()
)

@Serializable
data class StudioChatLibrary(
    val schemaVersion: Int = 1,
    val activeSessionId: String? = null,
    val sessions: List<StudioChatSession> = emptyList()
)
