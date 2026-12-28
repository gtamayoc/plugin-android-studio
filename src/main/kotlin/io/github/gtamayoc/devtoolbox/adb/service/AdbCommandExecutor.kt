package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.util.concurrency.AppExecutorUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.SwingUtilities

interface AdbLogListener {
    fun onCommandLogged(entry: String)
}

@Service(Service.Level.APP)
class AdbCommandExecutor internal constructor(
    private val resolveAdb: () -> String?,
    private val runner: AdbProcessRunner
) {

    /** Constructor que usa el IDE; el otro permite probar los servicios sin un `adb` real. */
    @Suppress("unused")
    constructor() : this({ AdbPathResolver.instance.resolveAdbPath() }, SystemProcessRunner)

    private val logListeners = CopyOnWriteArrayList<AdbLogListener>()
    private val logHistory = CopyOnWriteArrayList<String>()
    private val maxHistorySize = 500

    fun addLogListener(listener: AdbLogListener) {
        logListeners.add(listener)
    }

    fun removeLogListener(listener: AdbLogListener) {
        logListeners.remove(listener)
    }

    fun getLogHistory(): List<String> = logHistory.toList()

    fun clearLogs() {
        logHistory.clear()
    }

    fun log(message: String) {
        val timeStamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val formatted = "[$timeStamp] $message"
        logHistory.add(formatted)
        if (logHistory.size > maxHistorySize) {
            logHistory.removeAt(0)
        }
        for (listener in logListeners) {
            try {
                listener.onCommandLogged(formatted)
            } catch (_: Exception) {
            }
        }
    }

    fun executeAsync(
        args: List<String>,
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS
    ): CompletableFuture<AdbCommandResult> {
        // No se usa el pool común de Java: una instalación larga ocuparía sus pocos hilos.
        return CompletableFuture.supplyAsync(
            { executeSync(args, timeoutSeconds) },
            AppExecutorUtil.getAppExecutorService()
        )
    }

    /** Bloquea hasta que termina `adb`: solo se puede llamar desde un hilo en segundo plano. */
    fun executeSync(args: List<String>, timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS): AdbCommandResult {
        if (SwingUtilities.isEventDispatchThread()) {
            LOG.error("ADB command executed on the UI thread: ${args.firstOrNull()}")
        }
        val secrets = secretsIn(args)
        val adbPath = resolveAdb()
        val shownCmd = listOf(adbPath ?: "adb") + args.map { redact(it, secrets) }
        val cmdString = shownCmd.joinToString(" ")
        log("> $cmdString")

        if (adbPath == null) {
            val errorMsg = "Error: ADB binary not found. Please configure the ADB path in Settings -> Tools -> Dev Toolbox -> ADB."
            log(errorMsg)
            return AdbCommandResult(
                command = shownCmd,
                exitCode = -1,
                stdout = "",
                stderr = errorMsg,
                durationMs = 0
            )
        }

        val startTime = System.currentTimeMillis()
        fun result(exitCode: Int, stdout: String, stderr: String) = AdbCommandResult(
            command = shownCmd,
            exitCode = exitCode,
            stdout = stdout,
            stderr = stderr,
            durationMs = System.currentTimeMillis() - startTime
        )

        return try {
            val output = runner.run(listOf(adbPath) + args, timeoutSeconds)
            val stdout = redact(output.stdout, secrets)
            if (output.timedOut) {
                val timeoutMsg = "Command timed out after ${timeoutSeconds}s: $cmdString"
                log(timeoutMsg)
                return result(-2, stdout, timeoutMsg)
            }

            val stderr = redact(output.stderr, secrets)
            if (stdout.isNotEmpty()) log(stdout)
            if (stderr.isNotEmpty()) log("[STDERR] $stderr")
            result(output.exitCode, stdout, stderr)
        } catch (e: Exception) {
            val errorMsg = redact("Exception executing command: ${e.message}", secrets)
            log(errorMsg)
            result(-1, "", errorMsg)
        }
    }

    companion object {
        private val LOG = Logger.getInstance(AdbCommandExecutor::class.java)

        const val DEFAULT_TIMEOUT_SECONDS = 15L

        /** Para instalar o copiar APK, que pueden pesar cientos de MB y viajar por Wi-Fi. */
        const val APK_TRANSFER_TIMEOUT_SECONDS = 300L

        private const val REDACTED = "******"

        /** Valores que no deben llegar a la consola ni a los avisos: el código de `adb pair <ip:puerto> <código>`. */
        private fun secretsIn(args: List<String>): List<String> =
            if (args.firstOrNull() == "pair") args.drop(2).filter { it.isNotEmpty() } else emptyList()

        private fun redact(text: String, secrets: List<String>): String =
            secrets.fold(text) { current, secret -> current.replace(secret, REDACTED) }

        val instance: AdbCommandExecutor
            get() = ApplicationManager.getApplication().getService(AdbCommandExecutor::class.java)
    }
}
