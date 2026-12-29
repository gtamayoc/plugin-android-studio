package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.InputTextEncoder
import io.github.gtamayoc.devtoolbox.adb.service.SystemProcessRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class InputTextEncoderTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun testShellCharactersAreQuoted() {
        for (char in listOf('"', '\\', '&', ';', '|', '<', '>', '$', '(', ')', '`')) {
            assertEquals("input text 'a${char}b'", InputTextEncoder.command("a${char}b"))
        }
    }

    @Test
    fun testSingleQuoteIsEscaped() {
        assertEquals("""input text 'it'\''s'""", InputTextEncoder.command("it's"))
    }

    @Test
    fun testSpacesBecomePercentS() {
        assertEquals("input text 'hello%sbig%sworld'", InputTextEncoder.command("hello big world"))
    }

    @Test
    fun testPercentSIsSentInTwoCommands() {
        assertEquals("input text '100%' && input text 's'", InputTextEncoder.command("100%s"))

        for (text in listOf("%s", "a%s b%sc", "%%s", "100% sure", "% s", "%", "50%S")) {
            assertEquals(text, typedOnDevice(InputTextEncoder.command(text)))
        }
    }

    /** Aplica a cada comando la misma conversión que `input text` en Android. */
    private fun typedOnDevice(command: String): String =
        command.split(" && ").joinToString("") { it.removePrefix("input text '").removeSuffix("'").replace("%s", " ") }

    @Test
    fun testUnsupportedCharacters() {
        assertTrue(InputTextEncoder.unsupportedCharacters("Hello, World! 123 ~").isEmpty())
        assertEquals(listOf('ñ', 'á'), InputTextEncoder.unsupportedCharacters("ñandú está ñ").filter { it != 'ú' })
    }

    /** El argumento debe llegar intacto al proceso en cualquier sistema, incluidas las comillas dobles en Windows. */
    @Test
    fun testArgumentsReachTheProcessUnchanged() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val arguments = listOf(InputTextEncoder.command("""a "b" \ & ; | < > $ ( ) ` it's"""), "plain", "with space")

        val output = SystemProcessRunner.run(
            listOf(java, "-cp", copyEchoClass().path, EchoArguments::class.java.name) + arguments,
            timeoutSeconds = 30
        )

        assertEquals(output.stderr, 0, output.exitCode)
        assertEquals(arguments, output.stdout.lines())
    }

    /** Copia la clase a una carpeta propia: el classpath de los tests es demasiado largo para la línea de comandos. */
    private fun copyEchoClass(): File {
        val resource = EchoArguments::class.java.name.replace('.', '/') + ".class"
        val target = File(temporaryFolder.root, resource)
        target.parentFile.mkdirs()
        val bytes = javaClass.classLoader.getResourceAsStream(resource)!!.use { it.readBytes() }
        target.writeBytes(bytes)
        return temporaryFolder.root
    }
}
