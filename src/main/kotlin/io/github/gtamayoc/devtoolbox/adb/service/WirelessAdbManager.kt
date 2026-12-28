package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class WirelessAdbManager {

    private val ipRegex = Regex("""^((25[0-5]|(2[0-4]|1\d|[1-9]|)\d)\.){3}(25[0-5]|(2[0-4]|1\d|[1-9]|)\d)$""")

    fun isValidIp(ip: String): Boolean {
        val trimmed = ip.trim()
        if (!ipRegex.matches(trimmed)) return false
        val parts = trimmed.split(".")
        return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }
    }

    fun isValidPort(portStr: String): Boolean {
        val port = portStr.trim().toIntOrNull() ?: return false
        return port in 1..65535
    }

    /** Conecta por Wi-Fi. Con [remember] en false, el dispositivo no se guarda ni se modifica en la lista. */
    fun connect(
        ip: String,
        port: Int = 5555,
        deviceName: String = "",
        project: Project? = null,
        remember: Boolean = true
    ): CompletableFuture<AdbCommandResult> {
        val cleanIp = ip.trim()
        val target = "$cleanIp:$port"
        val notifications = AdbNotificationService.instance

        // Save immediately to persistent settings so user input is never lost
        if (remember) AdbSettingsState.instance.saveDevice(cleanIp, port, deviceName)

        notifications.showInfo("Wireless ADB", "Connecting to $target...", project)

        return AdbCommandExecutor.instance.executeAsync(listOf("connect", target)).thenApply { result ->
            if (result.isSuccess && (result.stdout.contains("connected to") || result.stdout.contains("already connected"))) {
                // Update timestamp on success
                if (remember) AdbSettingsState.instance.saveDevice(cleanIp, port, deviceName)
                notifications.showInfo("Wireless ADB", "Successfully connected to $target", project)
                DeviceManagerService.instance.refreshDevices()
            } else {
                notifications.showError(
                    "Wireless ADB Connection Failed",
                    "Could not connect to $target:\n${result.fullOutput}" +
                            if (remember) "\n\n(Target saved to previous connections)" else "",
                    project
                )
            }
            result
        }
    }

    fun disconnect(target: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        return AdbCommandExecutor.instance.executeAsync(listOf("disconnect", target.trim())).thenApply { result ->
            if (result.isSuccess) {
                notifications.showInfo("Wireless ADB", "Disconnected from $target", project)
                DeviceManagerService.instance.refreshDevices()
            } else {
                notifications.showWarning("Wireless ADB", "Disconnect result:\n${result.fullOutput}", project)
            }
            result
        }
    }

    fun pair(ip: String, port: Int, pairingCode: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val cleanIp = ip.trim()
        val cleanCode = pairingCode.trim()
        val target = "$cleanIp:$port"
        val notifications = AdbNotificationService.instance

        // Save pairing target
        AdbSettingsState.instance.saveDevice(cleanIp, port, "Paired Device")

        notifications.showInfo("Wireless ADB Pairing", "Pairing with $target...", project)

        return AdbCommandExecutor.instance.executeAsync(listOf("pair", target, cleanCode)).thenApply { result ->
            if (result.isSuccess && result.stdout.lowercase().contains("successfully paired")) {
                AdbSettingsState.instance.saveDevice(cleanIp, port, "Paired Device")
                notifications.showInfo("Wireless ADB Pairing", "Successfully paired with $target!", project)
                DeviceManagerService.instance.refreshDevices()
            } else {
                notifications.showError(
                    "Wireless ADB Pairing Failed",
                    "Failed to pair with $target:\n${result.fullOutput}",
                    project
                )
            }
            result
        }
    }

    /**
     * Resolves the Wi-Fi IP address of an attached USB device using shell queries.
     */
    fun getDeviceWifiIp(serial: String): CompletableFuture<String?> {
        val executor = AdbCommandExecutor.instance
        // Strategy 1: ip -f inet addr show wlan0
        return executor.executeAsync(listOf("-s", serial, "shell", "ip", "-f", "inet", "addr", "show", "wlan0"))
            .thenCompose { res1 ->
                val ipMatch = Regex("""inet\s+([0-9.]+)/\d+""").find(res1.stdout)
                if (ipMatch != null && isValidIp(ipMatch.groupValues[1])) {
                    CompletableFuture.completedFuture(ipMatch.groupValues[1])
                } else {
                    // Strategy 2: getprop dhcp.wlan0.ipaddress
                    executor.executeAsync(listOf("-s", serial, "shell", "getprop", "dhcp.wlan0.ipaddress"))
                        .thenCompose { res2 ->
                            val ip2 = res2.stdout.trim()
                            if (isValidIp(ip2)) {
                                CompletableFuture.completedFuture(ip2)
                            } else {
                                // Strategy 3: ip route
                                executor.executeAsync(listOf("-s", serial, "shell", "ip", "route"))
                                    .thenApply { res3 ->
                                        val routeMatch = Regex("""src\s+([0-9.]+)""").find(res3.stdout)
                                        if (routeMatch != null && isValidIp(routeMatch.groupValues[1]) && routeMatch.groupValues[1] != "127.0.0.1") {
                                            routeMatch.groupValues[1]
                                        } else {
                                            null
                                        }
                                    }
                            }
                        }
                }
            }
    }

    /**
     * Automates 1-Click Wi-Fi switch for a USB attached device:
     * 1. Detects device's local Wi-Fi IP address
     * 2. Runs `adb -s <serial> tcpip 5555`
     * 3. Runs `adb connect <ip>:5555`
     * 4. Saves device to history
     */
    fun autoConnectUsbDevice(
        serial: String,
        deviceName: String = "",
        project: Project? = null
    ): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("Auto Wi-Fi Connect", "Detecting Wi-Fi IP on device $serial...", project)

        return getDeviceWifiIp(serial).thenCompose { ip ->
            if (ip == null) {
                notifications.showError(
                    "Auto Wi-Fi Connect Failed",
                    "Could not detect a Wi-Fi IP on $serial. Please make sure the device is connected to the same Wi-Fi network as this computer.",
                    project
                )
                CompletableFuture.completedFuture(false)
            } else {
                notifications.showInfo("Auto Wi-Fi Connect", "Detected IP: $ip. Switching to TCP/IP mode on port 5555...", project)
                AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "tcpip", "5555")).thenCompose { tcpipRes ->
                    if (!tcpipRes.isSuccess) {
                        notifications.showError("Auto Wi-Fi Connect Failed", "Failed to switch to tcpip mode:\n${tcpipRes.fullOutput}", project)
                        CompletableFuture.completedFuture(false)
                    } else {
                        // Pause briefly for daemon socket to initialize
                        CompletableFuture.runAsync { Thread.sleep(1200) }.thenCompose {
                            connect(ip, 5555, deviceName, project).thenApply { connectRes ->
                                val success = connectRes.isSuccess && (connectRes.stdout.contains("connected to") || connectRes.stdout.contains("already connected"))
                                if (success) {
                                    notifications.showInfo(
                                        "Wireless ADB Ready",
                                        "Device $serial successfully connected via Wi-Fi at $ip:5555!\nYou can now unplug the USB cable.",
                                        project
                                    )
                                }
                                success
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Reconnects all saved/favorite wireless devices in 1 click.
     */
    fun reconnectAllSavedDevices(project: Project? = null): CompletableFuture<Int> {
        val saved = AdbSettingsState.instance.savedDevices
        if (saved.isEmpty()) {
            AdbNotificationService.instance.showInfo("Wireless ADB", "No saved Wi-Fi devices found to reconnect.", project)
            return CompletableFuture.completedFuture(0)
        }

        val notifications = AdbNotificationService.instance
        notifications.showInfo("Wireless ADB", "Reconnecting ${saved.size} saved Wi-Fi devices...", project)

        val futures = saved.map { dev ->
            AdbCommandExecutor.instance.executeAsync(listOf("connect", dev.target)).thenApply { res ->
                if (res.isSuccess && res.stdout.contains("connected to")) 1 else 0
            }
        }

        return CompletableFuture.allOf(*futures.toTypedArray()).thenApply {
            val connectedCount = futures.sumOf { it.join() }
            notifications.showInfo("Wireless ADB", "Reconnected $connectedCount / ${saved.size} devices.", project)
            DeviceManagerService.instance.refreshDevices()
            connectedCount
        }
    }


    fun reconnectAutoReconnectDevices(project: Project? = null): CompletableFuture<Int> {
        val targets = AdbSettingsState.instance.savedDevices.filter { it.autoReconnect }
        if (targets.isEmpty()) return CompletableFuture.completedFuture(0)

        val notifications = AdbNotificationService.instance
        val futures = targets.map { dev ->
            AdbCommandExecutor.instance.executeAsync(listOf("connect", dev.target)).thenApply { res ->
                val ok = res.isSuccess && (res.stdout.contains("connected to") || res.stdout.contains("already connected"))
                if (ok) dev.displayName else null
            }
        }
        return CompletableFuture.allOf(*futures.toTypedArray()).thenApply {
            val connectedNames = futures.mapNotNull { it.join() }
            val count = connectedNames.size
            if (count > 0) {
                notifications.showInfo(
                    "Auto-Reconnect",
                    "Auto-connected $count device(s):\n${connectedNames.joinToString(", ")}",
                    project
                )
                DeviceManagerService.instance.refreshDevices()
            }
            count
        }
    }

    companion object {
        val instance: WirelessAdbManager
            get() = ApplicationManager.getApplication().getService(WirelessAdbManager::class.java)
    }
}
