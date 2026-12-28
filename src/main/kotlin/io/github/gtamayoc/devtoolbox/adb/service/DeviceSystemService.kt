package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class DeviceSystemService {

    fun sendKeyEvent(serial: String, keyCode: Int, keyName: String = "Key $keyCode", project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "input", "keyevent", keyCode.toString())
        ).thenApply { res ->
            if (res.isSuccess) {
                notifications.showInfo("Device Input", "Sent $keyName to $serial", project)
            } else {
                notifications.showError("Device Input", "Failed to send $keyName:\n${res.fullOutput}", project)
            }
            res
        }
    }

    fun wakeAndUnlock(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        // Send WAKEUP (224) followed by MENU (82) to dismiss keyguard
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "input", "keyevent", "224")
        ).thenCompose {
            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "input", "keyevent", "82")
            )
        }.thenApply { res ->
            notifyResult(res, "Device Input", "Device $serial woken & unlocked", "Failed to wake $serial", project)
        }
    }

    fun sendText(serial: String, rawText: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val unsupported = InputTextEncoder.unsupportedCharacters(rawText)
        if (unsupported.isNotEmpty()) {
            val message = "Text not sent. Android's 'input text' command only accepts unaccented Latin letters, " +
                    "digits and common symbols. Unsupported: ${unsupported.joinToString(" ")}"
            AdbNotificationService.instance.showWarning("Device Input", message, project)
            return CompletableFuture.completedFuture(
                AdbCommandResult(listOf("input", "text"), exitCode = -1, stdout = "", stderr = message, durationMs = 0)
            )
        }

        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "input", "text", InputTextEncoder.encode(rawText))
        ).thenApply { res ->
            if (res.isSuccess) {
                AdbNotificationService.instance.showInfo("Device Input", "Text sent to $serial", project)
            } else {
                AdbNotificationService.instance.showError("Device Input", "Failed to send text:\n${res.fullOutput}", project)
            }
            res
        }
    }

    fun toggleAirplaneMode(serial: String, enable: Boolean, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val mode = if (enable) "enable" else "disable"
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "cmd", "connectivity", "airplane-mode", mode)
        ).thenApply { res ->
            notifyResult(
                res,
                "Airplane Mode",
                "Airplane mode set to $mode on $serial",
                "Failed to $mode airplane mode on $serial",
                project
            )
        }
    }

    fun setAnimationsScale(serial: String, scale: Float, project: Project? = null): CompletableFuture<Boolean> {
        val commands = listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale").map {
            listOf("-s", serial, "shell", "settings", "put", "global", it, scale.toString())
        }
        val label = if (scale == 0f) "Animations disabled (0x)" else "Animations restored (1x)"
        return runInOrder(commands).thenApply { res ->
            notifyResult(res, "System Settings", "$label on $serial", "Failed to change animations on $serial", project)
                .isSuccess
        }
    }

    fun resetScreenResolution(serial: String, project: Project? = null): CompletableFuture<Boolean> {
        val commands = listOf("size", "density").map { listOf("-s", serial, "shell", "wm", it, "reset") }
        return runInOrder(commands).thenApply { res ->
            notifyResult(
                res,
                "Display Settings",
                "Screen resolution & density reset to default on $serial",
                "Failed to reset screen resolution & density on $serial",
                project
            ).isSuccess
        }
    }

    /** Guarda una captura en [targetPath] y borra la copia temporal del dispositivo, aunque falle la descarga. */
    fun captureScreenshot(serial: String, targetPath: String, project: Project? = null): CompletableFuture<Boolean> {
        val executor = AdbCommandExecutor.instance
        return executor.executeAsync(listOf("-s", serial, "shell", "screencap", "-p", REMOTE_SCREENSHOT))
            .thenCompose { captured ->
                if (!captured.isSuccess) {
                    CompletableFuture.completedFuture(captured)
                } else {
                    executor.executeAsync(listOf("-s", serial, "pull", REMOTE_SCREENSHOT, targetPath))
                }
            }
            .thenCompose { result ->
                executor.executeAsync(listOf("-s", serial, "shell", "rm", "-f", REMOTE_SCREENSHOT)).thenApply { result }
            }
            .thenApply { result ->
                notifyResult(result, "Screenshot", "Saved to $targetPath", "Screenshot failed", project).isSuccess
            }
    }

    /** Ejecuta los comandos uno tras otro y se detiene en el primero que falla. */
    private fun runInOrder(commands: List<List<String>>): CompletableFuture<AdbCommandResult> {
        val executor = AdbCommandExecutor.instance
        return commands.drop(1).fold(executor.executeAsync(commands.first())) { previous, command ->
            previous.thenCompose { res ->
                if (res.isSuccess) executor.executeAsync(command) else CompletableFuture.completedFuture(res)
            }
        }
    }

    private fun notifyResult(
        result: AdbCommandResult,
        title: String,
        success: String,
        failure: String,
        project: Project?
    ): AdbCommandResult {
        val notifications = AdbNotificationService.instance
        if (result.isSuccess) {
            notifications.showInfo(title, success, project)
        } else {
            notifications.showError(title, "$failure:\n${result.fullOutput}", project)
        }
        return result
    }

    companion object {
        private const val REMOTE_SCREENSHOT = "/sdcard/screen_tmp.png"

        val instance: DeviceSystemService
            get() = ApplicationManager.getApplication().getService(DeviceSystemService::class.java)
    }
}
