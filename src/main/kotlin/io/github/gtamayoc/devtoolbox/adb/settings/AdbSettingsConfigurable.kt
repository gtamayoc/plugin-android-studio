package io.github.gtamayoc.devtoolbox.adb.settings

import io.github.gtamayoc.devtoolbox.adb.service.AdbPathResolver
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import com.intellij.icons.AllIcons
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.io.File
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JSpinner
import javax.swing.ListSelectionModel
import javax.swing.SpinnerNumberModel
import javax.swing.table.DefaultTableModel

class AdbSettingsConfigurable : SearchableConfigurable {

    private val adbPathField = TextFieldWithBrowseButton()
    private val pollingSpinner = JSpinner(
        SpinnerNumberModel(
            AdbSettingsState.DEFAULT_POLLING_SECONDS,
            AdbSettingsState.MIN_POLLING_SECONDS,
            AdbSettingsState.MAX_POLLING_SECONDS,
            1
        )
    )
    private val statusLabel = JBLabel("Status: Not checked")
    private val testPathButton = JButton("Test ADB Path")

    private val savedDevicesTableModel = object : DefaultTableModel(arrayOf("Alias / Name", "IP Address", "Port"), 0) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }
    private val savedDevicesTable = JBTable(savedDevicesTableModel).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        rowHeight = 22
    }

    private var mainPanel: JPanel? = null

    override fun getId(): String = "io.github.gtamayoc.devtoolbox.adb"

    override fun getDisplayName(): String = "ADB"

    override fun createComponent(): JComponent {
        adbPathField.addBrowseFolderListener(
            TextBrowseFolderListener(
                FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor()
                    .withTitle("Select ADB Executable")
                    .withDescription("Choose the adb or adb.exe binary location")
            )
        )

        testPathButton.addActionListener {
            val path = adbPathField.text.trim()
            val resolver = AdbPathResolver.instance
            val target = if (path.isNotEmpty()) path else resolver.resolveAdbPath()

            if (target != null && File(target).exists()) {
                statusLabel.text = "Status: Valid ADB found at $target"
                Messages.showInfoMessage("ADB executable is valid:\n$target", "Dev Toolbox - ADB Check")
            } else {
                statusLabel.text = "Status: Invalid ADB path"
                Messages.showErrorDialog("Could not find or execute adb at the specified location.", "Dev Toolbox - ADB Error")
            }
        }

        val testPanel = JPanel(BorderLayout())
        testPanel.add(testPathButton, BorderLayout.WEST)
        testPanel.add(statusLabel, BorderLayout.CENTER)

        // Saved Devices Panel
        val savedDevicesPanel = JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder("Saved Wireless Devices & Previous Connections")
            val scroll = JBScrollPane(savedDevicesTable).apply {
                preferredSize = Dimension(400, 140)
            }
            add(scroll, BorderLayout.CENTER)

            val btnRow = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 2))
            val addBtn = JButton("Add Device...", AllIcons.General.Add).apply {
                addActionListener {
                    val ip = Messages.showInputDialog("Enter Device IP address:", "Add Wireless Device", null) ?: return@addActionListener
                    if (!WirelessAdbManager.instance.isValidIp(ip)) {
                        Messages.showErrorDialog("Invalid IPv4 address format.", "Invalid IP")
                        return@addActionListener
                    }
                    val portStr = Messages.showInputDialog("Enter Port (default 5555):", "Add Wireless Device", null) ?: "5555"
                    val port = portStr.toIntOrNull() ?: 5555
                    val name = Messages.showInputDialog("Enter Device Name / Alias (optional):", "Add Wireless Device", null) ?: ""

                    AdbSettingsState.instance.saveDevice(ip, port, name)
                    refreshSavedDevicesTable()
                }
            }

            val deleteBtn = JButton("Delete Selected", AllIcons.Actions.Cancel).apply {
                addActionListener {
                    val row = savedDevicesTable.selectedRow
                    if (row in 0 until savedDevicesTable.rowCount) {
                        val ip = savedDevicesTableModel.getValueAt(row, 1)?.toString() ?: ""
                        val port = savedDevicesTableModel.getValueAt(row, 2)?.toString()?.toIntOrNull() ?: 5555
                        AdbSettingsState.instance.removeSavedDevice(ip, port)
                        refreshSavedDevicesTable()
                    }
                }
            }

            val clearAllBtn = JButton("Clear All").apply {
                addActionListener {
                    val confirm = Messages.showYesNoDialog("Remove all saved wireless connections?", "Clear Saved Devices", Messages.getQuestionIcon())
                    if (confirm == Messages.YES) {
                        AdbSettingsState.instance.savedDevices.clear()
                        AdbSettingsState.instance.recentWirelessDevices.clear()
                        refreshSavedDevicesTable()
                    }
                }
            }

            btnRow.add(addBtn)
            btnRow.add(deleteBtn)
            btnRow.add(clearAllBtn)
            add(btnRow, BorderLayout.SOUTH)
        }

        mainPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Custom ADB Binary Path:"), adbPathField, 1, false)
            .addComponent(testPanel)
            .addSeparator()
            .addLabeledComponent(JBLabel("Device Polling Interval (seconds):"), pollingSpinner, 1, false)
            .addSeparator()
            .addComponent(savedDevicesPanel)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        reset()
        return mainPanel!!
    }

    private fun refreshSavedDevicesTable() {
        savedDevicesTableModel.rowCount = 0
        for (dev in AdbSettingsState.instance.savedDevices) {
            savedDevicesTableModel.addRow(arrayOf(dev.name, dev.ip, dev.port.toString()))
        }
    }

    override fun isModified(): Boolean {
        val state = AdbSettingsState.instance
        val currentPath = adbPathField.text.trim()
        val currentInterval = (pollingSpinner.value as Number).toInt()
        return currentPath != state.customAdbPath || currentInterval != savedInterval()
    }

    override fun apply() {
        val state = AdbSettingsState.instance
        state.customAdbPath = adbPathField.text.trim()
        val interval = (pollingSpinner.value as Number).toInt()
        if (interval != state.pollingIntervalSeconds) {
            state.pollingIntervalSeconds = interval
            DeviceManagerService.instance.startPolling()
        }
    }

    /** Las versiones anteriores permitían guardar 1 segundo, por debajo del mínimo real. */
    private fun savedInterval(): Int = AdbSettingsState.instance.pollingIntervalSeconds
        .coerceIn(AdbSettingsState.MIN_POLLING_SECONDS, AdbSettingsState.MAX_POLLING_SECONDS)

    override fun reset() {
        val state = AdbSettingsState.instance
        adbPathField.text = state.customAdbPath
        pollingSpinner.value = savedInterval()
        refreshSavedDevicesTable()
    }

    override fun disposeUIResources() {
        mainPanel = null
    }
}
