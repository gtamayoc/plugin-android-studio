package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class DeviceNetworkService {

    fun enableWifi(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("Device Network", "Enabling Wi-Fi on $serial...", project)

        // Try modern cmd wifi first, fallback to svc wifi
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "cmd", "wifi", "set-wifi-enabled", "enabled")
        ).thenCompose { res ->
            if (res.isSuccess) {
                notifications.showInfo("Device Network", "Wi-Fi enabled on $serial", project)
                CompletableFuture.completedFuture(res)
            } else {
                AdbCommandExecutor.instance.executeAsync(
                    listOf("-s", serial, "shell", "svc", "wifi", "enable")
                ).thenApply { fallbackRes ->
                    if (fallbackRes.isSuccess) {
                        notifications.showInfo("Device Network", "Wi-Fi enabled on $serial", project)
                    } else {
                        notifications.showError("Device Network", "Failed to enable Wi-Fi:\n${fallbackRes.fullOutput}", project)
                    }
                    fallbackRes
                }
            }
        }
    }

    fun disableWifi(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("Device Network", "Disabling Wi-Fi on $serial...", project)

        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "cmd", "wifi", "set-wifi-enabled", "disabled")
        ).thenCompose { res ->
            if (res.isSuccess) {
                notifications.showInfo("Device Network", "Wi-Fi disabled on $serial", project)
                CompletableFuture.completedFuture(res)
            } else {
                AdbCommandExecutor.instance.executeAsync(
                    listOf("-s", serial, "shell", "svc", "wifi", "disable")
                ).thenApply { fallbackRes ->
                    if (fallbackRes.isSuccess) {
                        notifications.showInfo("Device Network", "Wi-Fi disabled on $serial", project)
                    } else {
                        notifications.showError("Device Network", "Failed to disable Wi-Fi:\n${fallbackRes.fullOutput}", project)
                    }
                    fallbackRes
                }
            }
        }
    }

    fun enableMobileData(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("Device Network", "Enabling Mobile Data on $serial...", project)

        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "svc", "data", "enable")
        ).thenApply { res ->
            if (res.isSuccess) {
                notifications.showInfo("Device Network", "Mobile Data enabled on $serial", project)
            } else {
                notifications.showError("Device Network", "Failed to enable Mobile Data:\n${res.fullOutput}", project)
            }
            res
        }
    }

    fun disableMobileData(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("Device Network", "Disabling Mobile Data on $serial...", project)

        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "svc", "data", "disable")
        ).thenApply { res ->
            if (res.isSuccess) {
                notifications.showInfo("Device Network", "Mobile Data disabled on $serial", project)
            } else {
                notifications.showError("Device Network", "Failed to disable Mobile Data:\n${res.fullOutput}", project)
            }
            res
        }
    }

    companion object {
        val instance: DeviceNetworkService
            get() = ApplicationManager.getApplication().getService(DeviceNetworkService::class.java)
    }
}
