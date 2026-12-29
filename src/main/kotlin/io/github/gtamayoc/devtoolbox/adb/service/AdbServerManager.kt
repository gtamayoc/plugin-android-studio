package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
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

    /** Reinicia el servidor y recupera los dispositivos. Si ya estaba parado, `kill-server` falla y solo se arranca. */
    fun restartServer(project: Project? = null): CompletableFuture<Boolean> {
        val executor = AdbCommandExecutor.instance
        val notifications = AdbNotificationService.instance
        notifications.showInfo(TITLE, "Restarting ADB Server...", project)

        return executor.executeAsync(listOf("kill-server"))
            .thenCompose { executor.executeAsync(listOf("start-server")) }
            .thenApply { result ->
                val pending = if (AdbSettingsState.instance.savedDevices.none { it.autoReconnect }) "" else
                    " Saved devices with auto-reconnect will be connected in a few seconds."
                val success = "ADB Server restarted successfully.$pending"
                notifications.showResult(result, TITLE, success, "Failed to start ADB server", project)
                if (result.isSuccess) {
                    DeviceManagerService.instance.refreshDevices()
                    WirelessAdbManager.instance.reconnectAutoReconnectDevices(project, searchPort = true)
                }
                result.isSuccess
            }
    }

    /** Indica si el servidor ADB acepta conexiones, sin arrancarlo: cualquier comando `adb` lo iniciaría. */
    fun checkServerStatus(): CompletableFuture<Boolean> {
        val port = serverPort(System.getenv(PORT_VARIABLE))
        return CompletableFuture.supplyAsync({ isListening(port) }, AppExecutorUtil.getAppExecutorService())
    }

    companion object {
        private const val TITLE = "ADB Server"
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
