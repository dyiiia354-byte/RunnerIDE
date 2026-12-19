package com.runner.ide.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubAgentRunnerTest {

    @Test
    fun `parseRequest clamps max_steps and applies defaults`() {
        val req = SubAgentRunner.parseRequest("""{"task":"Найди утечки памяти","max_steps":99}""")
        assertEquals("Исследователь кода", req.role)
        assertEquals("Найди утечки памяти", req.task)
        assertNull(req.modelOverride)
        assertEquals(SubAgentRunner.MAX_STEPS, req.maxSteps)

        val minReq = SubAgentRunner.parseRequest("""{"role":"Ревьюер","task":"Проверь diff","model":"gpt-4.1-mini","max_steps":0}""")
        assertEquals("Ревьюер", minReq.role)
        assertEquals("gpt-4.1-mini", minReq.modelOverride)
        assertEquals(SubAgentRunner.MIN_STEPS, minReq.maxSteps)
    }

    @Test
    fun `safe toolset excludes recursive spawn and dangerous tools`() {
        assertFalse("spawn_subagent" in SubAgentRunner.SAFE_SUBAGENT_TOOLS)
        assertFalse("delete_file" in SubAgentRunner.SAFE_SUBAGENT_TOOLS)
        assertFalse("write_file" in SubAgentRunner.SAFE_SUBAGENT_TOOLS)
        assertFalse("run_shell_command" in SubAgentRunner.SAFE_SUBAGENT_TOOLS)
        assertTrue("read_file" in SubAgentRunner.SAFE_SUBAGENT_TOOLS)
        assertTrue("search_files" in SubAgentRunner.SAFE_SUBAGENT_TOOLS)
    }
}
