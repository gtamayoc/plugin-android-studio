package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.util.SystemInfo
import io.github.gtamayoc.devtoolbox.adb.service.AdbPathResolver
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AdbPathResolverTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val environment = mutableMapOf<String, String>()
    private val resolver by lazy { AdbPathResolver(environment::get, folder.root.resolve("home").path) }

    @Before
    fun setUp() {
        AdbSettingsState.testInstance = AdbSettingsState()
    }

    @After
    fun tearDown() {
        AdbSettingsState.testInstance = null
    }

    @Test
    fun testBinaryNameMatchesPlatform() {
        assertEquals(if (SystemInfo.isWindows) "adb.exe" else "adb", resolver.getAdbBinaryName())
    }

    @Test
    fun testOnlyExistingFilesAreValid() {
        assertFalse(resolver.isValidAdb(null))
        assertFalse(resolver.isValidAdb(""))
        assertFalse(resolver.isValidAdb("non/existent/path/adb"))
        assertFalse("Una carpeta no es válida", resolver.isValidAdb(folder.root.path))
        assertTrue(resolver.isValidAdb(adbIn("sdk").path))
    }

    /** Se quita cada vez el `adb` encontrado: el siguiente debe ser el de menor prioridad. */
    @Test
    fun testSearchOrder() {
        val custom = adbIn("custom")
        val studio = adbIn(
            when {
                SystemInfo.isWindows -> "home/AppData/Local/Android/Sdk/platform-tools"
                SystemInfo.isMac -> "home/Library/Android/sdk/platform-tools"
                else -> "home/Android/Sdk/platform-tools"
            }
        )
        val home = adbIn("android-home/platform-tools")
        val root = adbIn("android-sdk-root")
        val path = adbIn("tools")
        AdbSettingsState.instance.customAdbPath = custom.path
        environment["ANDROID_HOME"] = home.parentFile.parent
        environment["ANDROID_SDK_ROOT"] = root.parent
        environment["PATH"] = listOf("", folder.root.path, path.parent).joinToString(File.pathSeparator)

        for (expected in listOf(custom, studio, home, root, path)) {
            assertEquals(expected.absoluteFile, File(resolver.resolveAdbPath()!!).absoluteFile)
            assertTrue(expected.delete())
            AdbSettingsState.instance.customAdbPath = ""
        }
        assertNull(resolver.resolveAdbPath())
    }

    @Test
    fun testMissingVariablesAreIgnored() {
        environment["ANDROID_HOME"] = " "
        assertNull(resolver.resolveAdbPath())
    }

    private fun adbIn(path: String): File =
        folder.root.resolve(path).apply { mkdirs() }.resolve(resolver.getAdbBinaryName()).apply { writeText(""); setExecutable(true) }
}
