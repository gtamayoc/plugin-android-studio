package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import io.github.gtamayoc.devtoolbox.adb.actions.DisableWifiAction
import io.github.gtamayoc.devtoolbox.adb.actions.ToggleAirplaneModeAction
import io.github.gtamayoc.devtoolbox.adb.actions.ToggleFastAnimationsAction
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel

class DeviceConfirmationTest : AdbPlatformTestCase() {

    fun testCancellingAChoiceRunsNothing() {
        device()

        for (action in listOf(ToggleAirplaneModeAction(), ToggleFastAnimationsAction(), DisableWifiAction())) {
            respondWithWifiDevice()
            for (answer in listOf(Messages.CANCEL, CLOSED)) {
                dialogs.clear()
                answerDialogs { answer }
                perform(action)
                waitUntil("No se mostró el diálogo") { dialogs.isNotEmpty() }
                assertNoCommands()
            }
        }
    }

    fun testAirplaneModeCanBeEnabledOrDisabled() {
        device()

        answerDialogs { Messages.YES }
        perform(ToggleAirplaneModeAction())
        waitForShellCommand("cmd connectivity airplane-mode enable")

        answerDialogs { Messages.NO }
        perform(ToggleAirplaneModeAction())
        waitForShellCommand("cmd connectivity airplane-mode disable")
        assertFalse("Por USB no se pierde la conexión", dialogs.any { "Wi-Fi" in it })
    }

    fun testAnimationsCanBeDisabledOrRestored() {
        device()

        answerDialogs { Messages.YES }
        perform(ToggleFastAnimationsAction())
        waitForShellCommand("settings put global animator_duration_scale 0.0")

        answerDialogs { Messages.NO }
        perform(ToggleFastAnimationsAction())
        waitForShellCommand("settings put global animator_duration_scale 1.0")
    }

    fun testLosingTheWifiConnectionIsExplained() {
        respondWithWifiDevice()
        answerDialogs { Messages.YES }

        perform(DisableWifiAction())
        waitUntil("No se desactivó el Wi-Fi") { shellCommands().any { "wifi" in it } }
        assertTrue(dialogs.last(), "disconnect the device from ADB" in dialogs.last())

        perform(ToggleAirplaneModeAction())
        waitForShellCommand("cmd connectivity airplane-mode enable")
        assertTrue(dialogs.last(), "disconnect it from ADB" in dialogs.last())
    }

    fun testDisablingWifiOverUsbNeedsNoConfirmation() {
        device()
        answerDialogs { Messages.NO }

        perform(DisableWifiAction())

        waitUntil("No se desactivó el Wi-Fi") { shellCommands().any { "wifi" in it } }
        assertTrue(dialogs.isEmpty())
    }

    fun testBothRebootButtonsAskFirst() {
        val panel = panelWithDevice()
        answerDialogs { message -> if ("unplug" in message) REBOOT_OPTION else Messages.NO }

        clickButton(panel, "Reboot Device")
        assertEquals(1, dialogs.size)
        clickButton(panel, "Disconnect / Remove")
        assertEquals(3, dialogs.size)
        assertEquals("Reboot device $SERIAL?", dialogs.last())
        assertNoCommands()

        answerDialogs { message -> if ("unplug" in message) REBOOT_OPTION else Messages.YES }
        clickButton(panel, "Reboot Device")
        clickButton(panel, "Disconnect / Remove")
        waitUntil("No se reinició el dispositivo") { commands().count { it.args == listOf("-s", SERIAL, "reboot") } == 2 }
    }

    fun testFailedRebootIsReported() {
        val panel = panelWithDevice()
        respond = { ProcessOutput(1, "", "error: device offline") }
        answerDialogs { Messages.YES }

        clickButton(panel, "Reboot Device")

        waitUntil("No se avisó del fallo") { notifications.isNotEmpty() }
        assertEquals(NotificationType.ERROR, notifications.last().type)
        assertTrue(notices().last(), "device offline" in notices().last())
    }

    private fun respondWithWifiDevice() {
        respond = { args -> if (args.first() == "devices") devicesOutput(WIFI_SERIAL) else ProcessOutput(0) }
    }

    private fun panelWithDevice(): AdbToolsPanel {
        device()
        await(DeviceManagerService.instance.refreshDevices())
        return AdbToolsPanel(project).also { Disposer.register(testRootDisposable, it) }
    }

    private fun waitForShellCommand(command: String) = waitUntil("No se ejecutó «$command»") { command in shellCommands() }

    private companion object {
        /** Posición de «Reboot Device» en el diálogo de un dispositivo USB. */
        const val REBOOT_OPTION = 1
    }
}
