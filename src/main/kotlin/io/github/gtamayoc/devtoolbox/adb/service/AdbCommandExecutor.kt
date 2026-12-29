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
import javax.swing.SwingUtilities

fun interface AdbLogListener {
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

    private val logLock = Any()
    private val logListeners = mutableListOf<AdbLogListener>()
    private val logHistory = ArrayDeque<String>()

    /** Último fallo de una consulta periódica: mientras se repita, no se vuelve a registrar. */
    @Volatile
    private var lastPeriodicFailure: String? = null

    /** Registra [listener] y devuelve las entradas anteriores, sin perder ni repetir ninguna. */
    fun addLogListener(listener: AdbLogListener): List<String> = synchronized(logLock) {
        logListeners += listener
        logHistory.toList()
    }

    fun removeLogListener(listener: AdbLogListener) {
        synchronized(logLock) { logListeners -= listener }
    }

    fun clearLogs() = synchronized(logLock) { logHistory.clear() }

    fun log(message: String) {
        val timeStamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val entry = "[$timeStamp] ${limitLines(message)}"
        val listeners = synchronized(logLock) {
            logHistory.addLast(entry)
            if (logHistory.size > MAX_LOG_ENTRIES) logHistory.removeFirst()
            logListeners.toList()
        }
        for (listener in listeners) {
            try {
                listener.onCommandLogged(entry)
            } catch (e: Exception) {
                LOG.warn("ADB console listener failed", e)
            }
        }
    }

    /** Ejecuta `adb` en segundo plano. Con [periodic], solo queda registrado en la consola si falla. */
    fun executeAsync(
        args: List<String>,
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
        periodic: Boolean = false
    ): CompletableFuture<AdbCommandResult> {
        // No se usa el pool común de Java: una instalación larga ocuparía sus pocos hilos.
        return CompletableFuture.supplyAsync(
            { executeSync(args, timeoutSeconds, periodic) },
            AppExecutorUtil.getAppExecutorService()
        )
    }

    /** Ejecuta `adb version` con [path] o, si está vacía, con la ruta que usaría el plugin. */
    fun checkAdb(path: String): CompletableFuture<AdbCommandResult> = CompletableFuture.supplyAsync({
        val adb = path.ifBlank { resolveAdb() }
        val args = listOf("version")
        val result = run(adb, args, listOf(adb ?: "adb") + args, secrets = emptyList(), VERSION_TIMEOUT_SECONDS)
        if (result.isSuccess && "Android Debug Bridge" !in result.stdout) result.copy(exitCode = 1) else result
    }, AppExecutorUtil.getAppExecutorService())

    /**
     * Ejecuta en el dispositivo un comando que cambia algo. Un error escrito en la salida cuenta como fallo aunque el
     * código sea 0: `am start` siempre devuelve 0 y, hasta Android 6, `adb shell` también.
     */
    fun shellAction(
        serial: String,
        vararg command: String,
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS
    ): CompletableFuture<AdbCommandResult> =
        executeAsync(listOf("-s", serial, "shell") + command, timeoutSeconds).thenApply { result ->
            if (result.isSuccess && result.hasErrorText) result.copy(exitCode = 1) else result
        }

    /** Bloquea hasta que termina `adb`: solo se puede llamar desde un hilo en segundo plano. */
    fun executeSync(
        args: List<String>,
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
        periodic: Boolean = false
    ): AdbCommandResult {
        if (SwingUtilities.isEventDispatchThread()) {
            LOG.error("ADB command executed on the UI thread: ${args.firstOrNull()}")
        }
        val secrets = secretsIn(args)
        val adbPath = resolveAdb()
        val shownCmd = listOf(adbPath ?: "adb") + args.map { redact(it, secrets) }

        if (!periodic) log("> ${shownCmd.joinToString(" ")}")
        val result = run(adbPath, args, shownCmd, secrets, timeoutSeconds)
        if (periodic) logPeriodicFailure(result) else logOutput(result)
        return result
    }

    private fun logOutput(result: AdbCommandResult) {
        if (result.stdout.isNotEmpty()) log(result.stdout)
        if (result.stderr.isNotEmpty()) log(if (result.exitCode < 0) result.stderr else "[STDERR] ${result.stderr}")
    }

    private fun logPeriodicFailure(result: AdbCommandResult) {
        val failure = if (result.isSuccess) null else result.fullOutput
        if (failure != null && failure != lastPeriodicFailure) {
            log("> ${result.command.joinToString(" ")}")
            logOutput(result)
        }
        lastPeriodicFailure = failure
    }

    private fun run(
        adbPath: String?,
        args: List<String>,
        shownCmd: List<String>,
        secrets: List<String>,
        timeoutSeconds: Long
    ): AdbCommandResult {
        if (adbPath == null) {
            val errorMsg = "Error: ADB binary not found. Please configure the ADB path in Settings -> Tools -> Dev Toolbelt -> ADB."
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
                return result(-2, stdout, "Command timed out after ${timeoutSeconds}s: ${shownCmd.joinToString(" ")}")
            }
            result(output.exitCode, stdout, redact(output.stderr, secrets))
        } catch (e: Exception) {
            result(-1, "", redact("Exception executing command: ${e.message}", secrets))
        }
    }

    companion object {
        private val LOG = Logger.getInstance(AdbCommandExecutor::class.java)

        const val DEFAULT_TIMEOUT_SECONDS = 15L

        private const val VERSION_TIMEOUT_SECONDS = 10L

        /** Para instalar o copiar APK, que pueden pesar cientos de MB y viajar por Wi-Fi. */
        const val APK_TRANSFER_TIMEOUT_SECONDS = 300L

        /** Límites de la consola: entradas que conserva y líneas que muestra de cada una. */
        const val MAX_LOG_ENTRIES = 500
        internal const val MAX_LINES_PER_ENTRY = 200

        private const val REDACTED = "******"

        internal fun limitLines(text: String): String {
            val lines = text.lines()
            if (lines.size <= MAX_LINES_PER_ENTRY) return text
            val omitted = lines.size - MAX_LINES_PER_ENTRY
            return lines.take(MAX_LINES_PER_ENTRY).joinToString("\n") + "\n... ($omitted more lines not shown)"
        }

        /** Valores que no deben llegar a la consola ni a los avisos: el código de `adb pair <ip:puerto> <código>`. */
        private fun secretsIn(args: List<String>): List<String> =
            if (args.firstOrNull() == "pair") args.drop(2).filter { it.isNotEmpty() } else emptyList()

        private fun redact(text: String, secrets: List<String>): String =
            secrets.fold(text) { current, secret -> current.replace(secret, REDACTED) }

        val instance: AdbCommandExecutor
            get() = ApplicationManager.getApplication().getService(AdbCommandExecutor::class.java)
    }
}
