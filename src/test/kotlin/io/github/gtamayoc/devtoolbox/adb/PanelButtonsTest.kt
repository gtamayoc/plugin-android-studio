package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.fileChooser.FileChooserDialog
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.impl.FileChooserFactoryImpl
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import com.intellij.testFramework.replaceService
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.actions.InspectFocusedAppAction
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import io.github.gtamayoc.devtoolbox.adb.ui.AddSavedDeviceDialog
import io.github.gtamayoc.devtoolbox.adb.ui.ConnectWifiDialog
import java.awt.Component
import java.awt.event.FocusEvent
import java.io.File
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JScrollBar
import javax.swing.border.TitledBorder

/** Botones y menús del panel que no tienen un test propio junto a su servicio. */
class PanelButtonsTest : AdbPlatformTestCase() {

    private val devices get() = DeviceManagerService.instance

    // ----------------- App -----------------

    fun testAppButtonsUseTheTypedPackage() {
        device(PACKAGE)
        val panel = panel()
        packageField(panel).text = " $PACKAGE "
        val start = "am start -W -n '$PACKAGE/.MainActivity'"
        val steps = mapOf(
            "Start App" to listOf(start),
            "Restart App" to listOf("am force-stop $PACKAGE", start),
            "Kill App" to listOf("am force-stop $PACKAGE"),
            "Clear Data" to listOf("pm clear $PACKAGE"),
            "Clear & Restart" to listOf("pm clear $PACKAGE", start)
        )

        for ((button, expected) in steps) {
            val before = appSteps().size
            clickButton(panel, button)
            waitUntil("$button: ${appSteps().drop(before)}") { appSteps().drop(before) == expected }
        }
        assertEquals(PACKAGE, savedPackage())
    }

    fun testAppButtonsExplainWhatIsMissing() {
        answerDialogs { 0 }
        respond = { devicesOutput() }
        clickButton(panel(), "Start App")
        assertEquals("Please select an online device in the table.", dialogs.single())

        device()
        clickButton(panel(), "Start App")
        waitUntil("No se pidió el paquete") { "Please specify the target package name." in dialogs }
        assertTrue(appSteps().isEmpty())
    }

    /** El campo puede mostrar un paquete que todavía no se ha guardado: los menús no deben usar el anterior. */
    fun testPanelMenusUseThePackageShown() {
        device("com.other.app", PACKAGE)
        AppActionService.instance.setProjectPackage(project, "com.other.app")
        val panel = panel()
        packageField(panel).text = PACKAGE

        menuOpenedBy { clickButton(panel, "Debugger \u25BE") }.choose("ADB Clear App Data and Restart App With Debugger")

        waitUntil("No se reinició la app") { appSteps().any { "am start" in it } }
        assertEquals(listOf("pm clear $PACKAGE", "am start -D -n '$PACKAGE/.MainActivity'"), appSteps())
        assertEquals(PACKAGE, savedPackage())
    }

    fun testPanelMenusRejectAnInvalidPackage() {
        device("com.other.app")
        AppActionService.instance.setProjectPackage(project, "com.other.app")
        val panel = panel()
        packageField(panel).text = "com.example.app;reboot"

        menuOpenedBy { clickButton(panel, "Permissions \u25BE") }.choose("ADB Revoke Permissions")

        waitUntil("No se avisó") { notices().isNotEmpty() }
        assertTrue(notices().single(), "com.example.app;reboot" in notices().single())
        assertNoCommands()
        assertEquals("com.example.app;reboot", packageField(panel).text)
    }

    /** El menú «Tools» y el atajo usan el paquete guardado: debe ser el que se ve en el panel. */
    fun testTypedPackageIsSavedWhenLeavingTheField() {
        val field = packageField(panel())
        field.text = " $PACKAGE "
        field.focusListeners.forEach { it.focusLost(FocusEvent(field, FocusEvent.FOCUS_LOST)) }
        assertEquals(PACKAGE, savedPackage())

        field.text = "not valid"
        field.focusListeners.forEach { it.focusLost(FocusEvent(field, FocusEvent.FOCUS_LOST)) }
        assertEquals(PACKAGE, savedPackage())
    }

    fun testPackageChosenFromAMenuIsShownInThePanel() {
        device { if ("dumpsys window" in it) ProcessOutput(0, "mCurrentFocus=Window{1a u0 com.focused.app/.Main}") else null }
        AppActionService.instance.setProjectPackage(project, PACKAGE)
        answerDialogs { 0 }
        val panel = panel()
        waitUntil("No se mostró el paquete guardado") { packageField(panel).text == PACKAGE }

        perform(InspectFocusedAppAction())

        waitUntil("El panel muestra ${packageField(panel).text}") { packageField(panel).text == "com.focused.app" }
        assertTrue("com.focused.app" in dialogs.single())
    }

    fun testDetectReadsTheProjectAndPrefersTheInstalledVariant() {
        device("$PACKAGE.debug")
        val panel = panel()
        answerDialogs { 0 }
        clickButton(panel, "Detect")
        waitUntil("No se avisó") { dialogs.any { "Could not auto-detect package" in it } }

        val module = File(project.basePath!!, "app").apply { mkdirs() }
        try {
            module.resolve("build.gradle").writeText("""android { defaultConfig { applicationId "$PACKAGE" } }""")
            clickButton(panel, "Detect")
            waitUntil("No se detectó el paquete") { notices().any { "Detected target app package: $PACKAGE.debug" in it } }
            assertEquals("$PACKAGE.debug", packageField(panel).text)
            assertEquals("$PACKAGE.debug", savedPackage())
        } finally {
            module.deleteRecursively()
        }
    }

    fun testActionMenus() {
        device(PACKAGE)
        val panel = panel()
        val menus = mapOf(
            "Debugger \u25BE" to 3,
            "Permissions \u25BE" to 3,
            "Keys \u25BE" to 6,
            "System \u25BE" to 11
        )
        for ((button, size) in menus) {
            val texts = menuOpenedBy { clickButton(panel, button) }.texts()
            assertEquals(texts.toString(), size, texts.size)
        }

        menuOpenedBy { clickButton(panel, "Keys \u25BE") }.choose("Press Home Button")
        waitUntil("No se envió la tecla") { "input keyevent 3" in shellCommands() }
    }

    fun testChosenApkIsInstalledOnTheSelectedDevice() {
        val apk = LightVirtualFile("app-debug.apk")
        val chooser = object : FileChooserDialog {
            override fun choose(toSelect: VirtualFile?, project: Project?): Array<VirtualFile> = arrayOf(apk)
            override fun choose(project: Project?, vararg toSelect: VirtualFile?): Array<VirtualFile> = arrayOf(apk)
        }
        ApplicationManager.getApplication().replaceService(FileChooserFactory::class.java, object : FileChooserFactoryImpl() {
            override fun createFileChooser(descriptor: FileChooserDescriptor, project: Project?, parent: Component?) = chooser
        }, testRootDisposable)
        device()

        clickButton(panel(), "Install APK...")

        waitUntil("No se instaló el APK") { commands().any { it.args == listOf("-s", SERIAL, "install", "-r", "-t", "-g", apk.path) } }
    }

    // ----------------- Dispositivos -----------------

    fun testUsbDeviceIsHiddenAndRestored() {
        device()
        val panel = panel()
        panel.visibilityChanged(true)
        val unhide = UIUtil.findComponentsOfType(panel, JButton::class.java).single { it.text.orEmpty().startsWith("Unhide Devices") }
        assertFalse(unhide.isVisible)
        answerDialogs { HIDE_OPTION }

        clickButton(panel, "Disconnect / Remove")
        waitUntil("El botón no aparece") { unhide.isVisible && unhide.text == "Unhide Devices (1)" }
        assertTrue(devices.devices.isEmpty())

        unhide.doClick()
        waitUntil("El dispositivo no volvió") { !unhide.isVisible && devices.devices.size == 1 }

        answerDialogs { CLOSED }
        clickButton(panel, "Disconnect / Remove")
        assertTrue("Cerrar el diálogo no oculta nada", state.ignoredDevices.isEmpty())
    }

    fun testWifiDeviceIsDisconnected() {
        respond = { devicesOutput(WIFI_SERIAL) }
        clickButton(panel(), "Disconnect / Remove")
        waitUntil("No se desconectó") { commands().any { it.args == listOf("disconnect", WIFI_SERIAL) } }
    }

    fun testDisconnectNeedsASelectedDevice() {
        respond = { devicesOutput() }
        answerDialogs { 0 }
        clickButton(panel(), "Disconnect / Remove")
        assertEquals("Please select a device in the table.", dialogs.single())
    }

    fun testRefreshAndRestartButtons() {
        device()
        val panel = panel()
        val before = deviceQueries()
        clickButton(panel, "Refresh device list")
        waitUntil("No se actualizó la lista") { deviceQueries() > before }

        clickButton(panel, "Restart Server")
        waitUntil("No se reinició el servidor") { commands().map { it.args } == listOf(listOf("kill-server"), listOf("start-server")) }
    }

    // ----------------- Dispositivos guardados -----------------

    fun testConnectionDialogs() {
        val panel = panel()
        assertTrue(dialogOpenedBy { clickButton(panel, "Connect Wi-Fi...") } is ConnectWifiDialog)
        assertTrue(dialogOpenedBy { clickButton(panel, "Add new device to saved Wi-Fi catalog") } is AddSavedDeviceDialog)
    }

    fun testSavedDeviceIsDeletedOnlyIfConfirmed() {
        val panel = panel()
        answerDialogs { 0 }
        clickButton(panel, DELETE)
        assertEquals("No saved wireless devices found to delete.", dialogs.single())

        state.saveDevice("192.168.1.50", name = "Pixel_7_Pro")
        state.saveDevice("192.168.1.60")
        val menu = { menuOpenedBy { clickButton(panel, DELETE) } }
        assertEquals(listOf("Delete 192.168.1.60:5555", "Delete Pixel_7_Pro ($WIFI_SERIAL)"), menu().texts())

        answerDialogs { Messages.NO }
        menu().choose("Delete Pixel_7_Pro ($WIFI_SERIAL)")
        assertEquals(2, state.savedDevices.size)

        answerDialogs { Messages.YES }
        menu().choose("Delete Pixel_7_Pro ($WIFI_SERIAL)")
        assertEquals("192.168.1.60", state.savedDevices.single().ip)
    }

    fun testSavedConnectionsMenu() {
        respond = { args -> ProcessOutput(0, if (args.first() == "connect") "connected to ${args.last()}" else "") }
        val panel = panel()
        val menu = { menuOpenedBy { clickButton(panel, "Saved Connections \u25BE") } }
        val fixed = listOf("Add New Saved Device...", "Delete Saved Device...")
        val manage = "Manage Connections in Dialog..."
        assertEquals(fixed + manage, menu().texts())
        assertEquals("No saved connections found", menu().headerOf(manage))

        state.saveDevice("192.168.1.60")
        state.saveDevice("192.168.1.50", name = "Pixel_7", autoReconnect = true)
        val phone = "Pixel_7 ($WIFI_SERIAL) [Auto]"
        assertEquals(fixed + phone + "192.168.1.60:5555" + "Reconnect All Saved (2)" + manage, menu().texts())
        assertNull(menu().headerOf(manage))

        menu().choose(phone)
        waitUntil("No se conectó") { commands().map { it.args } == listOf(listOf("connect", WIFI_SERIAL)) }
        menu().choose("Reconnect All Saved (2)")
        waitUntil("No se reconectaron") { commands().size == 3 }

        val opened = menu()
        assertTrue(dialogOpenedBy { opened.choose(manage) } is ConnectWifiDialog)
        assertTrue(dialogOpenedBy { opened.choose(fixed[0]) } is AddSavedDeviceDialog)
        assertEquals(2, menuOpenedBy { opened.choose(fixed[1]) }.texts().size)
    }

    // ----------------- Aspecto -----------------

    /** Al estrechar la ventana, los botones que no caben pasan a otra línea: ninguno queda cortado ni oculto. */
    fun testEveryButtonIsVisibleInANarrowWindow() {
        val panel = panel()
        for (width in listOf(1200, 860, 420)) {
            layOut(panel, width, height = 900)
            val cut = UIUtil.findComponentsOfType(panel, JButton::class.java)
                .filter { it.isVisible && it.parent !is JScrollBar }
                .filter { it.visibleRect.size != it.size || it.width < it.preferredSize.width || it.height < it.preferredSize.height }
                .map { it.text.orEmpty().ifEmpty { it.toolTipText } }
            assertEquals("Con $width px", emptyList<String>(), cut)
            assertTrue("Con $width px", UIUtil.findComponentsOfType(panel, JBScrollPane::class.java).first().height >= 105)
        }
    }

    /** El borde del IDE cambia un `&` del título por un símbolo ilegible. */
    fun testSectionTitlesAreShownInFull() {
        val titles = UIUtil.uiTraverser(panel()).filter(JComponent::class.java).mapNotNull { (it.border as? TitledBorder)?.title }.toList()
        assertEquals(listOf("Connected Devices", "App Actions and Tools", "Output Console"), titles)
    }

    /** Sin una ventana real, el cambio de ancho no avisa a las filas: se repite el cálculo hasta que se estabiliza. */
    private fun layOut(panel: AdbToolsPanel, width: Int, height: Int) {
        panel.setSize(width, height)
        repeat(4) {
            val all = UIUtil.uiTraverser(panel).toList()
            all.forEach { it.invalidate() }
            all.forEach { it.doLayout() }
        }
    }

    private fun panel(): AdbToolsPanel {
        await(devices.refreshDevices())
        return AdbToolsPanel(project).also { Disposer.register(testRootDisposable, it) }
    }

    private fun packageField(panel: AdbToolsPanel) = UIUtil.findComponentsOfType(panel, JBTextField::class.java).first()

    private fun appSteps() = shellCommands().filter { command -> STEPS.any(command::startsWith) }

    private companion object {
        val STEPS = listOf("am start", "am force-stop", "pm clear")
        const val DELETE = "Delete a device from saved Wi-Fi catalog"

        /** Posición de «Hide from List» en el diálogo de un dispositivo USB. */
        const val HIDE_OPTION = 0
    }
}
