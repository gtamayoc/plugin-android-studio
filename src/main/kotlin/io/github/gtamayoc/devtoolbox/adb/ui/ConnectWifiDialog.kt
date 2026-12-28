package io.github.gtamayoc.devtoolbox.adb.ui

import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.icons.AllIcons
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.table.DefaultTableModel

class ConnectWifiDialog(private val project: Project?) : DialogWrapper(project) {

    private val nameField = JBTextField(16)
    private val ipField = JBTextField(16)
    private val portField = JBTextField("5555", 6)
    private val rememberCheckBox = JBCheckBox("Save to previous connections list", true)
    private val autoReconnectCheckBox = JBCheckBox("Auto-reconnect on IDE startup", false)

    private val historyTableModel = object : DefaultTableModel(
        arrayOf("Alias / Name", "IP Address", "Port", "Auto"), 0
    ) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }
    private val historyTable = JBTable(historyTableModel).apply {
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
        rowHeight = 22
    }

    // Pair Tab
    private val ipPairField = JBTextField(16)
    private val portPairField = JBTextField(6)
    private val pairingCodeField = JBTextField(10)

    private val tabbedPane = JBTabbedPane()

    init {
        title = "Connect & Manage Wireless Devices"
        init()
        loadHistory()
    }

    private fun loadHistory() {
        historyTableModel.rowCount = 0
        val saved = AdbSettingsState.instance.savedDevices
        for (dev in saved) {
            historyTableModel.addRow(arrayOf(dev.name, dev.ip, dev.port.toString(), if (dev.autoReconnect) "Yes" else "No"))
        }
        if (historyTable.rowCount > 0) {
            historyTable.setRowSelectionInterval(0, 0)
            selectRowInForm(0)
        }
    }

    private fun selectRowInForm(row: Int) {
        if (row in 0 until historyTable.rowCount) {
            val saved = AdbSettingsState.instance.savedDevices
            nameField.text = historyTableModel.getValueAt(row, 0)?.toString() ?: ""
            val ip = historyTableModel.getValueAt(row, 1)?.toString() ?: ""
            ipField.text = ip
            val portStr = historyTableModel.getValueAt(row, 2)?.toString() ?: "5555"
            portField.text = portStr
            val matched = saved.find { it.ip == ip && it.port == (portStr.toIntOrNull() ?: 5555) }
            autoReconnectCheckBox.isSelected = matched?.autoReconnect ?: false
        }
    }

    override fun createCenterPanel(): JComponent {
        val root = JPanel(BorderLayout()).apply {
            preferredSize = Dimension(500, 350)
        }

        // Tab 1: Connect & History
        val connectPanel = JPanel(BorderLayout()).apply {
            border = JBUI.Borders.empty(8)
        }

        val inputForm = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Device Alias / Name:"), nameField, 1, false)
            .addLabeledComponent(JBLabel("IP Address:"), ipField, 1, false)
            .addLabeledComponent(JBLabel("Port:"), portField, 1, false)
            .addComponent(rememberCheckBox)
            .addComponent(autoReconnectCheckBox)
            .panel

        val saveOnlyBtn = JButton("Save to List Only").apply {
            toolTipText = "Store this IP and Port in history without initiating connection now"
            addActionListener {
                val ip = ipField.text.trim()
                val port = portField.text.trim().toIntOrNull() ?: 5555
                val name = nameField.text.trim()
                val auto = autoReconnectCheckBox.isSelected
                if (WirelessAdbManager.instance.isValidIp(ip) && WirelessAdbManager.instance.isValidPort(port.toString())) {
                    AdbSettingsState.instance.saveDevice(ip, port, name, auto)
                    loadHistory()
                    Messages.showInfoMessage("Saved $ip:$port to connection history.", "Saved Device")
                } else {
                    Messages.showWarningDialog("Please enter a valid IP address and port before saving.", "Invalid Input")
                }
            }
        }

        val deleteBtn = JButton("Delete Selected", AllIcons.Actions.Cancel).apply {
            toolTipText = "Remove selected device from history"
            addActionListener {
                val row = historyTable.selectedRow
                if (row in 0 until historyTable.rowCount) {
                    val ip = historyTableModel.getValueAt(row, 1)?.toString() ?: ""
                    val port = historyTableModel.getValueAt(row, 2)?.toString()?.toIntOrNull() ?: 5555
                    AdbSettingsState.instance.removeSavedDevice(ip, port)
                    loadHistory()
                } else {
                    Messages.showInfoMessage("Please select a device from the table to delete.", "Delete Saved Device")
                }
            }
        }

        val formAndActionPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(inputForm)
            val btnRow = JPanel(FlowLayout(FlowLayout.RIGHT, 4, 2)).apply {
                add(saveOnlyBtn)
                add(deleteBtn)
            }
            add(btnRow)
        }

        val historyPanel = JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder("Previous & Saved Connections (Click to select)")
            val scroll = JBScrollPane(historyTable).apply {
                preferredSize = Dimension(460, 130)
            }
            add(scroll, BorderLayout.CENTER)
        }

        historyTable.selectionModel.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                selectRowInForm(historyTable.selectedRow)
            }
        }

        historyTable.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) {
                    doOKAction()
                }
            }
        })

        connectPanel.add(formAndActionPanel, BorderLayout.NORTH)
        connectPanel.add(historyPanel, BorderLayout.CENTER)

        // Tab 2: Pair (Android 11+)
        val pairPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Device IP:"), ipPairField, 1, false)
            .addLabeledComponent(JBLabel("Pairing Port:"), portPairField, 1, false)
            .addLabeledComponent(JBLabel("Pairing Code (6 digits):"), pairingCodeField, 1, false)
            .addComponent(JBLabel("<html><small>Found in <b>Settings &gt; Developer options &gt; Wireless debugging &gt; Pair device with pairing code</b>.</small></html>"))
            .addComponentFillVertically(JPanel(), 0)
            .panel

        tabbedPane.addTab("Connect & History", connectPanel)
        tabbedPane.addTab("Pair (Android 11+)", pairPanel)

        root.add(tabbedPane, BorderLayout.CENTER)
        return root
    }

    override fun doValidate(): ValidationInfo? {
        val wireless = WirelessAdbManager.instance
        if (tabbedPane.selectedIndex == 0) {
            val ip = ipField.text.trim()
            val portStr = portField.text.trim()

            if (!wireless.isValidIp(ip)) {
                return ValidationInfo("Please enter a valid IPv4 address (e.g., 192.168.1.50).", ipField)
            }
            if (!wireless.isValidPort(portStr)) {
                return ValidationInfo("Please enter a valid port number between 1 and 65535.", portField)
            }
        } else if (tabbedPane.selectedIndex == 1) {
            val ip = ipPairField.text.trim()
            val portStr = portPairField.text.trim()
            val code = pairingCodeField.text.trim()

            if (!wireless.isValidIp(ip)) {
                return ValidationInfo("Please enter a valid IPv4 address for pairing.", ipPairField)
            }
            if (!wireless.isValidPort(portStr)) {
                return ValidationInfo("Please enter a valid pairing port.", portPairField)
            }
            if (code.length < 6) {
                return ValidationInfo("Please enter the 6-digit pairing code.", pairingCodeField)
            }
        }
        return null
    }

    override fun doOKAction() {
        val wireless = WirelessAdbManager.instance
        if (tabbedPane.selectedIndex == 0) {
            val ip = ipField.text.trim()
            val port = portField.text.trim().toIntOrNull() ?: 5555
            val name = nameField.text.trim()

            val remember = rememberCheckBox.isSelected
            if (remember) {
                AdbSettingsState.instance.saveDevice(ip, port, name, autoReconnectCheckBox.isSelected)
            }

            wireless.connect(ip = ip, port = port, deviceName = name, project = project, remember = remember)
        } else if (tabbedPane.selectedIndex == 1) {
            val ip = ipPairField.text.trim()
            val port = portPairField.text.trim().toIntOrNull() ?: 5555
            val code = pairingCodeField.text.trim()
            AdbSettingsState.instance.saveDevice(ip, port, "Paired Device")
            wireless.pair(ip, port, code, project)
        }
        super.doOKAction()
    }
}
