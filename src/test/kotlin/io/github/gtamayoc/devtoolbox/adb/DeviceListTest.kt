package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.util.Disposer
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceStateListener
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class DeviceListTest : AdbPlatformTestCase() {

    private val devices get() = DeviceManagerService.instance

    fun testListIsNeverSeenEmptyDuringRefresh() {
        respond = { devicesOutput(SERIAL, WIFI_SERIAL) }
        await(devices.refreshDevices())

        var running = true
        var sawPartialList = false
        val reader = thread { while (running) if (devices.devices.size != 2) sawPartialList = true }
        repeat(200) { await(devices.refreshDevices()) }
        running = false
        reader.join()

        assertFalse(sawPartialList)
    }

    /** La consulta en curso pudo empezar antes de ocultar o desconectar un dispositivo. */
    fun testRequestsDuringARefreshRunOneMoreQuery() {
        val firstQueryStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        respond = {
            firstQueryStarted.countDown()
            release.await(10, TimeUnit.SECONDS)
            devicesOutput(SERIAL)
        }

        val first = devices.refreshDevices()
        assertTrue(firstQueryStarted.await(10, TimeUnit.SECONDS))
        val second = devices.refreshDevices()
        val third = devices.refreshDevices()
        assertSame(second, third)
        release.countDown()

        assertTrue(await(first))
        assertTrue(await(second))
        assertEquals(2, deviceQueries())
    }

    fun testFailedQueryKeepsTheListAndIsReported() {
        var updates = 0
        project.messageBus.connect(testRootDisposable).subscribe(DeviceStateListener.TOPIC, object : DeviceStateListener {
            override fun onDevicesUpdated(devices: List<io.github.gtamayoc.devtoolbox.adb.model.AdbDevice>) {
                updates++
            }
        })
        respond = { devicesOutput(SERIAL) }
        await(devices.refreshDevices())
        assertNull(devices.lastError)

        respond = { ProcessOutput(1, "", "cannot connect to daemon") }
        assertFalse(await(devices.refreshDevices()))

        assertEquals(SERIAL, devices.devices.single().serial)
        assertEquals("cannot connect to daemon", devices.lastError)
        assertEquals(2, updates)
    }

    fun testSelectionIsKeptWhileTheDeviceIsConnected() {
        respond = { devicesOutput(SERIAL, WIFI_SERIAL) }
        await(devices.refreshDevices())
        assertEquals(SERIAL, devices.selectedDevice?.serial)
        devices.setSelectedDevice(WIFI_SERIAL)

        await(devices.refreshDevices())
        assertEquals(WIFI_SERIAL, devices.selectedDevice?.serial)

        respond = { devicesOutput(SERIAL) }
        await(devices.refreshDevices())
        assertEquals(SERIAL, devices.selectedDevice?.serial)
    }

    fun testWifiDeviceIsDisconnectedAndUsbDeviceIsHidden() {
        val mdnsSerial = "adb-ABC (2)._adb-tls-connect._tcp"
        respond = { devicesOutput(SERIAL, mdnsSerial) }

        assertTrue(await(devices.disconnectOrRemoveDevice(mdnsSerial, project)))
        assertEquals(listOf("disconnect", mdnsSerial), commands().single().args)
        assertFalse(state.isDeviceIgnored(mdnsSerial))

        assertTrue(await(devices.disconnectOrRemoveDevice(SERIAL, project)))
        assertTrue(state.isDeviceIgnored(SERIAL))
        waitUntil("El dispositivo oculto sigue en la lista") { devices.devices.none { it.serial == SERIAL } }

        devices.unhideAllDevices()
        waitUntil("El dispositivo no volvió a la lista") { devices.devices.any { it.serial == SERIAL } }
    }

    fun testTableIsOnlyRebuiltWhenTheListChanges() {
        respond = { devicesOutput(SERIAL, WIFI_SERIAL) }
        val panel = AdbToolsPanel(project)
        Disposer.register(testRootDisposable, panel)
        val table = UIUtil.findComponentsOfType(panel, JBTable::class.java).single()
        panel.visibilityChanged(true)
        waitUntil("La tabla no muestra los dispositivos") { table.rowCount == 2 }

        var tableChanges = 0
        table.model.addTableModelListener { tableChanges++ }
        devices.setSelectedDevice(WIFI_SERIAL)
        await(devices.refreshDevices())
        waitUntil("La tabla no siguió a la selección") { table.selectedRow == 1 }
        assertEquals(0, tableChanges)

        respond = { devicesOutput(WIFI_SERIAL) }
        await(devices.refreshDevices())
        waitUntil("La tabla no se actualizó") { table.rowCount == 1 }
        assertEquals(WIFI_SERIAL, table.getValueAt(0, 1))
    }
}
