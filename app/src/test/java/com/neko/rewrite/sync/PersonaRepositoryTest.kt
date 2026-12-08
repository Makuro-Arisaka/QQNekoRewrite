package com.neko.rewrite.sync

import com.neko.rewrite.core.ai.PromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PersonaRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `initializes with built-in catgirl and mesugaki personas protected from mutation`() {
        val file = File(tempFolder.root, "personas_v2.json")
        val repo = PersonaRepository.createForFile(file)

        val slots = repo.currentPersonas
        assertEquals(2, slots.size)
        assertTrue(slots.all { it.isBuiltIn })
        assertEquals(PersonaRepository.BUILTIN_NEKO_ID, slots[0].id)
        assertEquals(PersonaRepository.BUILTIN_MESUGAKI_ID, slots[1].id)
        assertEquals(PromptBuilder.DEFAULT_PROMPT.trim(), slots[0].prompt)
        assertEquals(PromptBuilder.MESUGAKI_PROMPT.trim(), slots[1].prompt)

        // Built-in slots cannot be deleted or overwritten
        assertFalse(repo.delete(PersonaRepository.BUILTIN_NEKO_ID))
        assertNull(repo.overwrite(PersonaRepository.BUILTIN_MESUGAKI_ID, "hacked"))
        assertEquals(2, repo.currentPersonas.size)
    }

    @Test
    fun `saveAsNew overwrite rename delete persist across repository restarts`() {
        val file = File(tempFolder.root, "personas_v2.json")
        val repo1 = PersonaRepository.createForFile(file)

        val saved = repo1.saveAsNew("严谨管家", "你是一位严谨礼貌的管家。")
        assertFalse(saved.isBuiltIn)
        assertEquals(3, repo1.currentPersonas.size)

        val updated = repo1.overwrite(saved.id, "你是一位极其严谨的英伦管家。", "英伦管家")
        assertNotNull(updated)
        assertEquals("英伦管家", updated!!.name)

        // Reload from disk in a brand-new repository instance
        val repo2 = PersonaRepository.createForFile(file)
        assertEquals(3, repo2.currentPersonas.size)
        val matched = repo2.findMatchingSlot("  你是一位极其严谨的英伦管家。  ")
        assertNotNull(matched)
        assertEquals("英伦管家", matched!!.name)

        // Rename and delete
        assertNotNull(repo2.rename(saved.id, "毒舌管家"))
        assertTrue(repo2.delete(saved.id))

        val repo3 = PersonaRepository.createForFile(file)
        assertEquals(2, repo3.currentPersonas.size)
    }

    @Test
    fun `detects upgraded built-in prompt while leaving custom prompts untouched`() {
        val file = File(tempFolder.root, "personas_v2.json")
        val legacyMesugakiPrompt = "旧版雌小鬼人设提示词"
        file.writeText(
            """
            {
              "schemaVersion": 1,
              "slots": [
                {
                  "id": "${PersonaRepository.BUILTIN_MESUGAKI_ID}",
                  "name": "嚣张雌小鬼",
                  "prompt": "$legacyMesugakiPrompt",
                  "updatedAt": 0,
                  "isBuiltIn": true
                },
                {
                  "id": "custom-1",
                  "name": "我的自定义",
                  "prompt": "用户自己写的定制人设",
                  "updatedAt": 123,
                  "isBuiltIn": false
                }
              ]
            }
            """.trimIndent()
        )

        val repo = PersonaRepository.createForFile(file)
        assertEquals(
            PromptBuilder.MESUGAKI_PROMPT.trim(),
            repo.findUpgradedBuiltInPrompt("  $legacyMesugakiPrompt  ")
        )
        assertNull(repo.findUpgradedBuiltInPrompt("用户自己写的定制人设"))
        assertEquals(3, repo.currentPersonas.size)
    }
}
