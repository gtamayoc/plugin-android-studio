package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.application.ApplicationManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbProcessRunner
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.SwingUtilities

/** Test con los servicios reales del IDE y un `adb` simulado que registra cada comando. */
abstract class AdbPlatformTestCase : BasePlatformTestCase() {

    internal data class Call(val args: List<String>, val timeoutSeconds: Long)

    private val calls = CopyOnWriteArrayList<Call>()

    @Volatile
    protected var ranOnUiThread = false

    /** Respuesta de `adb` para los argumentos recibidos. */
    @Volatile
    internal var respond: (List<String>) -> ProcessOutput = { ProcessOutput(0) }

    override fun setUp() {
        super.setUp()
        val runner = AdbProcessRunner { command, timeout ->
            val args = command.drop(1)
            calls += Call(args, timeout)
            if (SwingUtilities.isEventDispatchThread()) ranOnUiThread = true
            respond(args)
        }
        ApplicationManager.getApplication().replaceService(
            AdbCommandExecutor::class.java,
            AdbCommandExecutor({ "adb" }, runner),
            testRootDisposable
        )
    }

    /** Comandos enviados, sin el sondeo periódico de dispositivos. */
    internal fun commands(): List<Call> = calls.filter { it.args.firstOrNull() != "devices" }

    protected fun ranDevices(): Boolean = calls.any { it.args.firstOrNull() == "devices" }

    protected fun <T> await(future: CompletableFuture<T>): T {
        PlatformTestUtil.waitForFuture(future, 10_000)
        return future.get()
    }
}
