package com.neko.rewrite.core.model

import kotlinx.serialization.Serializable

@Serializable
data class PersonaSlot(
    val id: String,
    val name: String,
    val prompt: String,
    val updatedAt: Long,
    val isBuiltIn: Boolean = false
)
