package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.execution.configurations.GeneralCommandLine
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class ProcessOutput(
    val exitCode: Int,
    val stdout: String = "",
    val stderr: String = "",
    val timedOut: Boolean = false
)

/** Ejecuta un proceso y espera su resultado. Los tests lo sustituyen para no depender de `adb`. */
internal fun interface AdbProcessRunner {
    fun run(command: List<String>, timeoutSeconds: Long): ProcessOutput
}

internal object SystemProcessRunner : AdbProcessRunner {

    private const val READER_JOIN_MS = 1000L

    override fun run(command: List<String>, timeoutSeconds: Long): ProcessOutput {
        // A diferencia de ProcessBuilder, escapa en Windows las comillas dobles de los argumentos.
        val process = GeneralCommandLine(command).withCharset(Charsets.UTF_8).createProcess()
        // StringBuffer: si el proceso no termina a tiempo, los lectores pueden seguir escribiendo.
        val stdout = StringBuffer()
        val stderr = StringBuffer()
        val readers = listOf(process.inputStream to stdout, process.errorStream to stderr).map { (stream, buffer) ->
            thread(isDaemon = true, name = "ADB-Output-Reader") {
                runCatching {
                    stream.bufferedReader().useLines { lines -> lines.forEach { buffer.append(it).append('\n') } }
                }
            }
        }

        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            return ProcessOutput(exitCode = -2, stdout = stdout.toString().trim(), timedOut = true)
        }
        readers.forEach { it.join(READER_JOIN_MS) }
        return ProcessOutput(process.exitValue(), stdout.toString().trim(), stderr.toString().trim())
    }
}
