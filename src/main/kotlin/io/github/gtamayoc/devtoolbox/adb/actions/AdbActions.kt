package io.github.gtamayoc.devtoolbox.adb.actions

import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import io.github.gtamayoc.devtoolbox.adb.service.AdbNotificationService
import io.github.gtamayoc.devtoolbox.adb.service.AdbPathResolver
import io.github.gtamayoc.devtoolbox.adb.service.AdbServerManager
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceNetworkService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceSystemService
import io.github.gtamayoc.devtoolbox.adb.service.PermissionService
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.service.thenOnUiThread
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.ui.AddSavedDeviceDialog
import io.github.gtamayoc.devtoolbox.adb.ui.ConnectWifiDialog
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.wm.WindowManager
import javax.swing.SwingUtilities

fun resolveActiveProject(e: AnActionEvent?): Project? {
    if (e != null) {
        val proj = e.project ?: e.getData(CommonDataKeys.PROJECT)
        if (proj != null && proj.isOpen && !proj.isDisposed) {
            return proj
        }
    }

    val openProjects = ProjectManager.getInstance().openProjects.filter { it.isOpen && !it.isDisposed }
    if (openProjects.size == 1) return openProjects[0]

    try {
        val focusedWindow = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow
        if (focusedWindow != null) {
            val windowManager = WindowManager.getInstance()
            for (p in openProjects) {
                val frame = windowManager.getFrame(p)
                if (frame != null && (frame == focusedWindow || SwingUtilities.isDescendingFrom(focusedWindow, frame))) {
                    return p
                }
            }
        }
    } catch (_: Throwable) {
    }

    return openProjects.firstOrNull()
}

/** Acción sobre un dispositivo: lo busca en segundo plano y continúa en el hilo de interfaz. */
abstract class BaseDeviceAction(text: String, description: String) : AnAction(text, description, null) {
    override fun update(e: AnActionEvent) {
        // Keep action enabled so menus and submenus are always open and accessible
        e.presentation.isEnabled = true
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    final override fun actionPerformed(e: AnActionEvent) {
        val project = resolveActiveProject(e)
        DeviceManagerService.instance.findActiveDevice().thenOnUiThread(project) { device ->
            if (device == null || !device.isOnline) {
                Messages.showWarningDialog(
                    "No online Android device detected via ADB.\nPlease connect a device via USB or Wi-Fi (Tools -> Dev Toolbox -> ADB -> Connect via Wi-Fi).",
                    templatePresentation.text ?: "ADB Action"
                )
            } else {
                perform(device, project)
            }
        }
    }

    protected abstract fun perform(device: AdbDevice, project: Project?)
}

/** Acción sobre la app del proyecto: además del dispositivo, necesita detectar el paquete. */
abstract class BaseAppAction(text: String, description: String) : BaseDeviceAction(text, description) {
    final override fun perform(device: AdbDevice, project: Project?) {
        AppActionService.instance.detectCurrentProjectPackage(project, device.serial).thenOnUiThread(project) { pkg ->
            if (pkg.isEmpty()) {
                val projName = project?.name ?: "active project"
                Messages.showWarningDialog(
                    "No target Android application package detected for project '$projName'.\nConfigure it in the Dev Toolbox ADB tab.",
                    templatePresentation.text ?: "ADB Action"
                )
            } else {
                perform(device.serial, pkg, project)
            }
        }
    }

    protected abstract fun perform(serial: String, pkg: String, project: Project?)
}

// ----------------- Server & Connection Actions -----------------

class RestartAdbServerAction : AnAction("Restart ADB Server", "Kill and restart the local ADB daemon", null) {
    override fun actionPerformed(e: AnActionEvent) {
        AdbServerManager.instance.restartServer(e.project)
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}

class ConnectWifiAction : AnAction("Connect via Wi-Fi...", "Connect or pair a wireless device over TCP/IP", null) {
    override fun actionPerformed(e: AnActionEvent) {
        ConnectWifiDialog(e.project).show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}

class AutoConnectUsbWifiAction : BaseDeviceAction("Switch USB to Wi-Fi (Auto)", "Detect IP, enable TCP/IP, and connect wirelessly") {
    override fun perform(device: AdbDevice, project: Project?) {
        WirelessAdbManager.instance.autoConnectUsbDevice(device.serial, device.model, project)
    }
}

class ReconnectSavedDevicesAction : AnAction("Reconnect Saved Wi-Fi Devices", "Reconnect all previously saved wireless devices", null) {
    override fun actionPerformed(e: AnActionEvent) {
        WirelessAdbManager.instance.reconnectAllSavedDevices(e.project)
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}

class AddSavedDeviceAction : AnAction("Add Saved Wi-Fi Device...", "Add a new device to saved wireless catalog", null) {
    override fun actionPerformed(e: AnActionEvent) {
        AddSavedDeviceDialog(e.project).show()
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}

class DisconnectDeviceAction : AnAction("Disconnect Current Device", "Disconnect Wi-Fi connection or hide USB device", null) {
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
        val device = DeviceManagerService.instance.selectedDevice
            ?: DeviceManagerService.instance.getDevices().firstOrNull()
        e.presentation.isEnabled = true
        if (device != null) {
            e.presentation.text = if (device.isWifi) "Disconnect ${device.serial}" else "Hide/Remove ${device.serial}"
        } else {
            e.presentation.text = "Disconnect Current Device"
        }
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}

class UnhideDevicesAction : AnAction("Clear Hidden Devices", "Restore all ignored/hidden devices to the active list", null) {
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

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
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
        val confirm = Messages.showYesNoDialog(
            "Uninstall $pkg from $serial?",
            "Confirm Uninstall",
            Messages.getQuestionIcon()
        )
        if (confirm == Messages.YES) {
            AppActionService.instance.uninstall(serial, pkg, project = project)
        }
    }
}

class InspectFocusedAppAction : BaseDeviceAction("Inspect Top Focused App", "Detect which package and activity is currently visible") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        AppActionService.instance.getCurrentFocusedActivity(serial).thenOnUiThread(project) { comp ->
            if (comp != null) {
                val pkg = comp.split("/").first()
                if (project != null) {
                    AppActionService.instance.setProjectPackage(project, pkg)
                } else {
                    AdbSettingsState.instance.lastSelectedPackage = pkg
                }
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
        val serial = device.serial
        DeviceNetworkService.instance.disableWifi(serial, project = project)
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
        val serial = device.serial
        val confirm = Messages.showYesNoDialog("Enable Airplane Mode? (Select No to disable)", "Airplane Mode", Messages.getQuestionIcon())
        DeviceSystemService.instance.toggleAirplaneMode(serial, enable = (confirm == Messages.YES), project = project)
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

class KeyWakeUnlockAction : BaseDeviceAction("Wake & Unlock Device", "Wake screen and dismiss lock screen") {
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
        val serial = device.serial
        val choice = Messages.showYesNoDialog("Set animations to 0x (Fast Testing)? Select No to restore 1x.", "System Animations", Messages.getQuestionIcon())
        val scale = if (choice == Messages.YES) 0f else 1f
        DeviceSystemService.instance.setAnimationsScale(serial, scale, project)
    }
}

class ResetScreenAction : BaseDeviceAction("Reset Screen Density & Size", "Restore default screen size and density") {
    override fun perform(device: AdbDevice, project: Project?) {
        val serial = device.serial
        DeviceSystemService.instance.resetScreenResolution(serial, project)
    }
}

// ----------------- Quick Operations Popup (Ctrl+Alt+Shift+A) -----------------

class AdbQuickMenuAction : AnAction("ADB Operations Popup...", "Quick popup of all ADB actions", null) {
    override fun actionPerformed(e: AnActionEvent) {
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

        val popup = JBPopupFactory.getInstance().createActionGroupPopup(
            "ADB Operations Popup",
            group,
            e.dataContext,
            JBPopupFactory.ActionSelectionAid.NUMBERING,
            true
        )
        popup.showInBestPositionFor(e.dataContext)
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
