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
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.service.thenOnUiThread
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JPanel
import javax.swing.JSplitPane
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
    }

    private val packageField = JBTextField(20)
    private var lastAutoDetectSerial: String? = null
    private val consoleTextArea = JBTextArea().apply {
        isEditable = false
        background = JBColor(Color(0x2B, 0x2B, 0x2B), Color(0x23, 0x25, 0x25))
        foreground = JBColor(Color(0xBB, 0xC0, 0xC4), Color(0xBB, 0xC0, 0xC4))
        font = JBUI.Fonts.create("JetBrains Mono", 12)
    }

    private val serverStatusLabel = JBLabel("ADB Server: Checking...").apply {
        font = JBUI.Fonts.label().deriveFont(12f)
    }

    private val unhideDevicesBtn = JButton("Unhide Devices", AllIcons.Actions.Show)

    init {
        layout = BorderLayout()
        border = JBUI.Borders.empty(4)

        // Top toolbar
        val topToolbar = createTopToolbar()

        // Device section & App actions
        val mainControlsPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(topToolbar)
            add(createDeviceSection())
            add(createAppActionSection())
        }

        // Console section
        val consolePanel = createConsoleSection()

        // Split pane
        val splitPane = JSplitPane(JSplitPane.VERTICAL_SPLIT, mainControlsPanel, consolePanel).apply {
            resizeWeight = 0.55
            border = null
        }

        add(splitPane, BorderLayout.CENTER)

        // Register listeners
        AdbCommandExecutor.instance.addLogListener(this)
        project.messageBus.connect(this).subscribe(DeviceStateListener.TOPIC, this)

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

        // Populate initial logs
        for (log in AdbCommandExecutor.instance.getLogHistory()) {
            consoleTextArea.append(log + "\n")
        }

        autoDetectPackage(DeviceManagerService.instance.selectedDevice?.serial)

        // Trigger initial checks
        checkServerStatus()
        DeviceManagerService.instance.refreshDevices()
    }

    private fun createTopToolbar(): JPanel {
        val panel = JPanel(BorderLayout()).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(4, 6)
            )
        }

        val statusPanel = JPanel(FlowLayout(FlowLayout.LEFT, 4, 0))
        statusPanel.add(serverStatusLabel)

        val actionsPanel = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0))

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
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected != null && selected.isOnline) {
                    WirelessAdbManager.instance.autoConnectUsbDevice(selected.serial, selected.model, project)
                } else {
                    Messages.showInfoMessage("Please select an online device in the table.", "Switch USB to Wi-Fi")
                }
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
            addActionListener {
                AddSavedDeviceDialog(project).show()
            }
        }

        val deleteSavedBtn = JButton(AllIcons.General.Remove).apply {
            toolTipText = "Delete a device from saved Wi-Fi catalog"
            preferredSize = Dimension(28, 24)
            addActionListener {
                val saved = AdbSettingsState.instance.savedDevices
                if (saved.isEmpty()) {
                    Messages.showInfoMessage("No saved wireless devices found to delete.", "Delete Saved Device")
                    return@addActionListener
                }
                val group = DefaultActionGroup()
                for (dev in saved) {
                    val label = if (dev.name.isNotBlank()) "${dev.name} (${dev.target})" else dev.target
                    group.add(object : AnAction("Delete $label", "Remove from saved list", AllIcons.Actions.Cancel) {
                        override fun actionPerformed(e: AnActionEvent) {
                            val confirm = Messages.showYesNoDialog(
                                project,
                                "Are you sure you want to delete '$label' from saved devices?",
                                "Confirm Delete Saved Device",
                                Messages.getQuestionIcon()
                            )
                            if (confirm == Messages.YES) {
                                AdbSettingsState.instance.deleteSavedDevice(dev.ip, dev.port)
                                AdbNotificationService.instance.showInfo("Device Deleted", "Deleted '$label' from saved list.", project)
                            }
                        }
                    })
                }
                showPopupUnderButton(this, group)
            }
        }

        val savedDevicesMenuBtn = JButton("Saved Connections \u25BE").apply {
            toolTipText = "Quick connect to previously saved wireless devices"
            addActionListener {
                val group = DefaultActionGroup()
                group.add(object : AnAction("Add New Saved Device...", "Add a new device to saved catalog", AllIcons.General.Add) {
                    override fun actionPerformed(e: AnActionEvent) {
                        AddSavedDeviceDialog(project).show()
                    }
                })
                group.add(object : AnAction("Delete Saved Device...", "Remove a device from saved catalog", AllIcons.General.Remove) {
                    override fun actionPerformed(e: AnActionEvent) {
                        deleteSavedBtn.doClick()
                    }
                })
                group.addSeparator()

                val saved = AdbSettingsState.instance.savedDevices
                if (saved.isEmpty()) {
                    group.add(object : AnAction("No saved connections found") {
                        override fun actionPerformed(e: AnActionEvent) {}
                        override fun update(e: AnActionEvent) { e.presentation.isEnabled = false }
                    })
                } else {
                    for (dev in saved) {
                        val label = if (dev.name.isNotBlank()) "${dev.name} (${dev.target})" else dev.target
                        val autoTag = if (dev.autoReconnect) " [Auto]" else ""
                        group.add(object : AnAction("$label$autoTag", "Connect to ${dev.target}", AllIcons.General.Web) {
                            override fun actionPerformed(e: AnActionEvent) {
                                WirelessAdbManager.instance.connect(dev.ip, dev.port, dev.name, project)
                            }
                        })
                    }
                    group.addSeparator()
                    group.add(object : AnAction("Reconnect All Saved (${saved.size})", "Connect to all saved devices", AllIcons.Actions.Refresh) {
                        override fun actionPerformed(e: AnActionEvent) {
                            WirelessAdbManager.instance.reconnectAllSavedDevices(project)
                        }
                    })
                }

                group.addSeparator()
                group.add(object : AnAction("Manage Connections in Dialog...", "Open full connect & history dialog", AllIcons.General.Settings) {
                    override fun actionPerformed(e: AnActionEvent) {
                        ConnectWifiDialog(project).show()
                    }
                })

                showPopupUnderButton(this, group)
            }
        }

        val refreshBtn = JButton(AllIcons.Actions.Refresh).apply {
            toolTipText = "Refresh device list"
            addActionListener {
                DeviceManagerService.instance.refreshDevices()
                checkServerStatus()
            }
        }

        actionsPanel.add(restartBtn)
        actionsPanel.add(autoUsbWifiBtn)
        actionsPanel.add(connectWifiBtn)
        actionsPanel.add(addSavedBtn)
        actionsPanel.add(deleteSavedBtn)
        actionsPanel.add(savedDevicesMenuBtn)
        actionsPanel.add(refreshBtn)

        panel.add(statusPanel, BorderLayout.WEST)
        panel.add(actionsPanel, BorderLayout.EAST)
        return panel
    }

    private fun createDeviceSection(): JPanel {
        val panel = JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder("Connected Devices")
        }

        val scrollPane = JBScrollPane(deviceTable).apply {
            preferredSize = Dimension(300, 105)
        }
        panel.add(scrollPane, BorderLayout.CENTER)

        // Device action bar
        val deviceActionBar = JPanel(FlowLayout(FlowLayout.LEFT, 6, 2))

        val disconnectOrRemoveBtn = JButton("Disconnect / Remove", AllIcons.Actions.Cancel).apply {
            toolTipText = "Disconnect active Wi-Fi device or hide USB/emulator from active list"
            addActionListener {
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected == null) {
                    Messages.showInfoMessage("Please select a device in the table.", "Disconnect / Remove")
                    return@addActionListener
                }
                if (selected.isWifi) {
                    WirelessAdbManager.instance.disconnect(selected.serial, project).thenAccept {
                        ApplicationManager.getApplication().invokeLater {
                            DeviceManagerService.instance.refreshDevices()
                        }
                    }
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
                        0 -> {
                            DeviceManagerService.instance.hideDevice(selected.serial)
                            AdbNotificationService.instance.showInfo(
                                "Device Hidden",
                                "Device '${selected.serial}' hidden from active list.\nUse 'Unhide Devices' to restore.",
                                project
                            )
                        }
                        1 -> {
                            AdbCommandExecutor.instance.executeAsync(listOf("-s", selected.serial, "reboot"))
                            AdbNotificationService.instance.showInfo("Device Reboot", "Rebooting ${selected.serial}...", project)
                        }
                    }
                }
            }
        }

        val rebootBtn = JButton("Reboot Device").apply {
            toolTipText = "Reboot the selected device (adb reboot)"
            addActionListener {
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected != null && selected.isOnline) {
                    val confirm = Messages.showYesNoDialog(
                        "Reboot device ${selected.serial}?",
                        "Confirm Reboot",
                        Messages.getQuestionIcon()
                    )
                    if (confirm == Messages.YES) {
                        AdbCommandExecutor.instance.executeAsync(listOf("-s", selected.serial, "reboot"))
                    }
                } else {
                    Messages.showWarningDialog("Please select an online device.", "Reboot Device")
                }
            }
        }

        val screenshotBtn = JButton("Screenshot").apply {
            toolTipText = "Capture device screen and save to project"
            addActionListener {
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected != null && selected.isOnline) {
                    val projectDir = project.basePath ?: System.getProperty("user.home")
                    val fileName = "screenshot_${System.currentTimeMillis()}.png"
                    val targetPath = "$projectDir/$fileName"
                    DeviceSystemService.instance.captureScreenshot(selected.serial, targetPath, project)
                } else {
                    Messages.showWarningDialog("Please select an online device.", "Screenshot")
                }
            }
        }

        val installApkBtn = JButton("Install APK...").apply {
            toolTipText = "Install an .apk file from disk onto selected device"
            addActionListener {
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected != null && selected.isOnline) {
                    val descriptor = FileChooserDescriptorFactory.createSingleFileDescriptor("apk")
                    val file = FileChooserFactory.getInstance().createFileChooser(descriptor, project, null).choose(project).firstOrNull()
                    if (file != null) {
                        AppActionService.instance.installApk(selected.serial, file.path, project)
                    }
                } else {
                    Messages.showWarningDialog("Please select an online device.", "Install APK")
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
            border = BorderFactory.createTitledBorder("App Actions & Tools")
        }

        // Package row
        val pkgRow = JPanel(FlowLayout(FlowLayout.LEFT, 4, 2))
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
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected != null && selected.isOnline) {
                    AppActionService.instance.getCurrentFocusedActivity(selected.serial).thenAccept { comp ->
                        ApplicationManager.getApplication().invokeLater {
                            if (comp != null) {
                                val pkg = comp.split("/").first()
                                packageField.text = pkg
                                AppActionService.instance.setProjectPackage(project, pkg)
                                AdbNotificationService.instance.showInfo("Target Package Set", "Focused App: $comp\nPackage: $pkg", project)
                            } else {
                                Messages.showWarningDialog("Could not determine current focused window.", "Focused App")
                            }
                        }
                    }
                } else {
                    Messages.showWarningDialog("Please select an online device.", "Current App")
                }
            }
        }

        val selectFromDeviceBtn = JButton("From Device...").apply {
            toolTipText = "Pick target package from third-party apps installed on device"
            addActionListener {
                val selected = DeviceManagerService.instance.selectedDevice
                if (selected != null && selected.isOnline) {
                    AppActionService.instance.getInstalledPackages(selected.serial, thirdPartyOnly = true).thenAccept { pkgs ->
                        ApplicationManager.getApplication().invokeLater {
                            if (pkgs.isNotEmpty()) {
                                val chosen = Messages.showEditableChooseDialog(
                                    "Select installed package on ${selected.serial}:",
                                    "Installed Packages",
                                    Messages.getQuestionIcon(),
                                    pkgs.toTypedArray(),
                                    packageField.text,
                                    null
                                )
                                if (!chosen.isNullOrBlank()) {
                                    packageField.text = chosen
                                    AppActionService.instance.setProjectPackage(project, chosen)
                                }
                            } else {
                                Messages.showInfoMessage("No third-party packages found.", "Installed Packages")
                            }
                        }
                    }
                } else {
                    Messages.showWarningDialog("Please select an online device.", "Installed Packages")
                }
            }
        }

        pkgRow.add(detectBtn)
        pkgRow.add(topWindowBtn)
        pkgRow.add(selectFromDeviceBtn)
        panel.add(pkgRow)

        // Primary Buttons row
        val btnRow = JPanel(FlowLayout(FlowLayout.LEFT, 4, 3))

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

    private fun showPopupUnderButton(button: JButton, group: DefaultActionGroup) {
        val popup = JBPopupFactory.getInstance().createActionGroupPopup(
            null,
            group,
            // Sin el proyecto, las acciones no sabrían dónde guardar archivos ni mostrar avisos.
            SimpleDataContext.getProjectContext(project),
            JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
            true
        )
        popup.showUnderneathOf(button)
    }

    private fun createConsoleSection(): JPanel {
        val panel = JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder("Output Console")
        }

        val scrollPane = JBScrollPane(consoleTextArea)
        panel.add(scrollPane, BorderLayout.CENTER)

        val bottomBar = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0))
        val clearBtn = JButton("Clear Logs").apply {
            addActionListener {
                consoleTextArea.text = ""
                AdbCommandExecutor.instance.clearLogs()
            }
        }
        bottomBar.add(clearBtn)
        panel.add(bottomBar, BorderLayout.SOUTH)
        return panel
    }

    /** Llama a [action] con el dispositivo seleccionado y el paquete escrito o, si no hay, el detectado. */
    private fun withTargetApp(action: (serial: String, pkg: String) -> Unit) {
        val device = DeviceManagerService.instance.selectedDevice
        if (device == null || !device.isOnline) {
            Messages.showWarningDialog("Please select an online device in the table.", "No Device Selected")
            return
        }

        val typed = packageField.text.trim()
        if (typed.isNotEmpty()) {
            AppActionService.instance.setProjectPackage(project, typed)
            action(device.serial, typed)
            return
        }

        val previousText = packageField.text
        AppActionService.instance.detectCurrentProjectPackage(project, device.serial).thenOnUiThread(project) { detected ->
            if (detected.isEmpty()) {
                Messages.showWarningDialog("Please specify the target package name.", "No Package Specified")
            } else {
                fillIfUnchanged(packageField, previousText, detected)
                action(device.serial, detected)
            }
        }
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

            val selectedSerial = DeviceManagerService.instance.selectedDevice?.serial
            deviceTableModel.rowCount = 0

            var selectedRow = -1
            for ((idx, d) in devices.withIndex()) {
                val modelName = if (d.model.isNotEmpty()) d.model else if (d.product.isNotEmpty()) d.product else "Android Device"
                deviceTableModel.addRow(arrayOf(modelName, d.serial, d.connectionType.displayName, d.state.displayName))
                if (d.serial == selectedSerial) {
                    selectedRow = idx
                }
            }

            if (selectedRow >= 0 && selectedRow < deviceTable.rowCount) {
                deviceTable.setRowSelectionInterval(selectedRow, selectedRow)
            } else if (deviceTable.rowCount > 0) {
                deviceTable.setRowSelectionInterval(0, 0)
            }

            // Se repite solo si cambia el dispositivo: el sondeo llama a este método cada pocos segundos.
            val activeSerial = DeviceManagerService.instance.selectedDevice?.serial
            if (packageField.text.isBlank() && activeSerial != lastAutoDetectSerial) {
                autoDetectPackage(activeSerial)
            }
        }
    }

    override fun onCommandLogged(entry: String) {
        ApplicationManager.getApplication().invokeLater {
            consoleTextArea.append(entry + "\n")
            consoleTextArea.caretPosition = consoleTextArea.document.length
        }
    }

    override fun dispose() {
        AdbCommandExecutor.instance.removeLogListener(this)
    }
}

/** Escribe [detected] en [field] solo si conserva [previousText]: el usuario pudo editarlo durante la detección. */
internal fun fillIfUnchanged(field: JTextField, previousText: String, detected: String): Boolean {
    if (field.text != previousText) return false
    field.text = detected
    return true
}
