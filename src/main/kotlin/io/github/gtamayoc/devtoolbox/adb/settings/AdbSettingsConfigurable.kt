package io.github.gtamayoc.devtoolbox.adb.settings

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.SearchableConfigurable
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.TextBrowseFolderListener
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.IdeBorderFactory
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.FormBuilder
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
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

        testPathButton.addActionListener { testPath() }

        val testPanel = JPanel(BorderLayout())
        testPanel.add(testPathButton, BorderLayout.WEST)
        testPanel.add(statusLabel, BorderLayout.CENTER)

        // Saved Devices Panel
        val savedDevicesPanel = JPanel(BorderLayout()).apply {
            border = IdeBorderFactory.createTitledBorder("Saved Wireless Devices and Previous Connections", false)
            val scroll = JBScrollPane(savedDevicesTable).apply {
                preferredSize = Dimension(400, 140)
            }
            add(scroll, BorderLayout.CENTER)

            val btnRow = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 2))
            val addBtn = JButton("Add Device...", AllIcons.General.Add).apply {
                addActionListener { addDevice() }
            }

            val deleteBtn = JButton("Delete Selected", AllIcons.Actions.Cancel).apply {
                addActionListener {
                    val row = savedDevicesTable.selectedRow
                    if (row in 0 until savedDevicesTable.rowCount) {
                        val ip = savedDevicesTableModel.getValueAt(row, 1)?.toString() ?: ""
                        val port = savedDevicesTableModel.getValueAt(row, 2)?.toString()?.toIntOrNull() ?: 5555
                        AdbSettingsState.instance.deleteSavedDevice(ip, port)
                        refreshSavedDevicesTable()
                    }
                }
            }

            val clearAllBtn = JButton("Clear All").apply {
                addActionListener {
                    val confirm = Messages.showYesNoDialog("Remove all saved wireless connections?", "Clear Saved Devices", Messages.getQuestionIcon())
                    if (confirm == Messages.YES) {
                        AdbSettingsState.instance.clearSavedDevices()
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

    /** Comprueba en segundo plano que la ruta escrita, o la que usaría el plugin, responde como `adb`. */
    private fun testPath() {
        statusLabel.text = "Status: Checking..."
        testPathButton.isEnabled = false
        AdbCommandExecutor.instance.checkAdb(adbPathField.text.trim()).thenAccept { result ->
            // Los ajustes son un diálogo modal: sin su modalidad, el resultado no se mostraría hasta cerrarlo.
            ApplicationManager.getApplication().invokeLater(
                { showTestResult(result) }, ModalityState.stateForComponent(testPathButton)
            )
        }
    }

    private fun showTestResult(result: AdbCommandResult) {
        testPathButton.isEnabled = true
        if (mainPanel == null) return
        if (result.isSuccess) {
            val path = result.command.first()
            statusLabel.text = "Status: Valid ADB found at $path"
            Messages.showInfoMessage("$path\n\n${result.stdout}", "Dev Toolbelt - ADB Check")
        } else {
            statusLabel.text = "Status: Invalid ADB path"
            Messages.showErrorDialog("The specified file does not work as adb.\n\n${result.fullOutput}", "Dev Toolbelt - ADB Error")
        }
    }

    /** Pide los datos en tres diálogos. Cancelar cualquiera o escribir un dato no válido no guarda nada. */
    private fun addDevice() {
        val wireless = WirelessAdbManager.instance
        val ip = askForDevice("Enter Device IP address:") ?: return
        if (!wireless.isValidIp(ip)) {
            Messages.showErrorDialog("Invalid IPv4 address format.", "Invalid IP")
            return
        }
        val port = (askForDevice("Enter Port (default 5555):") ?: return).ifEmpty { "5555" }
        if (!wireless.isValidPort(port)) {
            Messages.showErrorDialog("The port must be a number between 1 and 65535.", "Invalid Port")
            return
        }
        val name = askForDevice("Enter Device Name / Alias (optional):") ?: return

        AdbSettingsState.instance.saveDevice(ip, port.toInt(), name)
        refreshSavedDevicesTable()
    }

    private fun askForDevice(message: String): String? = Messages.showInputDialog(message, "Add Wireless Device", null)?.trim()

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
            DeviceManagerService.instance.applyPollingInterval()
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
