package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.AdbPathResolver
import com.intellij.openapi.util.SystemInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AdbPathResolverTest {

    private val resolver = AdbPathResolver()

    @Test
    fun testBinaryNameMatchesPlatform() {
        val expected = if (SystemInfo.isWindows) "adb.exe" else "adb"
        assertEquals(expected, resolver.getAdbBinaryName())
    }

    @Test
    fun testIsValidAdbWithNonExistentPath() {
        assertFalse(resolver.isValidAdb(null))
        assertFalse(resolver.isValidAdb(""))
        assertFalse(resolver.isValidAdb("non/existent/path/adb"))
    }

    @Test
    fun testIsValidAdbWithValidFile() {
        // Create a temporary mock file
        val tempFile = File.createTempFile("mock_adb", if (SystemInfo.isWindows) ".exe" else "")
        tempFile.deleteOnExit()
        tempFile.setExecutable(true)

        assertTrue(resolver.isValidAdb(tempFile.absolutePath))
    }
}
