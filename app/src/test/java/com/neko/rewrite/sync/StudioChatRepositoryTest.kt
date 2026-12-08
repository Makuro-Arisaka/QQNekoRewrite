package com.neko.rewrite.sync

import com.neko.rewrite.core.model.StudioChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar
import java.util.TimeZone

class StudioChatRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `persists sessions, active id, auto-title vs custom rename, and delete fallback`() {
        val file = File(tempFolder.root, "studio_chats_v1.json")
        val repo1 = StudioChatRepository.createForFile(file)
        assertTrue(repo1.currentSessions.isEmpty())
        assertNull(repo1.currentActiveSessionId)

        val userMsg = StudioChatMessage(
            id = "u1",
            role = "user",
            content = "帮我设计一个爱熬夜但很温柔的学姐人设，说话喜欢用呀和嘛",
            createdAt = 1_000L
        )
        val s1 = repo1.createSession(userMsg, nowMillis = 1_000L)
        assertEquals(s1.id, repo1.currentActiveSessionId)
        assertTrue(s1.title.endsWith("…"))

        // Auto title from Persona block works before manual rename
        val afterPersona = repo1.applyAutoTitleFromPersona(s1.id, "熬夜温柔学姐")
        assertEquals("熬夜温柔学姐", afterPersona?.title)

        // Manual rename marks customTitle and blocks auto overwrite
        val afterCustomRename = repo1.renameSession(s1.id, "深夜咖啡学姐")
        assertEquals("深夜咖啡学姐", afterCustomRename?.title)
        val afterSecondAuto = repo1.applyAutoTitleFromPersona(s1.id, "别的名称")
        assertEquals("深夜咖啡学姐", afterSecondAuto?.title)

        // Restart repository and verify reload restores active session & messages
        val repo2 = StudioChatRepository.createForFile(file)
        assertEquals(1, repo2.currentSessions.size)
        assertEquals(s1.id, repo2.currentActiveSessionId)
        assertEquals("深夜咖啡学姐", repo2.currentActiveSession?.title)

        val s2 = repo2.createSession(
            StudioChatMessage(id = "u2", role = "user", content = "再来个管家", createdAt = 2_000L),
            nowMillis = 2_000L
        )
        assertEquals(s2.id, repo2.currentActiveSessionId)

        // Deleting active s2 falls back to s1
        assertTrue(repo2.deleteSession(s2.id))
        assertEquals(s1.id, repo2.currentActiveSessionId)

        // Start draft new chat clears active id without deleting s1
        repo2.startNewChat()
        assertNull(repo2.currentActiveSessionId)
        assertEquals(1, repo2.currentSessions.size)
    }

    @Test
    fun `groups sessions accurately into today, last 7 days, and earlier`() {
        val tz = TimeZone.getTimeZone("UTC")
        val nowCal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 8, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = nowCal.timeInMillis
        val twoHoursAgo = nowMs - 2 * 3_600_000L
        val threeDaysAgo = nowMs - 3 * 86_400_000L
        val tenDaysAgo = nowMs - 10 * 86_400_000L

        val file = File(tempFolder.root, "studio_group.json")
        val repo = StudioChatRepository.createForFile(file)
        repo.createSession(StudioChatMessage("1", "user", "今天的对话", createdAt = twoHoursAgo), twoHoursAgo)
        repo.createSession(StudioChatMessage("2", "user", "三天前的对话", createdAt = threeDaysAgo), threeDaysAgo)
        repo.createSession(StudioChatMessage("3", "user", "十天前的对话", createdAt = tenDaysAgo), tenDaysAgo)

        val groups = StudioChatRepository.groupByRecency(repo.currentSessions, nowMs, tz)
        assertEquals(3, groups.size)
        assertEquals(SessionTimeBucket.TODAY, groups[0].bucket)
        assertEquals(SessionTimeBucket.LAST_7_DAYS, groups[1].bucket)
        assertEquals(SessionTimeBucket.EARLIER, groups[2].bucket)
    }
}
