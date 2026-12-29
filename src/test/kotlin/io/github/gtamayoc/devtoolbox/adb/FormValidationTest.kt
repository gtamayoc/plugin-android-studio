package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.service.AdbPathResolver
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsConfigurable
import io.github.gtamayoc.devtoolbox.adb.ui.AddSavedDeviceDialog
import io.github.gtamayoc.devtoolbox.adb.ui.ConnectWifiDialog
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.JComponent

/** Diálogos y página de ajustes: un dato incorrecto se rechaza y cancelar no guarda nada. */
class FormValidationTest : AdbPlatformTestCase() {

    // ----------------- Página de ajustes -----------------

    fun testAddDeviceIsCancelledFromAnyDialog() {
        withSettings { page ->
            for (answers in listOf(arrayOf<String?>(null), arrayOf("192.168.1.50", null), arrayOf("192.168.1.50", "5555", null))) {
                dialogs.clear()
                answerInputs(*answers)
                clickButton(page, "Add Device...")
                assertEquals(answers.size, dialogs.size)
            }
        }
        assertTrue(state.savedDevices.isEmpty())
    }

    fun testAddDeviceRejectsInvalidValues() {
        answerDialogs { 0 }
        withSettings { page ->
            for (answers in listOf(arrayOf("192.168.1"), arrayOf("192.168.1.50", "70000"), arrayOf("192.168.1.50", "abc"))) {
                answerInputs(*answers)
                clickButton(page, "Add Device...")
            }
        }
        assertEquals(3, dialogs.count { it.startsWith("Invalid IPv4") || it.startsWith("The port must be") })
        assertTrue(state.savedDevices.isEmpty())
    }

    fun testAddDeviceUsesTheDefaultPortWhenItIsEmpty() {
        withSettings { page ->
            answerInputs(" 192.168.1.50 ", "", "Phone")
            clickButton(page, "Add Device...")
            assertEquals("Phone", table(page).getValueAt(0, 0))
        }
        assertEquals("Phone (192.168.1.50:5555)", state.savedDevices.single().displayName)
    }

    fun testSavedDevicesCanBeDeleted() {
        for (host in 1..3) state.saveDevice("10.0.0.$host")
        answerDialogs { 0 }
        withSettings { page ->
            table(page).setRowSelectionInterval(1, 1)
            clickButton(page, "Delete Selected")
            assertEquals(listOf("10.0.0.3", "10.0.0.1"), state.savedDevices.map { it.ip })

            clickButton(page, "Clear All")
            assertEquals(0, table(page).rowCount)
        }
        assertTrue(state.savedDevices.isEmpty())
    }

    fun testAdbPathIsValidOnlyIfItAnswers() {
        answerDialogs { 0 }
        respond = { ProcessOutput(0, "Android Debug Bridge version 1.0.41") }
        withSettings { page ->
            UIUtil.findComponentsOfType(page, TextFieldWithBrowseButton::class.java).single().text = "/sdk/adb"
            testPath(page)
            assertTrue(dialogs.single(), "/sdk/adb" in dialogs.single() && "version 1.0.41" in dialogs.single())
            assertEquals("/sdk/adb", commands().single().adb)
            assertEquals(listOf("version"), commands().single().args)

            for (answer in listOf(ProcessOutput(0, "I am another program"), ProcessOutput(1, "", "cannot execute"))) {
                respond = { answer }
                testPath(page)
                assertTrue(dialogs.last(), "does not work as adb" in dialogs.last())
            }
            respond = { throw IllegalStateException("not found") }
            testPath(page)
            assertTrue(dialogs.last(), "not found" in dialogs.last())
        }
        assertFalse(ranOnUiThread)
    }

    fun testInvalidCustomPathIsReportedOnce() {
        val resolver = AdbPathResolver()
        state.customAdbPath = "/missing/adb"
        repeat(3) { resolver.resolveAdbPath() }
        assertEquals(1, notifications.size)
        assertEquals(NotificationType.WARNING, notifications.single().type)
        assertTrue(notices().single(), "/missing/adb" in notices().single())

        val file = File.createTempFile("adb", ".exe").apply { deleteOnExit(); setExecutable(true) }
        state.customAdbPath = file.path
        assertEquals(file.path, resolver.resolveAdbPath())
        assertEquals(1, notifications.size)

        state.customAdbPath = "/missing/adb"
        resolver.resolveAdbPath()
        assertEquals("Si vuelve a fallar, se avisa de nuevo", 2, notifications.size)
    }

    // ----------------- Diálogo de conexión -----------------

    fun testSaveToListRejectsAnInvalidPort() {
        answerDialogs { 0 }
        val dialog = connectDialog()
        fillAddress(dialog, "192.168.1.50", "55x5")
        clickButton(root(dialog), "Save to List Only")
        assertTrue(dialogs.single(), "valid port number" in dialogs.single())
        assertTrue(state.savedDevices.isEmpty())

        fillAddress(dialog, "192.168.1.50", "40123")
        clickButton(root(dialog), "Save to List Only")
        assertEquals("192.168.1.50:40123", state.savedDevices.single().target)
        assertNoCommands()
    }

    fun testConnectOnlyWithValidData() {
        respond = { args -> ProcessOutput(0, "connected to ${args.last()}") }
        val dialog = connectDialog()
        fillAddress(dialog, "192.168.1.50", "0")
        clickButton(root(dialog), "OK")
        assertFalse(dialog.isOK)
        assertNoCommands()

        fillAddress(dialog, "192.168.1.50", "5555")
        waitUntil("El botón OK sigue desactivado") { dialog.isOKActionEnabled }
        clickButton(root(dialog), "OK")
        assertTrue(dialog.isOK)
        waitUntil("No se conectó") { commands().any { it.args == listOf("connect", WIFI_SERIAL) } }
    }

    fun testDoubleClickConnectsOnlyOnADevice() {
        respond = { args -> ProcessOutput(0, "connected to ${args.last()}") }
        state.saveDevice("192.168.1.50")
        val dialog = connectDialog()
        val table = UIUtil.findComponentsOfType(root(dialog), JBTable::class.java).single()
        table.setSize(400, 200)

        doubleClick(table, y = table.rowHeight * 3)
        assertFalse(dialog.isOK)
        assertNoCommands()

        doubleClick(table, y = table.rowHeight / 2)
        assertTrue(dialog.isOK)
        waitUntil("No se conectó") { commands().any { it.args == listOf("connect", WIFI_SERIAL) } }
    }

    fun testDeletingFromTheConnectionList() {
        state.saveDevice("10.0.0.1")
        state.saveDevice("10.0.0.2")
        val dialog = connectDialog()
        clickButton(root(dialog), "Delete Selected")
        assertEquals("10.0.0.1", state.savedDevices.single().ip)
    }

    fun testPairingNeedsSixDigitsAndSavesNothing() {
        for (invalid in listOf("48291", "4829134", "48291a", "")) assertFalse(invalid, pairWith(invalid).isOK)
        assertNoCommands()

        assertTrue(pairWith(" 482913 ").isOK)
        waitUntil("No se emparejó") { commands().any { it.args == listOf("pair", "192.168.1.50:37123", "482913") } }
        assertTrue(state.savedDevices.isEmpty())
    }

    private fun pairWith(code: String): DialogWrapper {
        val dialog = connectDialog()
        dialog.tabs.selectedIndex = 1
        val (ip, port, codeField) = fields(dialog).takeLast(3)
        ip.text = "192.168.1.50"
        port.text = "37123"
        codeField.text = code
        clickButton(root(dialog), "OK")
        return dialog
    }

    // ----------------- Diálogo de alta -----------------

    fun testAddSavedDeviceDialog() {
        val dialog = AddSavedDeviceDialog(project).also { Disposer.register(testRootDisposable, it.disposable) }
        val root = root(dialog.ipField)
        val (name, ip, port) = UIUtil.findComponentsOfType(root, JBTextField::class.java)
        val (autoReconnect, connectNow) = UIUtil.findComponentsOfType(root, JBCheckBox::class.java)
        name.text = "Phone"
        ip.text = "192.168.1.50"
        port.text = "70000"
        clickButton(root, "OK")
        assertTrue(state.savedDevices.isEmpty())

        port.text = "5555"
        waitUntil("El botón OK sigue desactivado") { dialog.isOKActionEnabled }
        autoReconnect.isSelected = true
        connectNow.isSelected = false
        clickButton(root, "OK")
        assertEquals("Phone ($WIFI_SERIAL)", state.savedDevices.single().displayName)
        assertTrue(state.savedDevices.single().autoReconnect)
        assertNoCommands()
    }

    private fun withSettings(test: (JComponent) -> Unit) {
        val configurable = AdbSettingsConfigurable()
        try {
            test(configurable.createComponent())
        } finally {
            configurable.disposeUIResources()
        }
    }

    private fun testPath(page: JComponent) {
        val before = dialogs.size
        clickButton(page, "Test ADB Path")
        waitUntil("No se mostró el resultado") { dialogs.size > before }
    }

    private fun table(page: JComponent) = UIUtil.findComponentsOfType(page, JBTable::class.java).single()

    private fun connectDialog() = ConnectWifiDialog(project).also { Disposer.register(testRootDisposable, it.disposable) }

    /** Panel que contiene todo el diálogo: sin pantalla, `DialogWrapper` no da acceso a él. */
    private fun root(component: JComponent): JComponent =
        generateSequence(component) { it.parent as? JComponent }.last()

    private fun root(dialog: DialogWrapper): JComponent = root((dialog as ConnectWifiDialog).tabs)

    private fun fields(dialog: ConnectWifiDialog) = UIUtil.findComponentsOfType(root(dialog), JBTextField::class.java)

    private fun fillAddress(dialog: ConnectWifiDialog, ip: String, port: String) {
        fields(dialog)[1].text = ip
        fields(dialog)[2].text = port
    }

    private fun doubleClick(table: JBTable, y: Int) {
        val event = MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0, 5, y, 2, false, MouseEvent.BUTTON1)
        table.mouseListeners.forEach { it.mouseClicked(event) }
    }
}
