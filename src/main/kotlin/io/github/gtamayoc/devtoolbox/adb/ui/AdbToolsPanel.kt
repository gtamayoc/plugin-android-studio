package io.github.gtamayoc.devtoolbox.adb.ui

import io.github.gtamayoc.devtoolbox.adb.actions.AppMemoryInfoAction
import io.github.gtamayoc.devtoolbox.adb.actions.ClearDataAndRestartWithDebuggerAction
import io.github.gtamayoc.devtoolbox.adb.actions.DisableMobileDataAction
import io.github.gtamayoc.devtoolbox.adb.actions.DisableWifiAction
import io.github.gtamayoc.devtoolbox.adb.actions.EnableMobileDataAction
import io.github.gtamayoc.devtoolbox.adb.actions.EnableWifiAction
import io.github.gtamayoc.devtoolbox.adb.actions.ExtractApkAction
import io.github.gtamayoc.devtoolbox.adb.actions.GrantPermissionsAction
import io.github.gtamayoc.devtoolbox.adb.actions.InspectFocusedAppAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyAppSwitchAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyBackAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyHomeAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyPowerAction
import io.github.gtamayoc.devtoolbox.adb.actions.KeyWakeUnlockAction
import io.github.gtamayoc.devtoolbox.adb.actions.OpenAppSettingsAction
import io.github.gtamayoc.devtoolbox.adb.actions.ResetScreenAction
import io.github.gtamayoc.devtoolbox.adb.actions.RestartAppWithDebuggerAction
import io.github.gtamayoc.devtoolbox.adb.actions.RevokePermissionsAction
import io.github.gtamayoc.devtoolbox.adb.actions.RevokePermissionsAndRestartAction
import io.github.gtamayoc.devtoolbox.adb.actions.SendTextInputAction
import io.github.gtamayoc.devtoolbox.adb.actions.StartAppWithDebuggerAction
import io.github.gtamayoc.devtoolbox.adb.actions.TARGET_PACKAGE
import io.github.gtamayoc.devtoolbox.adb.actions.ToggleAirplaneModeAction
import io.github.gtamayoc.devtoolbox.adb.actions.ToggleFastAnimationsAction
import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbLogListener
import io.github.gtamayoc.devtoolbox.adb.service.AdbNotificationService
import io.github.gtamayoc.devtoolbox.adb.service.AdbServerManager
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceStateListener
import io.github.gtamayoc.devtoolbox.adb.service.DeviceSystemService
import io.github.gtamayoc.devtoolbox.adb.service.ProjectPackageListener
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.service.confirm
import io.github.gtamayoc.devtoolbox.adb.service.thenOnUiThread
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.settings.SavedWirelessDevice
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.IdeBorderFactory
import com.intellij.ui.JBColor
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.WrapLayout
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.HierarchyEvent
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.ListSelectionModel
import javax.swing.table.DefaultTableModel

class AdbToolsPanel(private val project: Project) : JPanel(BorderLayout()), Disposable, AdbLogListener, DeviceStateListener {

    private val deviceTableModel = object : DefaultTableModel(
        arrayOf("Model / Name", "Serial", "Type", "Status"), 0
    ) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }

    private val deviceTable = JBTable(deviceTableModel).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        rowHeight = 24
        emptyText.text = "No devices. Turn on USB or wireless debugging on the device."
    }

    /** Dispositivos que muestra la tabla: solo se reconstruye si cambian. */
    private var shownDevices: List<AdbDevice> = emptyList()

    private val packageField = JBTextField(20).apply {
        // El menú «Tools» y el atajo usan el paquete guardado: debe ser el que se ve aquí.
        addFocusListener(object : FocusAdapter() {
            override fun focusLost(e: FocusEvent) = AppActionService.instance.setProjectPackage(project, text)
        })
    }
    private var lastAutoDetectSerial: String? = null
    private val consoleTextArea = JBTextArea().apply {
        isEditable = false
        background = JBColor(Color(0x2B, 0x2B, 0x2B), Color(0x23, 0x25, 0x25))
        foreground = JBColor(Color(0xBB, 0xC0, 0xC4), Color(0xBB, 0xC0, 0xC4))
        font = JBUI.Fonts.create("JetBrains Mono", 12)
    }

    private val console = LogConsole(consoleTextArea, AdbCommandExecutor.MAX_LOG_ENTRIES)

    @Volatile
    private var disposed = false

    private val serverStatusLabel = JBLabel("ADB Server: Checking...").apply {
        font = JBUI.Fonts.label().deriveFont(12f)
        border = JBUI.Borders.emptyRight(8)
    }

    private val unhideDevicesBtn = JButton("Unhide Devices", AllIcons.Actions.Show)

    init {
        layout = BorderLayout()
        border = JBUI.Borders.empty(4)

        // Top toolbar
        val topToolbar = createTopToolbar()

        // Device section & App actions
        val mainControlsPanel = JPanel(BorderLayout()).apply {
            add(topToolbar, BorderLayout.NORTH)
            add(createDeviceSection(), BorderLayout.CENTER)
            add(createAppActionSection(), BorderLayout.SOUTH)
        }

        // Console section
        val consolePanel = createConsoleSection()

        // Split pane
        val splitPane = OnePixelSplitter(true, 0.6f).apply {
            setHonorComponentsMinimumSize(true)
            firstComponent = mainControlsPanel
            secondComponent = consolePanel
        }

        add(splitPane, BorderLayout.CENTER)

        // Register listeners
        AdbCommandExecutor.instance.addLogListener(this).forEach(console::append)
        val bus = project.messageBus.connect(this)
        bus.subscribe(DeviceStateListener.TOPIC, this)
        bus.subscribe(ProjectPackageListener.TOPIC, ProjectPackageListener(::showProjectPackage))

        // Initialize table selection listener
        deviceTable.selectionModel.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                val row = deviceTable.selectedRow
                if (row >= 0 && row < deviceTable.rowCount) {
                    val serial = deviceTableModel.getValueAt(row, 1)?.toString()
                    DeviceManagerService.instance.setSelectedDevice(serial)
                }
            }
        }

        autoDetectPackage(DeviceManagerService.instance.selectedDevice?.serial)
        checkServerStatus()

        // La lista de dispositivos se consulta al mostrar el panel y solo mientras esté visible.
        addHierarchyListener { e ->
            if (e.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L) visibilityChanged(isShowing)
        }
    }

    internal fun visibilityChanged(visible: Boolean) = DeviceManagerService.instance.setPanelVisible(this, visible)

    private fun createTopToolbar(): JPanel {
        val panel = ButtonRow(4, 2).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(2, 0, 4, 0)
            )
        }

        val restartBtn = JButton("Restart Server", AllIcons.Actions.Restart).apply {
            toolTipText = "Kill and restart local ADB daemon"
            addActionListener {
                AdbServerManager.instance.restartServer(project).thenAccept {
                    checkServerStatus()
                }
            }
        }

        val autoUsbWifiBtn = JButton("USB \u2192 Wi-Fi", AllIcons.General.Web).apply {
            toolTipText = "Auto-detect IP of connected USB device, configure TCP/IP 5555, and connect wirelessly"
            addActionListener {
                withOnlineDevice("Switch USB to Wi-Fi") { WirelessAdbManager.instance.autoConnectUsbDevice(it.serial, it.model, project) }
            }
        }

        val connectWifiBtn = JButton("Connect Wi-Fi...").apply {
            toolTipText = "Connect, pair, or manage saved wireless devices"
            addActionListener {
                ConnectWifiDialog(project).show()
            }
        }

        val addSavedBtn = JButton(AllIcons.General.Add).apply {
            toolTipText = "Add new device to saved Wi-Fi catalog"
            preferredSize = Dimension(28, 24)
            minimumSize = preferredSize
            addActionListener {
                AddSavedDeviceDialog(project).show()
            }
        }

        val deleteSavedBtn = JButton(AllIcons.General.Remove).apply {
            toolTipText = "Delete a device from saved Wi-Fi catalog"
            preferredSize = Dimension(28, 24)
            minimumSize = preferredSize
            addActionListener { showDeleteSavedMenu(this) }
        }

        val savedDevicesMenuBtn = JButton("Saved Connections \u25BE").apply {
            toolTipText = "Quick connect to previously saved wireless devices"
            addActionListener { showSavedConnectionsMenu(this) }
        }

        val refreshBtn = JButton(AllIcons.Actions.Refresh).apply {
            toolTipText = "Refresh device list"
            addActionListener {
                DeviceManagerService.instance.refreshDevices()
                checkServerStatus()
            }
        }

        panel.add(serverStatusLabel)
        panel.add(restartBtn)
        panel.add(autoUsbWifiBtn)
        panel.add(connectWifiBtn)
        panel.add(addSavedBtn)
        panel.add(deleteSavedBtn)
        panel.add(savedDevicesMenuBtn)
        panel.add(refreshBtn)
        return panel
    }

    private fun showDeleteSavedMenu(button: JButton) {
        val saved = AdbSettingsState.instance.savedDevices
        if (saved.isEmpty()) {
            Messages.showInfoMessage("No saved wireless devices found to delete.", "Delete Saved Device")
            return
        }
        val items = saved.map { device ->
            menuItem("Delete ${device.displayName}", AllIcons.Actions.Cancel) { deleteSavedDevice(device) }
        }
        showPopupUnderButton(button, DefaultActionGroup(items))
    }

    private fun deleteSavedDevice(device: SavedWirelessDevice) {
        val question = "Are you sure you want to delete '${device.displayName}' from saved devices?"
        if (!confirm(project, "Delete Saved Device", question, "Delete")) return
        AdbSettingsState.instance.deleteSavedDevice(device.ip, device.port)
        AdbNotificationService.instance.showInfo("Device Deleted", "Deleted '${device.displayName}' from saved list.", project)
    }

    private fun showSavedConnectionsMenu(button: JButton) {
        val saved = AdbSettingsState.instance.savedDevices
        val wireless = WirelessAdbManager.instance
        val group = DefaultActionGroup().apply {
            add(menuItem("Add New Saved Device...", AllIcons.General.Add) { AddSavedDeviceDialog(project).show() })
            add(menuItem("Delete Saved Device...", AllIcons.General.Remove) { showDeleteSavedMenu(button) })
            addSeparator()
            for (device in saved) {
                val autoTag = if (device.autoReconnect) " [Auto]" else ""
                add(menuItem("${device.displayName}$autoTag", AllIcons.General.Web) {
                    wireless.connect(device.ip, device.port, device.name, project)
                })
            }
            if (saved.isNotEmpty()) {
                addSeparator()
                add(menuItem("Reconnect All Saved (${saved.size})", AllIcons.Actions.Refresh) {
                    wireless.reconnectAllSavedDevices(project)
                })
            }
            addSeparator(if (saved.isEmpty()) "No saved connections found" else null)
            add(menuItem("Manage Connections in Dialog...", AllIcons.General.Settings) { ConnectWifiDialog(project).show() })
        }
        showPopupUnderButton(button, group)
    }

    private fun createDeviceSection(): JPanel {
        val panel = JPanel(BorderLayout()).apply {
            border = IdeBorderFactory.createTitledBorder("Connected Devices", false)
        }

        val scrollPane = JBScrollPane(deviceTable).apply {
            preferredSize = Dimension(300, 105)
            // En una ventana estrecha, los botones ocupan más líneas: la tabla conserva al menos tres dispositivos.
            minimumSize = Dimension(100, 105)
        }
        panel.add(scrollPane, BorderLayout.CENTER)

        // Device action bar
        val deviceActionBar = ButtonRow(6, 2)

        val disconnectOrRemoveBtn = JButton("Disconnect / Remove", AllIcons.Actions.Cancel).apply {
            toolTipText = "Disconnect active Wi-Fi device or hide USB/emulator from active list"
            addActionListener {
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected == null) {
                    Messages.showInfoMessage("Please select a device in the table.", "Disconnect / Remove")
                    return@addActionListener
                }
                if (selected.isWifi) {
                    DeviceManagerService.instance.disconnectOrRemoveDevice(selected.serial, project)
                } else {
                    val options = arrayOf("Hide from List", "Reboot Device", "Cancel")
                    val choice = Messages.showDialog(
                        project,
                        "Device '${selected.serial}' (${selected.model}) is connected via USB/Emulator.\n\n" +
                                "ADB cannot physically unplug a USB cable. What would you like to do?",
                        "Manage Connected Device",
                        options,
                        0,
                        Messages.getQuestionIcon()
                    )
                    when (choice) {
                        0 -> DeviceManagerService.instance.disconnectOrRemoveDevice(selected.serial, project)
                        1 -> confirmReboot(selected)
                    }
                }
            }
        }

        val rebootBtn = JButton("Reboot Device").apply {
            toolTipText = "Reboot the selected device (adb reboot)"
            addActionListener { withOnlineDevice("Reboot Device", ::confirmReboot) }
        }

        val screenshotBtn = JButton("Screenshot").apply {
            toolTipText = "Capture device screen and save to project"
            addActionListener {
                withOnlineDevice("Screenshot") { device ->
                    val projectDir = project.basePath ?: System.getProperty("user.home")
                    val targetPath = "$projectDir/screenshot_${System.currentTimeMillis()}.png"
                    DeviceSystemService.instance.captureScreenshot(device.serial, targetPath, project)
                }
            }
        }

        val installApkBtn = JButton("Install APK...").apply {
            toolTipText = "Install an .apk file from disk onto selected device"
            addActionListener {
                withOnlineDevice("Install APK") { device ->
                    val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("apk")
                    val file = FileChooserFactory.getInstance().createFileChooser(descriptor, project, null).choose(project).firstOrNull()
                    if (file != null) AppActionService.instance.installApk(device.serial, file.path, project)
                }
            }
        }

        unhideDevicesBtn.apply {
            toolTipText = "Restore all hidden/ignored devices to the active list"
            val count = AdbSettingsState.instance.ignoredDevices.size
            isVisible = count > 0
            text = "Unhide Devices ($count)"
            addActionListener {
                DeviceManagerService.instance.unhideAllDevices()
                AdbNotificationService.instance.showInfo("Devices Restored", "All hidden devices restored to active list.", project)
            }
        }

        deviceActionBar.add(disconnectOrRemoveBtn)
        deviceActionBar.add(rebootBtn)
        deviceActionBar.add(screenshotBtn)
        deviceActionBar.add(installApkBtn)
        deviceActionBar.add(unhideDevicesBtn)

        panel.add(deviceActionBar, BorderLayout.SOUTH)
        return panel
    }

    private fun createAppActionSection(): JPanel {
        val panel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = IdeBorderFactory.createTitledBorder("App Actions and Tools", false)
        }

        // Package row
        val pkgRow = ButtonRow(4, 2)
        pkgRow.add(JBLabel("Target Package:"))
        pkgRow.add(packageField)

        val detectBtn = JButton("Detect").apply {
            toolTipText = "Auto-detect package from Android Studio project source files"
            addActionListener {
                val previousText = packageField.text
                AppActionService.instance.detectCurrentProjectPackage(
                    project,
                    serial = DeviceManagerService.instance.selectedDevice?.serial,
                    forceRefresh = true
                ).thenOnUiThread(project) { detected ->
                    if (detected.isEmpty()) {
                        Messages.showInfoMessage("Could not auto-detect package for project '${project.name}'. Please enter it or use 'From Device...'.", "Detect Package")
                    } else if (fillIfUnchanged(packageField, previousText, detected)) {
                        AppActionService.instance.setProjectPackage(project, detected)
                        AdbNotificationService.instance.showInfo("Package Detected", "Detected target app package: $detected", project)
                    }
                }
            }
        }

        val topWindowBtn = JButton("Current App").apply {
            toolTipText = "Inspect focused window on device (mCurrentFocus) and set as target package"
            addActionListener {
                withOnlineDevice("Current App") { device ->
                    AppActionService.instance.getCurrentFocusedActivity(device.serial).thenOnUiThread(project) { activity ->
                        if (activity != null) {
                            val pkg = activity.substringBefore('/')
                            packageField.text = pkg
                            AppActionService.instance.setProjectPackage(project, pkg)
                            AdbNotificationService.instance.showInfo("Target Package Set", "Focused App: $activity\nPackage: $pkg", project)
                        } else {
                            Messages.showWarningDialog("Could not determine current focused window.", "Focused App")
                        }
                    }
                }
            }
        }

        val selectFromDeviceBtn = JButton("From Device...").apply {
            toolTipText = "Pick target package from third-party apps installed on device"
            addActionListener {
                withOnlineDevice("Installed Packages") { device ->
                    AppActionService.instance.getInstalledPackages(device.serial, thirdPartyOnly = true, project = project)
                        .thenOnUiThread(project) { packages -> if (packages != null) choosePackage(device.serial, packages) }
                }
            }
        }

        pkgRow.add(detectBtn)
        pkgRow.add(topWindowBtn)
        pkgRow.add(selectFromDeviceBtn)
        panel.add(pkgRow)

        // Primary Buttons row
        val btnRow = ButtonRow(4, 3)

        val startBtn = JButton("Start App").apply {
            toolTipText = "Launch main activity with automatic component resolution"
            addActionListener {
                withTargetApp { serial, pkg -> AppActionService.instance.startApp(serial, pkg, false, project) }
            }
        }

        val restartBtn = JButton("Restart App").apply {
            toolTipText = "Force stop and restart"
            addActionListener {
                withTargetApp { serial, pkg -> AppActionService.instance.restartApp(serial, pkg, false, project) }
            }
        }

        val killBtn = JButton("Kill App").apply {
            toolTipText = "adb shell am force-stop <package>"
            addActionListener {
                withTargetApp { serial, pkg -> AppActionService.instance.killApp(serial, pkg, project) }
            }
        }

        val clearDataBtn = JButton("Clear Data").apply {
            toolTipText = "adb shell pm clear <package>"
            addActionListener {
                withTargetApp { serial, pkg -> AppActionService.instance.clearData(serial, pkg, project) }
            }
        }

        val clearAndRestartBtn = JButton("Clear & Restart").apply {
            toolTipText = "Clear app data and relaunch"
            addActionListener {
                withTargetApp { serial, pkg -> AppActionService.instance.clearDataAndRestart(serial, pkg, false, project) }
            }
        }

        // Submenus in popup buttons
        val debuggerMenuBtn = JButton("Debugger \u25BE").apply {
            addActionListener {
                val group = DefaultActionGroup().apply {
                    add(StartAppWithDebuggerAction())
                    add(RestartAppWithDebuggerAction())
                    add(ClearDataAndRestartWithDebuggerAction())
                }
                showPopupUnderButton(this, group)
            }
        }

        val permissionsMenuBtn = JButton("Permissions \u25BE").apply {
            addActionListener {
                val group = DefaultActionGroup().apply {
                    add(GrantPermissionsAction())
                    add(RevokePermissionsAction())
                    add(RevokePermissionsAndRestartAction())
                }
                showPopupUnderButton(this, group)
            }
        }

        val hardwareMenuBtn = JButton("Keys \u25BE").apply {
            toolTipText = "Send hardware keys and input"
            addActionListener {
                val group = DefaultActionGroup().apply {
                    add(KeyBackAction())
                    add(KeyHomeAction())
                    add(KeyAppSwitchAction())
                    add(KeyWakeUnlockAction())
                    add(KeyPowerAction())
                    addSeparator()
                    add(SendTextInputAction())
                }
                showPopupUnderButton(this, group)
            }
        }

        val systemMenuBtn = JButton("System \u25BE").apply {
            toolTipText = "System settings, display & diagnostics"
            addActionListener {
                val group = DefaultActionGroup().apply {
                    add(InspectFocusedAppAction())
                    add(OpenAppSettingsAction())
                    add(AppMemoryInfoAction())
                    add(ExtractApkAction())
                    addSeparator()
                    add(EnableWifiAction())
                    add(DisableWifiAction())
                    add(EnableMobileDataAction())
                    add(DisableMobileDataAction())
                    add(ToggleAirplaneModeAction())
                    addSeparator()
                    add(ToggleFastAnimationsAction())
                    add(ResetScreenAction())
                }
                showPopupUnderButton(this, group)
            }
        }

        btnRow.add(startBtn)
        btnRow.add(restartBtn)
        btnRow.add(killBtn)
        btnRow.add(clearDataBtn)
        btnRow.add(clearAndRestartBtn)
        btnRow.add(debuggerMenuBtn)
        btnRow.add(permissionsMenuBtn)
        btnRow.add(hardwareMenuBtn)
        btnRow.add(systemMenuBtn)

        panel.add(btnRow)
        return panel
    }

    /** Llama a [action] con el dispositivo seleccionado o, si no está conectado, muestra un aviso con [title]. */
    private fun withOnlineDevice(title: String, action: (AdbDevice) -> Unit) {
        val device = DeviceManagerService.instance.selectedDevice
        if (device != null && device.isOnline) action(device) else
            Messages.showWarningDialog("Please select an online device in the table.", title)
    }

    private fun confirmReboot(device: AdbDevice) {
        if (confirm(project, "Reboot Device", "Reboot device ${device.serial}?", "Reboot")) {
            DeviceSystemService.instance.reboot(device.serial, project)
        }
    }

    private fun choosePackage(serial: String, packages: List<String>) {
        if (packages.isEmpty()) {
            Messages.showInfoMessage("No third-party packages found.", "Installed Packages")
            return
        }
        val chosen = Messages.showEditableChooseDialog(
            "Select installed package on $serial:",
            "Installed Packages",
            Messages.getQuestionIcon(),
            packages.toTypedArray(),
            packageField.text,
            null
        )
        if (!chosen.isNullOrBlank()) {
            packageField.text = chosen.trim()
            AppActionService.instance.setProjectPackage(project, chosen)
        }
    }

    /** Entrada de un menú. El texto se muestra tal cual: un `_` en el nombre del dispositivo no marca un atajo. */
    private fun menuItem(text: String, icon: Icon, action: () -> Unit): AnAction =
        DumbAwareAction.create(null, icon) { action() }.apply { templatePresentation.setText(text, false) }

    private fun showPopupUnderButton(button: JButton, group: DefaultActionGroup) {
        val popup = JBPopupFactory.getInstance().createActionGroupPopup(
            null,
            group,
            // Sin el proyecto, las acciones no sabrían dónde guardar archivos ni mostrar avisos.
            SimpleDataContext.builder().add(CommonDataKeys.PROJECT, project).add(TARGET_PACKAGE, packageField.text).build(),
            JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
            true
        )
        popup.showUnderneathOf(button)
    }

    private fun createConsoleSection(): JPanel {
        val panel = JPanel(BorderLayout()).apply {
            border = IdeBorderFactory.createTitledBorder("Output Console", false)
        }

        val scrollPane = JBScrollPane(consoleTextArea)
        panel.add(scrollPane, BorderLayout.CENTER)

        val bottomBar = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0))
        val clearBtn = JButton("Clear Logs").apply {
            addActionListener {
                console.clear()
                AdbCommandExecutor.instance.clearLogs()
            }
        }
        bottomBar.add(clearBtn)
        panel.add(bottomBar, BorderLayout.SOUTH)
        return panel
    }

    /** Llama a [action] con el dispositivo seleccionado y el paquete escrito o, si no hay, el detectado. */
    private fun withTargetApp(action: (serial: String, pkg: String) -> Unit) = withOnlineDevice("App Actions") { device ->
        val service = AppActionService.instance
        val typed = packageField.text
        if (typed.isNotBlank()) {
            service.setProjectPackage(project, typed)
            action(device.serial, typed.trim())
        } else {
            service.detectCurrentProjectPackage(project, device.serial).thenOnUiThread(project) { detected ->
                if (detected.isEmpty()) {
                    Messages.showWarningDialog("Please specify the target package name.", "No Package Specified")
                } else {
                    fillIfUnchanged(packageField, typed, detected)
                    action(device.serial, detected)
                }
            }
        }
    }

    /** Muestra el paquete elegido desde un menú o la variante encontrada, salvo que se esté escribiendo otro. */
    private fun showProjectPackage(previous: String, current: String) = ApplicationManager.getApplication().invokeLater {
        if (packageField.isFocusOwner) fillIfUnchanged(packageField, previous, current) else packageField.text = current
    }

    private fun autoDetectPackage(serial: String?) {
        lastAutoDetectSerial = serial
        val previousText = packageField.text
        AppActionService.instance.detectCurrentProjectPackage(project, serial).thenOnUiThread(project) { detected ->
            if (detected.isNotEmpty()) fillIfUnchanged(packageField, previousText, detected)
        }
    }

    private fun checkServerStatus() {
        AdbServerManager.instance.checkServerStatus().thenAccept { isRunning ->
            ApplicationManager.getApplication().invokeLater {
                if (isRunning) {
                    serverStatusLabel.text = "ADB Server: Running"
                    serverStatusLabel.foreground = JBColor(Color(0x38, 0x8E, 0x3C), Color(0x66, 0xBB, 0x6A))
                } else {
                    serverStatusLabel.text = "ADB Server: Stopped / Offline"
                    serverStatusLabel.foreground = JBColor(Color(0xD3, 0x2F, 0x2F), Color(0xEF, 0x53, 0x50))
                }
            }
        }
    }

    override fun onDevicesUpdated(devices: List<AdbDevice>) {
        // El sondeo de dispositivos arranca el servidor si estaba parado: el estado se actualiza con él.
        checkServerStatus()
        ApplicationManager.getApplication().invokeLater {
            val ignoredCount = AdbSettingsState.instance.ignoredDevices.size
            unhideDevicesBtn.isVisible = ignoredCount > 0
            unhideDevicesBtn.text = "Unhide Devices ($ignoredCount)"

            if (devices != shownDevices) showDevices(devices)
            // La selección es común a todos los proyectos: otro panel pudo cambiarla.
            val selectedSerial = DeviceManagerService.instance.selectedDevice?.serial
            val row = devices.indexOfFirst { it.serial == selectedSerial }
            if (row >= 0 && row != deviceTable.selectedRow) deviceTable.setRowSelectionInterval(row, row)

            // Se repite solo si cambia el dispositivo: el sondeo llama a este método cada pocos segundos.
            val activeSerial = DeviceManagerService.instance.selectedDevice?.serial
            if (packageField.text.isBlank() && activeSerial != lastAutoDetectSerial) {
                autoDetectPackage(activeSerial)
            }
        }
    }

    private fun showDevices(devices: List<AdbDevice>) {
        shownDevices = devices
        deviceTableModel.rowCount = 0
        for (device in devices) {
            val name = device.model.ifEmpty { device.product }.ifEmpty { "Android Device" }
            deviceTableModel.addRow(arrayOf(name, device.serial, device.connectionType.displayName, device.state.displayName))
        }
    }

    override fun onCommandLogged(entry: String) =
        ApplicationManager.getApplication().invokeLater({ console.append(entry) }, { disposed })

    override fun dispose() {
        disposed = true
        AdbCommandExecutor.instance.removeLogListener(this)
        DeviceManagerService.instance.setPanelVisible(this, false)
    }
}

/** Escribe [detected] en [field], salvo que ya no contenga [previousText]: el usuario lo editó durante la detección. */
internal fun fillIfUnchanged(field: JTextField, previousText: String, detected: String): Boolean {
    if (field.text != previousText && field.text != detected) return false
    field.text = detected
    return true
}

/**
 * Fila de botones que pasa a la línea siguiente los que no caben. Su alto depende del ancho, que solo se conoce después de
 * colocarla: al cambiar, hay que volver a repartir el espacio de la ventana.
 */
private class ButtonRow(hgap: Int, vgap: Int) : JPanel(WrapLayout(FlowLayout.LEFT, hgap, vgap)) {
    init {
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = revalidate()
        })
    }
}
