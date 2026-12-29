package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.TestActionEvent
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.actions.DisconnectDeviceAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyBackAction
import io.github.gtamayoc.devtoolbox.adb.service.AdbStartupActivity
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsConfigurable
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import kotlinx.coroutines.runBlocking
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel

class PollingTest : AdbPlatformTestCase() {

    private val devices get() = DeviceManagerService.instance

    fun testPollingIsActiveOnlyWhileAPanelIsVisible() {
        val firstProject = Any()
        val secondProject = Any()
        assertFalse(devices.isPolling)

        devices.setPanelVisible(firstProject, true)
        assertTrue(devices.isPolling)
        waitUntil("La lista no se actualizó al mostrar la ventana") { deviceQueries() == 1 }

        devices.setPanelVisible(secondProject, true)
        devices.setPanelVisible(firstProject, false)
        assertTrue("Queda una ventana visible en el segundo proyecto", devices.isPolling)

        devices.setPanelVisible(secondProject, false)
        assertFalse(devices.isPolling)
    }

    fun testPollingRepeatsTheQuery() {
        state.pollingIntervalSeconds = AdbSettingsState.MIN_POLLING_SECONDS
        devices.setPanelVisible(this, true)

        waitUntil("El sondeo no repitió la consulta") { deviceQueries() >= 2 }
    }

    fun testPanelStartsAndStopsPolling() {
        val panel = AdbToolsPanel(project)
        assertFalse(devices.isPolling)
        assertEquals("Crear el panel no debe consultar los dispositivos", 0, deviceQueries())

        panel.visibilityChanged(true)
        assertTrue(devices.isPolling)

        Disposer.dispose(panel)
        assertFalse(devices.isPolling)
    }

    fun testNewIntervalIsAppliedWithoutRestart() {
        devices.setPanelVisible(this, true)
        assertEquals(AdbSettingsState.DEFAULT_POLLING_SECONDS.toLong(), devices.pollingSeconds)

        withSpinner { configurable, spinner ->
            spinner.value = 20
            assertTrue(configurable.isModified)
            configurable.apply()
            assertFalse(configurable.isModified)
        }

        assertEquals(20, state.pollingIntervalSeconds)
        assertEquals(20L, devices.pollingSeconds)
    }

    fun testNewIntervalDoesNotStartPollingWithoutAVisiblePanel() {
        withSpinner { configurable, spinner ->
            spinner.value = 20
            configurable.apply()
        }
        assertFalse(devices.isPolling)
    }

    fun testSpinnerMinimumMatchesRealMinimum() {
        state.pollingIntervalSeconds = 1

        withSpinner { configurable, spinner ->
            assertEquals(AdbSettingsState.MIN_POLLING_SECONDS, (spinner.model as SpinnerNumberModel).minimum)
            assertEquals(AdbSettingsState.MIN_POLLING_SECONDS, spinner.value)
            assertFalse(configurable.isModified)
        }
    }

    fun testActionQueriesDevicesWhenThereIsNoPolling() {
        respond = { devicesOutput(SERIAL, WIFI_SERIAL) }
        await(devices.refreshDevices())
        devices.setSelectedDevice(WIFI_SERIAL)

        assertEquals(WIFI_SERIAL, await(devices.findActiveDevice())?.serial)
        assertEquals(2, deviceQueries())

        respond = { devicesOutput(SERIAL) }
        assertEquals("El elegido ya no está", SERIAL, await(devices.findActiveDevice())?.serial)
    }

    fun testActionUsesTheListWhilePolling() {
        respond = { devicesOutput(SERIAL) }
        devices.setPanelVisible(this, true)
        waitUntil("No se actualizó la lista") { devices.devices.isNotEmpty() }
        val queries = deviceQueries()

        assertEquals(SERIAL, await(devices.findActiveDevice())?.serial)
        assertEquals(queries, deviceQueries())
    }

    /** Arrancar el servidor puede tardar varios segundos: la consulta no debe rendirse antes. */
    fun testActionExplainsWhyDevicesCouldNotBeListed() {
        respond = { ProcessOutput(1, "", "adb.exe: cannot connect to daemon") }
        answerDialogs { 0 }

        perform(KeyBackAction())

        waitUntil("No se mostró el aviso") { dialogs.isNotEmpty() }
        assertTrue(dialogs.single(), "cannot connect to daemon" in dialogs.single())
    }

    fun testMenuNamesTheDeviceOnlyWhileTheListIsCurrent() {
        respond = { devicesOutput(WIFI_SERIAL) }
        await(devices.refreshDevices())
        assertEquals("Disconnect Current Device", disconnectText())

        devices.setPanelVisible(this, true)
        assertEquals("Disconnect $WIFI_SERIAL", disconnectText())
    }

    fun testOpeningAProjectOnlyUsesAdbToReconnect() {
        runBlocking { AdbStartupActivity().execute(project) }
        assertEquals(0, deviceQueries())
        assertTrue(commands().isEmpty())

        respond = { args -> ProcessOutput(0, if (args.first() == "connect") "connected to $WIFI_SERIAL" else "") }
        state.saveDevice("192.168.1.50", 5555, "Phone", autoReconnect = true)
        runBlocking { AdbStartupActivity().execute(project) }
        waitUntil("No se reconectó el dispositivo") { commands().any { it.args == listOf("connect", WIFI_SERIAL) } }
    }

    private fun disconnectText(): String? {
        val action = DisconnectDeviceAction()
        val event = TestActionEvent.createTestEvent(action)
        action.update(event)
        return event.presentation.text
    }

    private fun withSpinner(test: (AdbSettingsConfigurable, JSpinner) -> Unit) {
        val configurable = AdbSettingsConfigurable()
        try {
            val component = configurable.createComponent()
            test(configurable, UIUtil.findComponentsOfType(component, JSpinner::class.java).single())
        } finally {
            configurable.disposeUIResources()
        }
    }
}
