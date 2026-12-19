package com.runner.ide.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpConnectLinkTest {

    @Test
    fun `parse decodes runner-mcp URI with token and name`() {
        val raw = "runner-mcp://connect?url=http%3A%2F%2F192.168.1.42%3A8765%2Fmcp&token=secret123&name=WorkLaptop"
        val res = McpConnectLink.parse(raw).getOrThrow()
        assertEquals("WorkLaptop", res.name)
        assertEquals("http://192.168.1.42:8765/mcp", res.url)
        assertEquals("secret123", res.token)
    }

    @Test
    fun `parse decodes JSON payload`() {
        val raw = """{"url":"http://10.0.0.5:8765/mcp","token":"abc","name":"HomePC"}"""
        val res = McpConnectLink.parse(raw).getOrThrow()
        assertEquals("HomePC", res.name)
        assertEquals("http://10.0.0.5:8765/mcp", res.url)
        assertEquals("abc", res.token)
    }

    @Test
    fun `parse accepts plain http url without token`() {
        val res = McpConnectLink.parse("http://192.168.0.10:8765/mcp").getOrThrow()
        assertEquals("PC (192.168.0.10)", res.name)
        assertNull(res.token)
    }

    @Test
    fun `parse rejects unsupported schemes`() {
        assertTrue(McpConnectLink.parse("ftp://192.168.1.1/mcp").isFailure)
        assertTrue(McpConnectLink.parse("runner-mcp://connect?url=file%3A%2F%2F%2Fetc%2Fpasswd").isFailure)
        assertTrue(McpConnectLink.parse("").isFailure)
    }
}
