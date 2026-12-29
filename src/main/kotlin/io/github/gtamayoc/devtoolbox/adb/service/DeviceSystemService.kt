package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class DeviceSystemService {

    fun sendKeyEvent(serial: String, keyCode: Int, keyName: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        runInOrder(serial, listOf("input keyevent $keyCode"))
            .notifying(INPUT_TITLE, "Sent $keyName to $serial", "Failed to send $keyName to $serial", project)

    /** Enciende la pantalla y retira el bloqueo si no tiene PIN, patrón ni contraseña. */
    fun wakeAndUnlock(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val success = "Wake and unlock keys sent to $serial. If it has a PIN, pattern or password, enter it on the device."
        return runInOrder(serial, listOf("input keyevent $KEYCODE_WAKEUP", "input keyevent $KEYCODE_MENU"))
            .notifying(INPUT_TITLE, success, "Failed to wake $serial", project)
    }

    fun sendText(serial: String, rawText: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val unsupported = InputTextEncoder.unsupportedCharacters(rawText)
        if (unsupported.isNotEmpty()) {
            val message = "Text not sent. Android's 'input text' command only accepts unaccented Latin letters, " +
                    "digits and common symbols. Unsupported: ${unsupported.joinToString(" ")}"
            AdbNotificationService.instance.showWarning(INPUT_TITLE, message, project)
            return CompletableFuture.completedFuture(AdbCommandResult.notRun(message))
        }
        return runInOrder(serial, listOf(InputTextEncoder.command(rawText)))
            .notifying(INPUT_TITLE, "Text sent to $serial", "Failed to send the text to $serial", project)
    }

    fun toggleAirplaneMode(serial: String, enable: Boolean, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val action = if (enable) "enable" else "disable"
        return runInOrder(serial, listOf("cmd connectivity airplane-mode $action"))
            .notifying("Airplane Mode", "Airplane mode ${action}d on $serial", "Failed to $action airplane mode on $serial", project)
    }

    fun setAnimationsScale(serial: String, scale: Float, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val label = if (scale == 0f) "Animations disabled (0x)" else "Animations restored (1x)"
        return runInOrder(serial, ANIMATION_SETTINGS.map { "settings put global $it $scale" })
            .notifying("System Settings", "$label on $serial", "Failed to change animations on $serial", project)
    }

    fun resetScreenResolution(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        runInOrder(serial, listOf("wm size reset", "wm density reset")).notifying(
            "Display Settings",
            "Screen resolution & density reset to default on $serial",
            "Failed to reset screen resolution & density on $serial",
            project
        )

    fun reboot(serial: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "reboot"))
            .notifying("Device Reboot", "Rebooting $serial...", "Failed to reboot $serial", project)

    /** Guarda una captura en [targetPath] y borra la copia temporal del dispositivo, aunque falle la descarga. */
    fun captureScreenshot(serial: String, targetPath: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val executor = AdbCommandExecutor.instance
        return executor.shellAction(serial, "screencap", "-p", REMOTE_SCREENSHOT)
            .thenCompose { captured ->
                if (!captured.isSuccess) {
                    CompletableFuture.completedFuture(captured)
                } else {
                    executor.executeAsync(listOf("-s", serial, "pull", REMOTE_SCREENSHOT, targetPath))
                }
            }
            .thenCompose { result -> executor.shellAction(serial, "rm", "-f", REMOTE_SCREENSHOT).thenApply { result } }
            .notifying("Screenshot", "Saved to $targetPath", "Screenshot failed", project)
    }

    /** Ejecuta los comandos uno tras otro en el dispositivo y se detiene en el primero que falla. */
    private fun runInOrder(serial: String, commands: List<String>): CompletableFuture<AdbCommandResult> {
        val executor = AdbCommandExecutor.instance
        return commands.drop(1).fold(executor.shellAction(serial, commands.first())) { previous, command ->
            previous.thenCompose { result ->
                if (result.isSuccess) executor.shellAction(serial, command) else CompletableFuture.completedFuture(result)
            }
        }
    }

    private fun CompletableFuture<AdbCommandResult>.notifying(title: String, success: String, failure: String, project: Project?) =
        thenApply { AdbNotificationService.instance.showResult(it, title, success, failure, project) }

    companion object {
        private const val INPUT_TITLE = "Device Input"
        private const val KEYCODE_WAKEUP = 224
        private const val KEYCODE_MENU = 82
        private const val REMOTE_SCREENSHOT = "/sdcard/screen_tmp.png"
        private val ANIMATION_SETTINGS =
            listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")

        val instance: DeviceSystemService
            get() = ApplicationManager.getApplication().getService(DeviceSystemService::class.java)
    }
}
