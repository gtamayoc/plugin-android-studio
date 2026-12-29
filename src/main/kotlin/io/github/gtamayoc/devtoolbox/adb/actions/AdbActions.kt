package io.github.gtamayoc.devtoolbox.adb.actions

import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import io.github.gtamayoc.devtoolbox.adb.service.AdbNotificationService
import io.github.gtamayoc.devtoolbox.adb.service.AdbServerManager
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceNetworkService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceSystemService
import io.github.gtamayoc.devtoolbox.adb.service.PermissionService
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.service.confirm
import io.github.gtamayoc.devtoolbox.adb.service.thenOnUiThread
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.ui.AddSavedDeviceDialog
import io.github.gtamayoc.devtoolbox.adb.ui.ConnectWifiDialog
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.DataKey
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.ListPopup
import com.intellij.openapi.wm.IdeFocusManager
import java.util.concurrent.CompletableFuture.completedFuture

/**
 * Proyecto de la acción o, si se lanza desde una ventana sin proyecto, el de la última ventana usada. Si no se sabe cuál
 * es, no se elige uno cualquiera: la acción cambiaría la app de otro proyecto.
 */
internal fun resolveActiveProject(e: AnActionEvent): Project? =
    e.project
        ?: IdeFocusManager.getGlobalInstance().lastFocusedFrame?.project
        ?: ProjectManager.getInstance().openProjects.singleOrNull()

/** Devuelve true o false según el botón pulsado, o null si se cancela o se cierra el diálogo. */
private fun chooseEnableOrDisable(project: Project?, title: String, message: String, yes: String, no: String): Boolean? =
    when (Messages.showYesNoCancelDialog(project, message, title, yes, no, Messages.getCancelButton(), Messages.getQuestionIcon())) {
        Messages.YES -> true
        Messages.NO -> false
        else -> null
    }

/** Acción disponible también durante la indexación: `adb` no depende de los índices del IDE. */
abstract class AdbAction(text: String, description: String) : DumbAwareAction(text, description, null) {
    final override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}

/** Paquete escrito en el panel. Tiene prioridad sobre el guardado: el menú debe actuar sobre la app que se ve. */
internal val TARGET_PACKAGE: DataKey<String> = DataKey.create("io.github.gtamayoc.devtoolbox.targetPackage")

/** Busca el dispositivo en segundo plano y continúa con él en el hilo de interfaz. Si no hay ninguno, explica por qué. */
private fun AdbAction.withOnlineDevice(project: Project?, action: (AdbDevice) -> Unit) {
    val devices = DeviceManagerService.instance
    devices.findActiveDevice().thenOnUiThread(project) { device ->
        if (device != null && device.isOnline) {
            action(device)
        } else {
            val error = devices.lastError
            val message = if (error != null) "ADB could not list the devices:\n$error" else
                "No online Android device detected via ADB.\nPlease connect a device via USB or Wi-Fi (Tools -> Dev Toolbelt -> ADB -> Connect via Wi-Fi)."
            Messages.showWarningDialog(message, templatePresentation.text ?: "ADB Action")
        }
    }
}

/** Acción sobre un dispositivo. */
abstract class BaseDeviceAction(text: String, description: String) : AdbAction(text, description) {
    final override fun actionPerformed(e: AnActionEvent) {
        val project = resolveActiveProject(e)
        withOnlineDevice(project) { perform(it, project) }
    }

    protected abstract fun perform(device: AdbDevice, project: Project?)
}

/** Acción sobre una app: la escrita en el panel o, si no se lanza desde él, la del proyecto. */
abstract class BaseAppAction(text: String, description: String) : AdbAction(text, description) {
    final override fun actionPerformed(e: AnActionEvent) {
        val project = resolveActiveProject(e)
        val typed = e.getData(TARGET_PACKAGE).orEmpty().trim()
        val service = AppActionService.instance
        withOnlineDevice(project) { device ->
            service.setProjectPackage(project, typed)
            val target = if (typed.isEmpty()) service.detectCurrentProjectPackage(project, device.serial) else completedFuture(typed)
            target.thenOnUiThread(project) { pkg ->
                if (pkg.isEmpty()) {
                    val projName = project?.name ?: "active project"
                    Messages.showWarningDialog(
                        "No target Android application package detected for project '$projName'.\nConfigure it in the Dev Toolbelt ADB tab.",
                        templatePresentation.text ?: "ADB Action"
                    )
                } else {
                    perform(device.serial, pkg, project)
                }
            }
        }
    }

    protected abstract fun perform(serial: String, pkg: String, project: Project?)
}

// ----------------- Server & Connection Actions -----------------

class RestartAdbServerAction : AdbAction("Restart ADB Server", "Kill and restart the local ADB daemon") {
    override fun actionPerformed(e: AnActionEvent) {
        AdbServerManager.instance.restartServer(e.project)
    }
}

class ConnectWifiAction : AdbAction("Connect via Wi-Fi...", "Connect or pair a wireless device over TCP/IP") {
    override fun actionPerformed(e: AnActionEvent) {
        ConnectWifiDialog(e.project).show()
    }
}

class AutoConnectUsbWifiAction : BaseDeviceAction("Switch USB to Wi-Fi (Auto)", "Detect IP, enable TCP/IP, and connect wirelessly") {
    override fun perform(device: AdbDevice, project: Project?) {
        WirelessAdbManager.instance.autoConnectUsbDevice(device.serial, device.model, project)
    }
}

class ReconnectSavedDevicesAction : AdbAction("Reconnect Saved Wi-Fi Devices", "Reconnect all previously saved wireless devices") {
    override fun actionPerformed(e: AnActionEvent) {
        WirelessAdbManager.instance.reconnectAllSavedDevices(e.project)
    }
}

class AddSavedDeviceAction : AdbAction("Add Saved Wi-Fi Device...", "Add a new device to saved wireless catalog") {
    override fun actionPerformed(e: AnActionEvent) {
        AddSavedDeviceDialog(e.project).show()
    }
}

class DisconnectDeviceAction : AdbAction("Disconnect Current Device", "Disconnect Wi-Fi connection or hide USB device") {
    override fun actionPerformed(e: AnActionEvent) {
        val project = resolveActiveProject(e)
        DeviceManagerService.instance.findActiveDevice().thenOnUiThread(project) { device ->
            if (device == null) {
                Messages.showInfoMessage("No active device to disconnect.", "Disconnect Device")
            } else {
                DeviceManagerService.instance.disconnectOrRemoveDevice(device.serial, project)
            }
        }
    }

    override fun update(e: AnActionEvent) {
        // Sin sondeo la lista puede ser antigua: el menú no debe nombrar un dispositivo que quizá ya no está.
        val device = DeviceManagerService.instance.takeIf { it.isPolling }?.selectedDevice
        val text = when {
            device == null -> "Disconnect Current Device"
            device.isWifi -> "Disconnect ${device.serial}"
            else -> "Hide/Remove ${device.serial}"
        }
        // Los nombres de «Wireless debugging» contienen `_`, que en un menú marcaría un atajo de teclado.
        e.presentation.setText(text, false)
    }
}

class UnhideDevicesAction : AdbAction("Clear Hidden Devices", "Restore all ignored/hidden devices to the active list") {
    override fun actionPerformed(e: AnActionEvent) {
        DeviceManagerService.instance.unhideAllDevices()
        AdbNotificationService.instance.showInfo(
            "Devices Restored",
            "All hidden devices restored to the active device list.",
            e.project
        )
    }

    override fun update(e: AnActionEvent) {
        val ignored = AdbSettingsState.instance.ignoredDevices
        e.presentation.isEnabled = ignored.isNotEmpty()
        e.presentation.text = if (ignored.isNotEmpty()) "Clear Hidden Devices (${ignored.size})" else "Clear Hidden Devices"
    }
}

// ----------------- App Lifecycle & Tools Actions -----------------

class StartAppAction : BaseAppAction("ADB Start App", "Launch main activity of the application") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.startApp(serial, pkg, withDebugger = false, project = project)
    }
}

class RestartAppAction : BaseAppAction("ADB Restart App", "Force stop and restart the application") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.restartApp(serial, pkg, withDebugger = false, project = project)
    }
}

class KillAppAction : BaseAppAction("ADB Kill App", "Force stop the application process") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.killApp(serial, pkg, project = project)
    }
}

class ClearAppDataAction : BaseAppAction("ADB Clear App Data", "Run pm clear on the active package") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.clearData(serial, pkg, project = project)
    }
}

class ClearAppDataAndRestartAction : BaseAppAction("ADB Clear App Data and Restart", "Clear app data and relaunch") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.clearDataAndRestart(serial, pkg, withDebugger = false, project = project)
    }
}

class UninstallAppAction : BaseAppAction("ADB Uninstall App", "Uninstall the target application from device") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.uninstall(serial, pkg, project = project)
    }
}

class InspectFocusedAppAction : BaseDeviceAction("Inspect Top Focused App", "Detect which package and activity is currently visible") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        AppActionService.instance.getCurrentFocusedActivity(serial).thenOnUiThread(project) { comp ->
            if (comp != null) {
                val pkg = comp.split("/").first()
                AppActionService.instance.setProjectPackage(project, pkg)
                Messages.showInfoMessage("Current Focused Window:\n$comp\n\nTarget package set to: $pkg", "Focused App")
            } else {
                Messages.showWarningDialog("Could not determine current focused window.", "Focused App")
            }
        }
    }
}

class OpenAppSettingsAction : BaseAppAction("Open App in Android Settings", "Open system application details page") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.openAppSettings(serial, pkg, project)
    }
}

class AppMemoryInfoAction : BaseAppAction("Inspect App Memory (dumpsys meminfo)", "Dump memory usage to console") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.getAppMemoryInfo(serial, pkg, project)
    }
}

class ExtractApkAction : BaseAppAction("Extract / Pull Installed APK", "Download the installed APK from device to project") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        val destDir = project?.basePath ?: System.getProperty("user.home")
        AppActionService.instance.extractApk(serial, pkg, destDir, project)
    }
}

// ----------------- App Debugging Actions -----------------

class StartAppWithDebuggerAction : BaseAppAction("ADB Start App With Debugger", "Start app waiting for debugger") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.startApp(serial, pkg, withDebugger = true, project = project)
    }
}

class RestartAppWithDebuggerAction : BaseAppAction("ADB Restart App With Debugger", "Restart app waiting for debugger") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.restartApp(serial, pkg, withDebugger = true, project = project)
    }
}

class ClearDataAndRestartWithDebuggerAction : BaseAppAction("ADB Clear App Data and Restart App With Debugger", "Clear data and restart waiting for debugger") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        AppActionService.instance.clearDataAndRestart(serial, pkg, withDebugger = true, project = project)
    }
}

// ----------------- App Permission Actions -----------------

class GrantPermissionsAction : BaseAppAction("ADB Grant Permissions", "Grant all runtime permissions declared in manifest") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        PermissionService.instance.grantAllPermissions(serial, pkg, project = project)
    }
}

class RevokePermissionsAction : BaseAppAction("ADB Revoke Permissions", "Revoke all granted runtime permissions") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        PermissionService.instance.revokeAllPermissions(serial, pkg, project = project)
    }
}

class RevokePermissionsAndRestartAction : BaseAppAction("ADB Revoke Permissions and Restart", "Revoke permissions and restart app") {
    override fun perform(serial: String, pkg: String, project: Project?) {
        PermissionService.instance.revokePermissionsAndRestart(serial, pkg, project = project)
    }
}

// ----------------- Device Network Actions -----------------

class EnableWifiAction : BaseDeviceAction("ADB Enable Wi-Fi", "Enable Wi-Fi on the target device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceNetworkService.instance.enableWifi(serial, project = project)
    }
}

class DisableWifiAction : BaseDeviceAction("ADB Disable Wi-Fi", "Disable Wi-Fi on the target device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val question = "${device.serial} is connected over Wi-Fi. Disabling it will also disconnect the device from ADB.\n\n" +
                "Disable Wi-Fi?"
        if (device.isWifi && !confirm(project, "Disable Wi-Fi", question, "Disable Wi-Fi")) return
        DeviceNetworkService.instance.disableWifi(device.serial, project)
    }
}

class EnableMobileDataAction : BaseDeviceAction("ADB Enable Mobile Data", "Enable mobile data on the target device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceNetworkService.instance.enableMobileData(serial, project = project)
    }
}

class DisableMobileDataAction : BaseDeviceAction("ADB Disable Mobile Data", "Disable mobile data on the target device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceNetworkService.instance.disableMobileData(serial, project = project)
    }
}

class ToggleAirplaneModeAction : BaseDeviceAction("Toggle Airplane Mode", "Enable or disable airplane mode") {
    override fun perform(device: AdbDevice, project: Project?) {
        val warning = if (!device.isWifi) "" else
            "\n\nThe device is connected over Wi-Fi: enabling airplane mode will also disconnect it from ADB."
        val enable = chooseEnableOrDisable(
            project, "Airplane Mode", "Change airplane mode on ${device.serial}?$warning", "Enable", "Disable"
        ) ?: return
        DeviceSystemService.instance.toggleAirplaneMode(device.serial, enable, project)
    }
}

// ----------------- Device Hardware & Keys Actions -----------------

class KeyBackAction : BaseDeviceAction("Press Back Button", "Send KEYCODE_BACK (4) to device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.sendKeyEvent(serial, 4, "Back", project)
    }
}

class KeyHomeAction : BaseDeviceAction("Press Home Button", "Send KEYCODE_HOME (3) to device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.sendKeyEvent(serial, 3, "Home", project)
    }
}

class KeyAppSwitchAction : BaseDeviceAction("Press App Switch (Recents)", "Send KEYCODE_APP_SWITCH (187) to device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.sendKeyEvent(serial, 187, "App Switch", project)
    }
}

class KeyWakeUnlockAction : BaseDeviceAction("Wake and Unlock Device", "Wake screen and dismiss lock screen") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.wakeAndUnlock(serial, project)
    }
}

class KeyPowerAction : BaseDeviceAction("Power / Screen Off/On", "Send KEYCODE_POWER (26) to device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.sendKeyEvent(serial, 26, "Power", project)
    }
}

class SendTextInputAction : BaseDeviceAction("Send Text to Field...", "Type text into currently focused input field on device") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        val text = Messages.showInputDialog(project, "Enter text to type on device:", "Send Text via ADB", null)
        if (!text.isNullOrEmpty()) {
            DeviceSystemService.instance.sendText(serial, text, project)
        }
    }
}

class ToggleFastAnimationsAction : BaseDeviceAction("Toggle Fast Animations (0x / 1x)", "Disable all system animations for faster testing") {
    override fun perform(device: AdbDevice, project: Project?) {
        val disable = chooseEnableOrDisable(
            project, "System Animations", "Change the system animations on ${device.serial}?", "Disable (0x)", "Restore (1x)"
        ) ?: return
        DeviceSystemService.instance.setAnimationsScale(device.serial, if (disable) 0f else 1f, project)
    }
}

class ResetScreenAction : BaseDeviceAction("Reset Screen Density and Size", "Restore default screen size and density") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.resetScreenResolution(serial, project)
    }
}

// ----------------- Quick Operations Popup (Ctrl+Alt+Shift+A) -----------------

class AdbQuickMenuAction : AdbAction("ADB Operations Popup...", "Quick popup of all ADB actions") {
    override fun actionPerformed(e: AnActionEvent) = createPopup(e.dataContext).showInBestPositionFor(e.dataContext)

    /** Separado de mostrarlo: calcular su posición necesita una pantalla y los tests no la tienen. */
    internal fun createPopup(context: DataContext): ListPopup {
        val group = DefaultActionGroup().apply {
            // Permissions
            add(RevokePermissionsAction())
            add(RevokePermissionsAndRestartAction())
            add(GrantPermissionsAction())

            // Lifecycle
            add(UninstallAppAction())
            add(KillAppAction())
            add(StartAppAction())
            add(RestartAppAction())
            add(ClearAppDataAction())
            add(ClearAppDataAndRestartAction())

            // Debugging
            add(StartAppWithDebuggerAction())
            add(RestartAppWithDebuggerAction())
            add(ClearDataAndRestartWithDebuggerAction())

            addSeparator()

            // Network
            add(EnableWifiAction())
            add(DisableWifiAction())
            add(EnableMobileDataAction())
            add(DisableMobileDataAction())

            addSeparator()

            // Hardware & Navigation
            add(KeyBackAction())
            add(KeyHomeAction())
            add(KeyWakeUnlockAction())
            add(SendTextInputAction())

            addSeparator()

            // Wi-Fi connectivity & Device management
            add(AddSavedDeviceAction())
            add(DisconnectDeviceAction())
            add(UnhideDevicesAction())
            add(AutoConnectUsbWifiAction())
            add(ReconnectSavedDevicesAction())
            add(ConnectWifiAction())
            add(RestartAdbServerAction())
        }

        return JBPopupFactory.getInstance().createActionGroupPopup(
            "ADB Operations Popup",
            group,
            context,
            JBPopupFactory.ActionSelectionAid.NUMBERING,
            true
        )
    }
}
