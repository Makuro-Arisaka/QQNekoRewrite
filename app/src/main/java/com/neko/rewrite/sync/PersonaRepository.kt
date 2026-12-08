package com.neko.rewrite.sync

import android.content.Context
import com.neko.rewrite.core.ai.PromptBuilder
import com.neko.rewrite.core.model.PersonaSlot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class PersonaRepository private constructor(private val storageFile: File) {

    @Serializable
    private data class PersonaLibraryPayload(
        val schemaVersion: Int = 1,
        val slots: List<PersonaSlot> = emptyList()
    )

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val _personasFlow = MutableStateFlow<List<PersonaSlot>>(emptyList())
    val personasFlow: StateFlow<List<PersonaSlot>> = _personasFlow.asStateFlow()

    @Volatile
    private var upgradedBuiltInPrompts: Map<String, String> = emptyMap()

    val currentPersonas: List<PersonaSlot>
        get() = _personasFlow.value

    init {
        reload()
    }

    fun reload(): List<PersonaSlot> = synchronized(lock) {
        val loaded = readSlotsFromDiskLocked()
        val reconciled = ensureBuiltInSlots(loaded)
        upgradedBuiltInPrompts = computeBuiltInPromptUpgrades(loaded, reconciled)
        if (loaded == null || reconciled != loaded) {
            writeSlotsToDiskLocked(reconciled)
        }
        _personasFlow.value = reconciled
        reconciled
    }

    fun findUpgradedBuiltInPrompt(activePrompt: String): String? {
        val normalized = activePrompt.trim()
        if (normalized.isEmpty()) return null
        return upgradedBuiltInPrompts[normalized]
    }

    fun saveAsNew(name: String, prompt: String): PersonaSlot = synchronized(lock) {
        val trimmedName = name.trim().ifBlank { "未命名人设" }
        val trimmedPrompt = prompt.trim()
        val newSlot = PersonaSlot(
            id = "custom-${UUID.randomUUID()}",
            name = trimmedName,
            prompt = trimmedPrompt,
            updatedAt = System.currentTimeMillis(),
            isBuiltIn = false
        )
        val current = _personasFlow.value
        val builtIns = current.filter { it.isBuiltIn }
        val customs = current.filterNot { it.isBuiltIn }
        val next = builtIns + newSlot + customs
        writeSlotsToDiskLocked(next)
        _personasFlow.value = next
        newSlot
    }

    fun overwrite(id: String, prompt: String, newName: String? = null): PersonaSlot? = synchronized(lock) {
        val target = _personasFlow.value.find { it.id == id } ?: return null
        if (target.isBuiltIn) return null

        val updatedSlot = target.copy(
            name = newName?.trim()?.takeIf { it.isNotEmpty() } ?: target.name,
            prompt = prompt.trim(),
            updatedAt = System.currentTimeMillis()
        )
        val next = _personasFlow.value.map { slot ->
            if (slot.id == id) updatedSlot else slot
        }
        writeSlotsToDiskLocked(next)
        _personasFlow.value = next
        updatedSlot
    }

    fun rename(id: String, newName: String): PersonaSlot? = synchronized(lock) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return null
        val target = _personasFlow.value.find { it.id == id } ?: return null
        if (target.isBuiltIn) return null

        val updatedSlot = target.copy(
            name = trimmed,
            updatedAt = System.currentTimeMillis()
        )
        val next = _personasFlow.value.map { slot ->
            if (slot.id == id) updatedSlot else slot
        }
        writeSlotsToDiskLocked(next)
        _personasFlow.value = next
        updatedSlot
    }

    fun delete(id: String): Boolean = synchronized(lock) {
        val target = _personasFlow.value.find { it.id == id } ?: return false
        if (target.isBuiltIn) return false

        val next = _personasFlow.value.filterNot { it.id == id }
        writeSlotsToDiskLocked(next)
        _personasFlow.value = next
        true
    }

    fun findMatchingSlot(prompt: String): PersonaSlot? {
        val normalized = prompt.trim()
        if (normalized.isEmpty()) return null
        return _personasFlow.value.firstOrNull { it.prompt.trim() == normalized }
    }

    private fun ensureBuiltInSlots(existing: List<PersonaSlot>?): List<PersonaSlot> {
        val customs = existing.orEmpty().filterNot { it.isBuiltIn || it.id in BUILT_IN_IDS }
        return builtInDefaults() + customs
    }

    private fun computeBuiltInPromptUpgrades(
        loaded: List<PersonaSlot>?,
        reconciled: List<PersonaSlot>
    ): Map<String, String> {
        if (loaded.isNullOrEmpty()) return emptyMap()
        val latestById = reconciled.filter { it.isBuiltIn }.associateBy { it.id }
        val upgrades = LinkedHashMap<String, String>()
        for (oldSlot in loaded) {
            val latest = latestById[oldSlot.id] ?: continue
            val oldPrompt = oldSlot.prompt.trim()
            val newPrompt = latest.prompt.trim()
            if (oldPrompt.isNotEmpty() && oldPrompt != newPrompt) {
                upgrades[oldPrompt] = newPrompt
            }
        }
        return upgrades
    }

    private fun readSlotsFromDiskLocked(): List<PersonaSlot>? {
        if (!storageFile.exists()) return null
        return try {
            val raw = storageFile.readText()
            if (raw.isBlank()) return null
            json.decodeFromString(PersonaLibraryPayload.serializer(), raw).slots
        } catch (_: Exception) {
            null
        }
    }

    private fun writeSlotsToDiskLocked(slots: List<PersonaSlot>) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val payload = json.encodeToString(
                PersonaLibraryPayload.serializer(),
                PersonaLibraryPayload(schemaVersion = 1, slots = slots)
            )
            val tmpFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmpFile.writeText(payload)
            if (!tmpFile.renameTo(storageFile)) {
                storageFile.writeText(payload)
                tmpFile.delete()
            }
        }
    }

    companion object {
        const val FILE_NAME = "personas_v2.json"
        const val BUILTIN_NEKO_ID = "builtin-neko-default"
        const val BUILTIN_MESUGAKI_ID = "builtin-mesugaki"
        private val BUILT_IN_IDS = setOf(BUILTIN_NEKO_ID, BUILTIN_MESUGAKI_ID)

        @Volatile
        private var instance: PersonaRepository? = null

        fun getInstance(context: Context): PersonaRepository {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext ?: context
                    PersonaRepository(File(appCtx.filesDir, FILE_NAME)).also {
                        instance = it
                    }
                }
            }
        }

        internal fun createForFile(storageFile: File): PersonaRepository {
            return PersonaRepository(storageFile)
        }

        private fun builtInDefaults(): List<PersonaSlot> = listOf(
            PersonaSlot(
                id = BUILTIN_NEKO_ID,
                name = "懒散猫娘（默认）",
                prompt = PromptBuilder.DEFAULT_PROMPT.trim(),
                updatedAt = 0L,
                isBuiltIn = true
            ),
            PersonaSlot(
                id = BUILTIN_MESUGAKI_ID,
                name = "嚣张雌小鬼",
                prompt = PromptBuilder.MESUGAKI_PROMPT.trim(),
                updatedAt = 0L,
                isBuiltIn = true
            )
        )
    }
}
