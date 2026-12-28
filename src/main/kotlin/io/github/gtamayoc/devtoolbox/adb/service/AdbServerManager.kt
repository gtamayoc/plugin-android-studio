package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class AdbServerManager {

    fun killServer(): CompletableFuture<AdbCommandResult> {
        return AdbCommandExecutor.instance.executeAsync(listOf("kill-server"))
    }

    fun startServer(): CompletableFuture<AdbCommandResult> {
        return AdbCommandExecutor.instance.executeAsync(listOf("start-server"))
    }

    fun restartServer(project: Project? = null): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("ADB Server", "Restarting ADB Server...", project)

        return killServer().thenCompose { killRes ->
            if (!killRes.isSuccess && killRes.stderr.contains("Error: ADB binary not found")) {
                notifications.showError(
                    "ADB Server Restart Failed",
                    "ADB binary not found. Please set the ADB path in Settings -> Tools -> Dev Toolbox -> ADB.",
                    project
                )
                CompletableFuture.completedFuture(false)
            } else {
                startServer().thenApply { startRes ->
                    if (startRes.isSuccess) {
                        notifications.showInfo(
                            "ADB Server",
                            "ADB Server restarted successfully.",
                            project
                        )
                        // Trigger device refresh and auto-reconnect after restart
                        DeviceManagerService.instance.refreshDevices()
                        WirelessAdbManager.instance.reconnectAutoReconnectDevices(project)
                        true
                    } else {
                        notifications.showError(
                            "ADB Server Restart Failed",
                            "Failed to start ADB server:\n${startRes.stderr}",
                            project
                        )
                        false
                    }
                }
            }
        }
    }

    /** Indica si el servidor ADB acepta conexiones, sin arrancarlo: cualquier comando `adb` lo iniciaría. */
    fun checkServerStatus(): CompletableFuture<Boolean> {
        val port = serverPort(System.getenv(PORT_VARIABLE))
        return CompletableFuture.supplyAsync({ isListening(port) }, AppExecutorUtil.getAppExecutorService())
    }

    companion object {
        private const val PORT_VARIABLE = "ANDROID_ADB_SERVER_PORT"
        private const val CONNECT_TIMEOUT_MS = 500
        internal const val DEFAULT_PORT = 5037

        val instance: AdbServerManager
            get() = ApplicationManager.getApplication().getService(AdbServerManager::class.java)

        internal fun serverPort(configured: String?): Int =
            configured?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT

        internal fun isListening(port: Int): Boolean = try {
            Socket().use { it.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), CONNECT_TIMEOUT_MS) }
            true
        } catch (_: IOException) {
            false
        }
    }
}
