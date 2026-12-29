package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.TestActionEvent
import io.github.gtamayoc.devtoolbox.adb.actions.AdbQuickMenuAction
import io.github.gtamayoc.devtoolbox.adb.actions.AddSavedDeviceAction
import io.github.gtamayoc.devtoolbox.adb.actions.AutoConnectUsbWifiAction
import io.github.gtamayoc.devtoolbox.adb.actions.ClearAppDataAction
import io.github.gtamayoc.devtoolbox.adb.actions.ClearAppDataAndRestartAction
import io.github.gtamayoc.devtoolbox.adb.actions.ClearDataAndRestartWithDebuggerAction
import io.github.gtamayoc.devtoolbox.adb.actions.ConnectWifiAction
import io.github.gtamayoc.devtoolbox.adb.actions.DisconnectDeviceAction
import io.github.gtamayoc.devtoolbox.adb.actions.KillAppAction
import io.github.gtamayoc.devtoolbox.adb.actions.ReconnectSavedDevicesAction
import io.github.gtamayoc.devtoolbox.adb.actions.RestartAppAction
import io.github.gtamayoc.devtoolbox.adb.actions.RestartAppWithDebuggerAction
import io.github.gtamayoc.devtoolbox.adb.actions.StartAppAction
import io.github.gtamayoc.devtoolbox.adb.actions.StartAppWithDebuggerAction
import io.github.gtamayoc.devtoolbox.adb.actions.UnhideDevicesAction
import io.github.gtamayoc.devtoolbox.adb.actions.UninstallAppAction
import io.github.gtamayoc.devtoolbox.adb.actions.resolveActiveProject
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AddSavedDeviceDialog
import io.github.gtamayoc.devtoolbox.adb.ui.ConnectWifiDialog
import javax.swing.JPanel

/** Acciones de menú que no tienen un test propio junto a su servicio. */
class MenuActionsTest : AdbPlatformTestCase() {

    fun testAppActionsRunTheirStepsOnTheProjectPackage() {
        val stop = "am force-stop $PACKAGE"
        val clear = "pm clear $PACKAGE"
        val start = "am start -W -n '$PACKAGE/.MainActivity'"
        val debug = "am start -D -n '$PACKAGE/.MainActivity'"
        val steps = mapOf(
            StartAppAction() to listOf(start),
            RestartAppAction() to listOf(stop, start),
            KillAppAction() to listOf(stop),
            ClearAppDataAction() to listOf(clear),
            ClearAppDataAndRestartAction() to listOf(clear, start),
            StartAppWithDebuggerAction() to listOf(debug),
            RestartAppWithDebuggerAction() to listOf(stop, debug),
            ClearDataAndRestartWithDebuggerAction() to listOf(clear, debug)
        )
        device(PACKAGE)
        AppActionService.instance.setProjectPackage(project, PACKAGE)

        for ((action, expected) in steps) {
            val before = appSteps().size
            perform(action)
            waitUntil("${action.javaClass.simpleName}: ${appSteps().drop(before)}") { appSteps().drop(before) == expected }
        }
    }

    fun testUninstallAsksFirst() {
        device(PACKAGE)
        AppActionService.instance.setProjectPackage(project, PACKAGE)
        answerDialogs { Messages.YES }

        perform(UninstallAppAction())

        waitUntil("No se desinstaló la app") { commands().any { it.args == listOf("-s", SERIAL, "uninstall", PACKAGE) } }
        assertEquals("Uninstall $PACKAGE on $SERIAL?", dialogs.single())
    }

    fun testMissingPackageIsExplained() {
        device()
        answerDialogs { 0 }

        perform(KillAppAction())

        waitUntil("No se avisó") { dialogs.isNotEmpty() }
        assertTrue(dialogs.single(), "No target Android application package detected" in dialogs.single())
        assertTrue(appSteps().isEmpty())
    }

    // ----------------- Dispositivos -----------------

    fun testUsbDeviceIsSwitchedToWifi() {
        device { if ("ip -f inet" in it) ProcessOutput(0, "inet 192.168.1.50/24 scope global wlan0") else null }

        perform(AutoConnectUsbWifiAction())

        waitUntil("No se cambió a TCP/IP") { commands().any { it.args == listOf("-s", SERIAL, "tcpip", "5555") } }
        waitUntil("No se conectó") { commands().any { it.args == listOf("connect", WIFI_SERIAL) } }
    }

    fun testSavedDevicesAreReconnected() {
        state.saveDevice("192.168.1.50")
        perform(ReconnectSavedDevicesAction())
        waitUntil("No se reconectó") { commands().any { it.args == listOf("connect", WIFI_SERIAL) } }
    }

    fun testDeviceIsHiddenAndRestored() {
        device()
        perform(DisconnectDeviceAction())
        waitUntil("No se ocultó el dispositivo") { state.isDeviceIgnored(SERIAL) }

        val unhide = UnhideDevicesAction()
        assertEquals("Clear Hidden Devices (1)", updated(unhide).text)
        assertTrue(updated(unhide).isEnabled)
        perform(unhide)
        assertTrue(state.ignoredDevices.isEmpty())
        assertFalse(updated(unhide).isEnabled)
    }

    fun testDisconnectingWithoutDevicesIsExplained() {
        respond = { devicesOutput() }
        answerDialogs { 0 }
        perform(DisconnectDeviceAction())
        waitUntil("No se avisó") { "No active device to disconnect." in dialogs }
    }

    /** En un menú, `_` marca un atajo de teclado y desaparece del texto. */
    fun testWirelessNamesAreShownComplete() {
        val serial = "adb-R58M123-vWgJpq._adb-tls-connect._tcp"
        respond = { devicesOutput(serial) }
        val devices = DeviceManagerService.instance
        devices.setPanelVisible(this, true)
        waitUntil("No se actualizó la lista") { devices.selectedDevice != null }

        assertEquals("Disconnect $serial", updated(DisconnectDeviceAction()).text)
        devices.setPanelVisible(this, false)
    }

    // ----------------- Diálogos, menú rápido y proyecto -----------------

    fun testConnectionDialogs() {
        assertTrue(dialogOpenedBy { perform(ConnectWifiAction()) } is ConnectWifiDialog)
        assertTrue(dialogOpenedBy { perform(AddSavedDeviceAction()) } is AddSavedDeviceDialog)
    }

    fun testQuickMenuRunsTheChosenAction() {
        device(PACKAGE)
        AppActionService.instance.setProjectPackage(project, PACKAGE)
        val context = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, project)
            .add(PlatformCoreDataKeys.CONTEXT_COMPONENT, JPanel())
            .build()

        val menu = AdbQuickMenuAction().createPopup(context).also { Disposer.register(testRootDisposable, it) }

        assertTrue(menu.texts().toString(), menu.texts().containsAll(listOf("ADB Uninstall App", "ADB Grant Permissions", "Restart ADB Server")))
        menu.choose("ADB Kill App")
        waitUntil("No se detuvo la app") { appSteps() == listOf("am force-stop $PACKAGE") }
    }

    fun testOnlyOpenProjectIsUsedWithoutAContext() {
        val action = KillAppAction()
        assertEquals(project, resolveActiveProject(TestActionEvent.createTestEvent(action, DataContext.EMPTY_CONTEXT)))
    }

    private fun updated(action: AnAction) =
        TestActionEvent.createTestEvent(action, SimpleDataContext.getProjectContext(project)).also(action::update).presentation

    private fun appSteps() = shellCommands().filter { command -> STEPS.any(command::startsWith) }

    private companion object {
        val STEPS = listOf("am start", "am force-stop", "pm clear")
    }
}
