package com.neko.rewrite.sync

import android.content.Context
import com.neko.rewrite.core.model.StudioChatLibrary
import com.neko.rewrite.core.model.StudioChatMessage
import com.neko.rewrite.core.model.StudioChatSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID

enum class SessionTimeBucket(val label: String) {
    TODAY("今天"),
    LAST_7_DAYS("近 7 天"),
    EARLIER("更早")
}

data class GroupedSessions(
    val bucket: SessionTimeBucket,
    val sessions: List<StudioChatSession>
)

class StudioChatRepository private constructor(private val storageFile: File) {

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val _sessionsFlow = MutableStateFlow<List<StudioChatSession>>(emptyList())
    val sessionsFlow: StateFlow<List<StudioChatSession>> = _sessionsFlow.asStateFlow()

    private val _activeSessionIdFlow = MutableStateFlow<String?>(null)
    val activeSessionIdFlow: StateFlow<String?> = _activeSessionIdFlow.asStateFlow()

    val currentSessions: List<StudioChatSession>
        get() = _sessionsFlow.value

    val currentActiveSessionId: String?
        get() = _activeSessionIdFlow.value

    val currentActiveSession: StudioChatSession?
        get() {
            val activeId = _activeSessionIdFlow.value ?: return null
            return _sessionsFlow.value.firstOrNull { it.id == activeId }
        }

    init {
        reload()
    }

    fun reload(): StudioChatLibrary = synchronized(lock) {
        val loaded = readLibraryFromDiskLocked()
        val sorted = loaded.sessions
            .sortedByDescending { it.updatedAt }
            .take(MAX_SESSIONS_COUNT)
        val validActiveId = loaded.activeSessionId?.takeIf { id -> sorted.any { it.id == id } }
        val normalized = StudioChatLibrary(
            schemaVersion = 1,
            activeSessionId = validActiveId,
            sessions = sorted
        )
        _sessionsFlow.value = normalized.sessions
        _activeSessionIdFlow.value = normalized.activeSessionId
        normalized
    }

    fun startNewChat() = synchronized(lock) {
        if (_activeSessionIdFlow.value == null) return@synchronized
        updateStateAndPersistLocked(
            sessions = _sessionsFlow.value,
            activeSessionId = null
        )
    }

    fun selectSession(sessionId: String): StudioChatSession? = synchronized(lock) {
        val target = _sessionsFlow.value.firstOrNull { it.id == sessionId } ?: return@synchronized null
        if (_activeSessionIdFlow.value != sessionId) {
            updateStateAndPersistLocked(
                sessions = _sessionsFlow.value,
                activeSessionId = sessionId
            )
        }
        target
    }

    fun createSession(
        firstUserMessage: StudioChatMessage,
        nowMillis: Long = System.currentTimeMillis()
    ): StudioChatSession = synchronized(lock) {
        val session = StudioChatSession(
            id = "chat-${UUID.randomUUID()}",
            title = deriveTitleFromInput(firstUserMessage.content),
            isCustomTitle = false,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            messages = listOf(firstUserMessage)
        )
        val next = (listOf(session) + _sessionsFlow.value)
            .sortedByDescending { it.updatedAt }
            .take(MAX_SESSIONS_COUNT)
        updateStateAndPersistLocked(
            sessions = next,
            activeSessionId = session.id
        )
        session
    }

    fun appendMessage(
        sessionId: String,
        message: StudioChatMessage,
        nowMillis: Long = System.currentTimeMillis()
    ): StudioChatSession? = synchronized(lock) {
        val existing = _sessionsFlow.value.firstOrNull { it.id == sessionId } ?: return@synchronized null
        val updated = existing.copy(
            updatedAt = maxOf(nowMillis, existing.updatedAt),
            messages = existing.messages + message
        )
        replaceAndPersistLocked(updated)
        updated
    }

    fun upsertMessage(
        sessionId: String,
        message: StudioChatMessage,
        nowMillis: Long = System.currentTimeMillis()
    ): StudioChatSession? = synchronized(lock) {
        val existing = _sessionsFlow.value.firstOrNull { it.id == sessionId } ?: return@synchronized null
        val index = existing.messages.indexOfFirst { it.id == message.id }
        val updatedMessages = if (index >= 0) {
            existing.messages.toMutableList().apply { set(index, message) }
        } else {
            existing.messages + message
        }
        val updated = existing.copy(
            updatedAt = maxOf(nowMillis, existing.updatedAt),
            messages = updatedMessages
        )
        replaceAndPersistLocked(updated)
        updated
    }

    fun truncateFromMessage(sessionId: String, messageId: String): StudioChatSession? = synchronized(lock) {
        val existing = _sessionsFlow.value.firstOrNull { it.id == sessionId } ?: return@synchronized null
        val idx = existing.messages.indexOfFirst { it.id == messageId }
        if (idx < 0) return@synchronized existing
        val updated = existing.copy(
            messages = existing.messages.subList(0, idx)
        )
        replaceAndPersistLocked(updated)
        updated
    }

    fun applyAutoTitleFromPersona(sessionId: String, personaName: String): StudioChatSession? = synchronized(lock) {
        val existing = _sessionsFlow.value.firstOrNull { it.id == sessionId } ?: return@synchronized null
        if (existing.isCustomTitle) return@synchronized existing
        val cleanName = personaName.trim().take(MAX_TITLE_LENGTH)
        if (cleanName.isEmpty() || existing.title == cleanName) return@synchronized existing

        val updated = existing.copy(title = cleanName)
        replaceAndPersistLocked(updated)
        updated
    }

    fun renameSession(sessionId: String, newTitle: String): StudioChatSession? = synchronized(lock) {
        val trimmed = newTitle.trim().take(MAX_TITLE_LENGTH)
        if (trimmed.isEmpty()) return@synchronized null
        val existing = _sessionsFlow.value.firstOrNull { it.id == sessionId } ?: return@synchronized null
        val updated = existing.copy(
            title = trimmed,
            isCustomTitle = true
        )
        replaceAndPersistLocked(updated)
        updated
    }

    fun deleteSession(sessionId: String): Boolean = synchronized(lock) {
        val exists = _sessionsFlow.value.any { it.id == sessionId }
        if (!exists) return@synchronized false

        val next = _sessionsFlow.value.filterNot { it.id == sessionId }
        val nextActiveId = if (_activeSessionIdFlow.value == sessionId) {
            next.firstOrNull()?.id
        } else {
            _activeSessionIdFlow.value
        }
        updateStateAndPersistLocked(
            sessions = next,
            activeSessionId = nextActiveId
        )
        true
    }

    private fun replaceAndPersistLocked(updated: StudioChatSession) {
        val next = _sessionsFlow.value
            .map { if (it.id == updated.id) updated else it }
            .sortedByDescending { it.updatedAt }
        updateStateAndPersistLocked(
            sessions = next,
            activeSessionId = _activeSessionIdFlow.value
        )
    }

    private fun updateStateAndPersistLocked(
        sessions: List<StudioChatSession>,
        activeSessionId: String?
    ) {
        val library = StudioChatLibrary(
            schemaVersion = 1,
            activeSessionId = activeSessionId,
            sessions = sessions
        )
        writeLibraryToDiskLocked(library)
        _sessionsFlow.value = sessions
        _activeSessionIdFlow.value = activeSessionId
    }

    private fun readLibraryFromDiskLocked(): StudioChatLibrary {
        if (!storageFile.exists()) return StudioChatLibrary()
        return try {
            val raw = storageFile.readText()
            if (raw.isBlank()) return StudioChatLibrary()
            json.decodeFromString(StudioChatLibrary.serializer(), raw)
        } catch (_: Exception) {
            StudioChatLibrary()
        }
    }

    private fun writeLibraryToDiskLocked(library: StudioChatLibrary) {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val payload = json.encodeToString(StudioChatLibrary.serializer(), library)
            val tmpFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmpFile.writeText(payload)
            if (!tmpFile.renameTo(storageFile)) {
                storageFile.writeText(payload)
                tmpFile.delete()
            }
        }
    }

    companion object {
        const val FILE_NAME = "studio_chats_v1.json"
        private const val MAX_SESSIONS_COUNT = 50
        private const val MAX_TITLE_LENGTH = 36

        @Volatile
        private var instance: StudioChatRepository? = null

        fun getInstance(context: Context): StudioChatRepository {
            return instance ?: synchronized(this) {
                instance ?: run {
                    val appCtx = context.applicationContext ?: context
                    StudioChatRepository(File(appCtx.filesDir, FILE_NAME)).also {
                        instance = it
                    }
                }
            }
        }

        internal fun createForFile(storageFile: File): StudioChatRepository {
            return StudioChatRepository(storageFile)
        }

        fun deriveTitleFromInput(rawInput: String): String {
            val singleLine = rawInput
                .replace('\n', ' ')
                .replace('\r', ' ')
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (singleLine.isEmpty()) return "新建人设设计"
            return if (singleLine.length > 20) {
                singleLine.take(20) + "…"
            } else {
                singleLine
            }
        }

        fun groupByRecency(
            sessions: List<StudioChatSession>,
            nowMillis: Long = System.currentTimeMillis(),
            timeZone: TimeZone = TimeZone.getDefault()
        ): List<GroupedSessions> {
            if (sessions.isEmpty()) return emptyList()

            val cal = Calendar.getInstance(timeZone).apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startOfToday = cal.timeInMillis
            val startOfLast7Days = startOfToday - 6L * 86_400_000L

            val today = mutableListOf<StudioChatSession>()
            val last7Days = mutableListOf<StudioChatSession>()
            val earlier = mutableListOf<StudioChatSession>()

            for (session in sessions.sortedByDescending { it.updatedAt }) {
                when {
                    session.updatedAt >= startOfToday -> today += session
                    session.updatedAt >= startOfLast7Days -> last7Days += session
                    else -> earlier += session
                }
            }

            return buildList {
                if (today.isNotEmpty()) add(GroupedSessions(SessionTimeBucket.TODAY, today))
                if (last7Days.isNotEmpty()) add(GroupedSessions(SessionTimeBucket.LAST_7_DAYS, last7Days))
                if (earlier.isNotEmpty()) add(GroupedSessions(SessionTimeBucket.EARLIER, earlier))
            }
        }
    }
}
