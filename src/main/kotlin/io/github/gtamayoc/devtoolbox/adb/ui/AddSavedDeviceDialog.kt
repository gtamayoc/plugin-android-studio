package io.github.gtamayoc.devtoolbox.adb.ui

import io.github.gtamayoc.devtoolbox.adb.service.AdbNotificationService
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import javax.swing.JComponent
import javax.swing.JPanel

class AddSavedDeviceDialog(private val project: Project?) : DialogWrapper(project) {

    private val nameField = JBTextField(18)

    /** Los tests llegan desde aquí al resto del diálogo. */
    internal val ipField = JBTextField(18)
    private val portField = JBTextField("5555", 6)
    private val autoReconnectCheckBox = JBCheckBox("Auto-reconnect on IDE startup", false)
    private val connectNowCheckBox = JBCheckBox("Connect immediately after saving", true)

    init {
        title = "Add Saved Wireless Device"
        init()
    }

    override fun createCenterPanel(): JComponent {
        val root = JPanel(BorderLayout()).apply {
            preferredSize = Dimension(380, 180)
            border = JBUI.Borders.empty(8)
        }

        val form = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("Device Alias / Name:"), nameField, 1, false)
            .addLabeledComponent(JBLabel("IP Address (IPv4):"), ipField, 1, false)
            .addLabeledComponent(JBLabel("Port:"), portField, 1, false)
            .addComponent(autoReconnectCheckBox)
            .addComponent(connectNowCheckBox)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        root.add(form, BorderLayout.CENTER)
        return root
    }

    override fun doValidate(): ValidationInfo? {
        val wireless = WirelessAdbManager.instance
        val ip = ipField.text.trim()
        val portStr = portField.text.trim()

        if (ip.isEmpty()) {
            return ValidationInfo("Please enter an IP address.", ipField)
        }
        if (!wireless.isValidIp(ip)) {
            return ValidationInfo("Invalid IPv4 address format (e.g. 192.168.1.100).", ipField)
        }
        if (!wireless.isValidPort(portStr)) {
            return ValidationInfo("Port must be an integer between 1 and 65535.", portField)
        }
        return null
    }

    /** El diálogo solo llama a este método si [doValidate] no encuentra errores. */
    override fun doOKAction() {
        val ip = ipField.text.trim()
        val port = portField.text.trim().toInt()
        val name = nameField.text.trim()
        val autoReconnect = autoReconnectCheckBox.isSelected
        val connectNow = connectNowCheckBox.isSelected

        AdbSettingsState.instance.saveDevice(ip, port, name, autoReconnect)
        AdbNotificationService.instance.showInfo(
            "Saved Device Added",
            "Device '${if (name.isNotBlank()) name else "$ip:$port"}' saved successfully." +
                    if (autoReconnect) " (Auto-reconnect enabled)" else "",
            project
        )

        super.doOKAction()

        if (connectNow) {
            WirelessAdbManager.instance.connect(ip, port, name, project)
        }
    }
}
