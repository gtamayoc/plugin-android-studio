package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.util.Disposer
import io.github.gtamayoc.devtoolbox.adb.actions.KeyAppSwitchAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyBackAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyHomeAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyPowerAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyWakeUnlockAction
import io.github.gtamayoc.devtoolbox.adb.actions.ResetScreenAction
import io.github.gtamayoc.devtoolbox.adb.actions.SendTextInputAction
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceSystemService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import java.util.concurrent.CompletableFuture

class DeviceSystemServiceTest : AdbPlatformTestCase() {

    private val service get() = DeviceSystemService.instance

    /** Hasta Android 6 `adb shell` devuelve siempre 0: el error solo está en el texto. */
    fun testFailedCommandsAreReportedAsErrors() {
        for (failure in listOf(ProcessOutput(1, "", "device offline"), ProcessOutput(0, "Error: java.lang.SecurityException"))) {
            respond = { failure }
            for ((_, action) in actions()) assertNotifies(NotificationType.ERROR, action)
        }
    }

    fun testSuccessfulCommandsAreReportedAsInformation() {
        for ((expected, action) in actions()) {
            val before = shellCommands().size
            assertNotifies(NotificationType.INFORMATION, action)
            assertEquals(expected, shellCommands().drop(before))
        }
    }

    fun testUnlockIsNotTakenForGranted() {
        await(service.wakeAndUnlock(SERIAL, project))

        assertTrue(notices().single(), "keys sent" in notices().single() && "unlocked" !in notices().single())
    }

    fun testScreenshotRemovesTemporaryFile() {
        assertTrue(await(service.captureScreenshot(SERIAL, "/tmp/shot.png", project)).isSuccess)

        assertEquals(listOf("screencap", "pull", "rm"), commands().map { call -> STEPS.first { it in call.args } })
    }

    fun testFailedDownloadStillRemovesTemporaryFile() {
        respond = { args -> ProcessOutput(if ("pull" in args) 1 else 0) }

        assertFalse(await(service.captureScreenshot(SERIAL, "/tmp/shot.png", project)).isSuccess)

        assertTrue(commands().any { "rm" in it.args })
    }

    fun testKeyActionsSendTheirCode() {
        device()
        val keys = mapOf(
            KeyBackAction() to 4, KeyHomeAction() to 3, KeyAppSwitchAction() to 187, KeyPowerAction() to 26, KeyWakeUnlockAction() to 82
        )
        for ((action, code) in keys) {
            perform(action)
            waitUntil("No se envió la tecla $code") { "input keyevent $code" in shellCommands() }
        }
    }

    fun testTextIsAskedAndSent() {
        device()
        answerInputs(null, "100%s")

        perform(SendTextInputAction())
        waitUntil("No se pidió el texto") { dialogs.size == 1 }
        assertNoCommands()

        perform(SendTextInputAction())
        waitUntil("No se envió el texto") { "input text '100%' && input text 's'" in shellCommands() }
    }

    fun testScreenIsResetFromTheMenu() {
        device()
        perform(ResetScreenAction())
        waitUntil("No se restableció la pantalla") { "wm density reset" in shellCommands() }
    }

    fun testScreenshotButtonSavesInTheProject() {
        device()
        await(DeviceManagerService.instance.refreshDevices())
        val panel = AdbToolsPanel(project).also { Disposer.register(testRootDisposable, it) }

        clickButton(panel, "Screenshot")

        waitUntil("No se descargó la captura") { commands().any { "pull" in it.args } }
        val target = commands().single { "pull" in it.args }.args.last()
        assertTrue(target, target.startsWith("${project.basePath}/screenshot_") && target.endsWith(".png"))
    }

    fun testUnsupportedTextIsNotSent() {
        assertNotifies(NotificationType.WARNING) { service.sendText(SERIAL, "ñandú", project) }

        assertTrue(commands().isEmpty())
    }

    /** Comandos que debe enviar cada acción y la propia acción. */
    private fun actions() = listOf<Pair<List<String>, () -> CompletableFuture<*>>>(
        listOf("input keyevent 4") to { service.sendKeyEvent(SERIAL, 4, "Back", project) },
        listOf("input keyevent 224", "input keyevent 82") to { service.wakeAndUnlock(SERIAL, project) },
        listOf("input text 'hello'") to { service.sendText(SERIAL, "hello", project) },
        listOf("cmd connectivity airplane-mode enable") to { service.toggleAirplaneMode(SERIAL, true, project) },
        listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")
            .map { "settings put global $it 0.0" } to { service.setAnimationsScale(SERIAL, 0f, project) },
        listOf("wm size reset", "wm density reset") to { service.resetScreenResolution(SERIAL, project) }
    )

    private fun assertNotifies(type: NotificationType, action: () -> CompletableFuture<*>) {
        notifications.clear()
        await(action())
        waitUntil("No se mostró ningún aviso") { notifications.isNotEmpty() }
        assertEquals(type, notifications.last().type)
    }

    private companion object {
        val STEPS = listOf("screencap", "pull", "rm")
    }
}
