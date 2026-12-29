package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture

/** Activa y desactiva las conexiones del dispositivo. */
@Service(Service.Level.APP)
class DeviceNetworkService {

    fun enableWifi(serial: String, project: Project? = null) = change(serial, "Wi-Fi", enable = true, ENABLE_WIFI, project)

    fun disableWifi(serial: String, project: Project? = null) = change(serial, "Wi-Fi", enable = false, DISABLE_WIFI, project)

    fun enableMobileData(serial: String, project: Project? = null) =
        change(serial, "Mobile Data", enable = true, listOf("svc data enable"), project)

    fun disableMobileData(serial: String, project: Project? = null) =
        change(serial, "Mobile Data", enable = false, listOf("svc data disable"), project)

    /** Prueba [commands] en orden hasta que uno funciona. */
    private fun change(
        serial: String,
        network: String,
        enable: Boolean,
        commands: List<String>,
        project: Project?
    ): CompletableFuture<AdbCommandResult> {
        val executor = AdbCommandExecutor.instance
        val notifications = AdbNotificationService.instance
        val action = if (enable) "enable" else "disable"
        notifications.showInfo(TITLE, "${if (enable) "Enabling" else "Disabling"} $network on $serial...", project)

        return commands.drop(1).fold(executor.shellAction(serial, commands.first())) { previous, command ->
            previous.thenCompose { result -> if (result.isSuccess) completedFuture(result) else executor.shellAction(serial, command) }
        }.thenApply { result ->
            notifications.showResult(result, TITLE, "$network ${action}d on $serial", "Failed to $action $network on $serial", project)
        }
    }

    companion object {
        private const val TITLE = "Device Network"

        // `cmd wifi` no existe en Android 8 y anteriores; `svc wifi` deja de funcionar en algunos posteriores.
        private val ENABLE_WIFI = listOf("cmd wifi set-wifi-enabled enabled", "svc wifi enable")
        private val DISABLE_WIFI = listOf("cmd wifi set-wifi-enabled disabled", "svc wifi disable")

        val instance: DeviceNetworkService
            get() = ApplicationManager.getApplication().getService(DeviceNetworkService::class.java)
    }
}
