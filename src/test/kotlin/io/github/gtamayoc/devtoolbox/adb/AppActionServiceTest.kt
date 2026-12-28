package io.github.gtamayoc.devtoolbox.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppActionServiceTest {

    @Test
    fun testParseComponentFromResolveActivity() {
        val resolveOutput = """
            priority=0 preferredOrder=0 match=0x108000 specificIndex=-1 isDefault=true
            com.example.shopapp/com.example.shopapp.ui.StartActivity
        """.trimIndent()

        val lines = resolveOutput.lines().reversed()
        var component: String? = null
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.contains("/") && !trimmed.startsWith("priority=") && !trimmed.contains("No activity found")) {
                component = trimmed.split(Regex("""\s+""")).lastOrNull() ?: trimmed
                break
            }
        }

        assertNotNull(component)
        assertEquals("com.example.shopapp/com.example.shopapp.ui.StartActivity", component)
    }

    @Test
    fun testParseComponentNoActivityFound() {
        val resolveOutput = "No activity found"
        val lines = resolveOutput.lines().reversed()
        var component: String? = null
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.contains("/") && !trimmed.startsWith("priority=") && !trimmed.contains("No activity found")) {
                component = trimmed.split(Regex("""\s+""")).lastOrNull() ?: trimmed
                break
            }
        }

        assertNull(component)
    }

    @Test
    fun testFindSimilarPackageMatching() {
        val allPackages = listOf(
            "com.example.shopapp",
            "com.example.wallet",
            "com.pos.master",
            "com.acme.possettings",
            "android"
        )

        val query = "acme.pay"
        val keywords = query.split(".", "_", "-").filter { it.length > 2 }
        val matches = allPackages.filter { pkg ->
            val lower = pkg.lowercase()
            lower.contains(query.lowercase()) || keywords.any { lower.contains(it) }
        }

        assertEquals(1, matches.size)
        assertEquals("com.acme.possettings", matches[0])
    }
}
