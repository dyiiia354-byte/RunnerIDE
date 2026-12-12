package com.runner.ide

import com.runner.ide.ui.components.WebPreviewConsoleEntry
import com.runner.ide.ui.components.WebPreviewConsoleLevel
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.buildWebPreviewErrorFixPrompt
import com.runner.ide.ui.components.extractCodeContextForPreview
import com.runner.ide.ui.components.extractLocalPreviewUrls
import com.runner.ide.ui.components.injectConsoleHookIntoHtml
import com.runner.ide.ui.components.isAllowedWebPreviewLocalUrl
import com.runner.ide.ui.components.mergeWebPreviewConsoleEntry
import com.runner.ide.ui.components.normalizeLocalPreviewUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LiveWebPreviewStage4Test {

    @Test
    fun isAllowedWebPreviewLocalUrl_allowsOnlyLocalhostAndLoopback() {
        assertTrue(isAllowedWebPreviewLocalUrl("http://localhost:3000"))
        assertTrue(isAllowedWebPreviewLocalUrl("http://localhost:5173/dashboard?tab=1"))
        assertTrue(isAllowedWebPreviewLocalUrl("http://127.0.0.1:8000/"))
        assertTrue(isAllowedWebPreviewLocalUrl("http://127.0.0.1"))
        assertTrue(isAllowedWebPreviewLocalUrl("https://localhost:8443/app"))

        assertFalse(isAllowedWebPreviewLocalUrl("http://example.com"))
        assertFalse(isAllowedWebPreviewLocalUrl("https://google.com"))
        assertFalse(isAllowedWebPreviewLocalUrl("http://localhost.evil.com:3000"))
        assertFalse(isAllowedWebPreviewLocalUrl("http://127.0.0.1.evil.com:8080"))
        assertFalse(isAllowedWebPreviewLocalUrl("http://localhost@evil.com:3000"))
        assertFalse(isAllowedWebPreviewLocalUrl("http://192.168.1.10:3000"))
        assertFalse(isAllowedWebPreviewLocalUrl("javascript:alert(1)"))
        assertFalse(isAllowedWebPreviewLocalUrl("file:///etc/passwd"))
        assertFalse(isAllowedWebPreviewLocalUrl("http://localhost:3000/a b"))
        assertFalse(isAllowedWebPreviewLocalUrl(""))
        assertFalse(isAllowedWebPreviewLocalUrl(null))
    }

    @Test
    fun normalizeLocalPreviewUrl_supportsPortsAndBareHosts() {
        assertEquals("http://localhost:3000", normalizeLocalPreviewUrl("3000"))
        assertEquals("http://localhost:5173", normalizeLocalPreviewUrl(":5173"))
        assertEquals("http://localhost:8000/app", normalizeLocalPreviewUrl("localhost:8000/app"))
        assertEquals("http://127.0.0.1:8080", normalizeLocalPreviewUrl("127.0.0.1:8080"))
        assertEquals("http://127.0.0.1:9000/test", normalizeLocalPreviewUrl("  http://127.0.0.1:9000/test  "))

        assertNull(normalizeLocalPreviewUrl("0"))
        assertNull(normalizeLocalPreviewUrl("70000"))
        assertNull(normalizeLocalPreviewUrl("example.com:3000"))
        assertNull(normalizeLocalPreviewUrl("https://evil.com"))
        assertNull(normalizeLocalPreviewUrl("   "))
    }

    @Test
    fun extractLocalPreviewUrls_parsesDevServerOutputAndIgnoresExternalLinks() {
        val terminalOutput = """
            VITE v5.4.0  ready in 210 ms
              ➜  Local:   http://localhost:5173/
              ➜  Network: http://192.168.0.15:5173/
            API proxy: http://127.0.0.1:8000/api, docs: https://vitejs.dev/
            Duplicate: http://localhost:5173/
        """.trimIndent()

        val urls = extractLocalPreviewUrls(terminalOutput)
        assertEquals(
            listOf("http://localhost:5173/", "http://127.0.0.1:8000/api"),
            urls
        )
    }

    @Test
    fun mergeWebPreviewConsoleEntry_deduplicatesWithinWindowAndKeepsRichestMetadata() {
        val t0 = 1_000_000L
        val first = WebPreviewConsoleEntry(
            id = 1L,
            level = WebPreviewConsoleLevel.ERROR,
            message = "Uncaught ReferenceError: foo is not defined",
            source = "http://localhost:3000/app.js",
            lineNumber = 14,
            stack = null,
            timestamp = t0
        )
        val duplicateWithStack = WebPreviewConsoleEntry(
            id = 2L,
            level = WebPreviewConsoleLevel.ERROR,
            message = "Uncaught ReferenceError: foo is not defined",
            source = null,
            lineNumber = null,
            stack = "ReferenceError: foo is not defined\n    at init (app.js:14:5)",
            timestamp = t0 + 120L
        )
        val distinctWarn = WebPreviewConsoleEntry(
            id = 3L,
            level = WebPreviewConsoleLevel.WARN,
            message = "Deprecated API call",
            timestamp = t0 + 150L
        )

        var list = mergeWebPreviewConsoleEntry(emptyList(), first)
        list = mergeWebPreviewConsoleEntry(list, duplicateWithStack)
        list = mergeWebPreviewConsoleEntry(list, distinctWarn)

        assertEquals(2, list.size)
        assertEquals("http://localhost:3000/app.js", list[0].source)
        assertEquals(14, list[0].lineNumber)
        assertTrue(list[0].stack!!.contains("at init"))
        assertEquals(WebPreviewConsoleLevel.WARN, list[1].level)
    }

    @Test
    fun injectConsoleHookIntoHtml_insertsHookInsideHead() {
        val html = "<!DOCTYPE html><html><head><title>Demo</title></head><body><script>bad()</script></body></html>"
        val injected = injectConsoleHookIntoHtml(html)

        assertTrue(injected.contains("__RunnerPreviewConsole"))
        assertTrue(injected.indexOf("__RunnerPreviewConsole") > injected.indexOf("<head>"))
        assertTrue(injected.indexOf("__RunnerPreviewConsole") < injected.indexOf("<title>Demo</title>"))
    }

    @Test
    fun buildWebPreviewErrorFixPrompt_includesErrorStackUrlAndCodeContext() {
        val source = WebPreviewSource(
            title = "localhost:5173",
            url = "http://localhost:5173/"
        )
        val entry = WebPreviewConsoleEntry(
            id = 10L,
            level = WebPreviewConsoleLevel.ERROR,
            message = "TypeError: Cannot read properties of null (reading 'addEventListener')",
            source = "http://localhost:5173/main.js",
            lineNumber = 4,
            stack = "TypeError: Cannot read properties of null\n    at main.js:4:12"
        )
        val code = """
            const title = document.querySelector('h1');
            const btn = document.getElementById('missing');
            console.log(title);
            btn.addEventListener('click', () => alert('hi'));
        """.trimIndent()

        val prompt = buildWebPreviewErrorFixPrompt(
            source = source,
            activeUrl = "http://localhost:5173/",
            entry = entry,
            codeSnippet = code
        )

        assertTrue(prompt.contains("Почини ошибку в Live Web Preview:"))
        assertTrue(prompt.contains("http://localhost:5173/"))
        assertTrue(prompt.contains("http://localhost:5173/main.js:4"))
        assertTrue(prompt.contains("TypeError: Cannot read properties of null"))
        assertTrue(prompt.contains("btn.addEventListener"))
        assertTrue(prompt.endsWith("Уточнение: "))
    }

    @Test
    fun extractCodeContextForPreview_centersAroundLineNumberWhenCodeIsLong() {
        val longCode = (1..200).joinToString("\n") { "const line$it = $it; // padding content for length" }
        val snippet = extractCodeContextForPreview(longCode, lineNumber = 120, maxChars = 600)

        assertTrue(snippet != null)
        assertTrue(snippet!!.contains("120: const line120 = 120;"))
        assertTrue(snippet.length <= 630)
    }

    @Test
    fun networkSecurityConfig_allowsCleartextOnlyForLocalhostAndLoopback() {
        val repoRoot = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
            ?: File(".")

        val manifest = File(repoRoot, "app/src/main/AndroidManifest.xml").readText(Charsets.UTF_8)
        assertTrue(manifest.contains("""android:networkSecurityConfig="@xml/network_security_config""""))
        assertFalse(manifest.contains("""android:usesCleartextTraffic="true""""))

        val config = File(repoRoot, "app/src/main/res/xml/network_security_config.xml").readText(Charsets.UTF_8)
        assertTrue(config.contains("""cleartextTrafficPermitted="true""""))
        assertTrue(config.contains(">localhost</domain>"))
        assertTrue(config.contains(">127.0.0.1</domain>"))
    }
}
