package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbLogListener
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingCodeTest {

    private var sentCommand: List<String> = emptyList()

    @Test
    fun testCodeIsSentButNotShown() {
        val result = pair { ProcessOutput(1, "code $CODE", "Failed: $CODE rejected") }

        assertEquals(listOf("adb", "pair", TARGET, CODE), sentCommand)
        assertEquals("Failed: ****** rejected", result.stderr)
    }

    @Test
    fun testCodeIsHiddenOnTimeout() {
        val result = pair { ProcessOutput(-2, timedOut = true) }
        assertTrue(result.stderr.contains("timed out"))
    }

    @Test
    fun testCodeIsHiddenOnException() {
        val result = pair { throw IllegalStateException("cannot run pair $CODE") }
        assertTrue(result.stderr.contains("******"))
    }

    /** Ejecuta `adb pair` y comprueba que el código no aparece en el historial, la consola ni el resultado. */
    private fun pair(respond: () -> ProcessOutput): AdbCommandResult {
        val shown = mutableListOf<String>()
        val executor = AdbCommandExecutor({ "adb" }, { command, _ ->
            sentCommand = command
            respond()
        })
        executor.addLogListener(object : AdbLogListener {
            override fun onCommandLogged(entry: String) {
                shown += entry
            }
        })

        val result = executor.executeSync(listOf("pair", TARGET, CODE))

        val everything = shown + executor.getLogHistory() + result.toString()
        assertTrue(everything.any { "pair $TARGET ******" in it })
        assertFalse("El código aparece en: $everything", everything.any { CODE in it })
        return result
    }

    private companion object {
        const val TARGET = "192.168.1.50:37123"
        const val CODE = "482913"
    }
}
