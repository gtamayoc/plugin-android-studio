package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.model.ConnectionType
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import io.github.gtamayoc.devtoolbox.adb.settings.SavedWirelessDevice
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture
import java.util.concurrent.TimeUnit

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
            if (result.isConnected) {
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

    /** Empareja un dispositivo. No lo guarda: el puerto de emparejamiento es temporal y no sirve para conectar. */
    fun pair(ip: String, port: Int, pairingCode: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val target = "${ip.trim()}:$port"
        val notifications = AdbNotificationService.instance
        notifications.showInfo(PAIRING_TITLE, "Pairing with $target...", project)

        return AdbCommandExecutor.instance.executeAsync(listOf("pair", target, pairingCode.trim())).thenApply { result ->
            if (result.isSuccess && "successfully paired" in result.stdout.lowercase()) {
                val message = "Successfully paired with $target.\nIf the device does not appear in the list, connect to it with " +
                        "the port shown on its 'Wireless debugging' screen, which is not the pairing port."
                notifications.showInfo(PAIRING_TITLE, message, project)
                DeviceManagerService.instance.refreshDevices()
            } else {
                notifications.showError("$PAIRING_TITLE Failed", "Failed to pair with $target:\n${result.fullOutput}", project)
            }
            result
        }
    }

    /** Busca la dirección IP del dispositivo en su red Wi-Fi. */
    fun getDeviceWifiIp(serial: String): CompletableFuture<String?> =
        IP_QUERIES.fold(completedFuture(null)) { previous, (command, findIp) ->
            previous.thenCompose { ip ->
                if (ip != null) return@thenCompose completedFuture(ip)
                AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "shell") + command)
                    .thenApply { result -> findIp(result.stdout)?.takeIf(::isValidIp) }
            }
        }

    /** Pasa a Wi-Fi un dispositivo conectado por USB y lo guarda para reconectarlo después. */
    fun autoConnectUsbDevice(serial: String, deviceName: String = "", project: Project? = null): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        if (ConnectionType.fromSerial(serial) == ConnectionType.WIFI) {
            notifications.showWarning(AUTO_TITLE, "$serial is already connected over Wi-Fi.", project)
            return completedFuture(false)
        }

        notifications.showInfo(AUTO_TITLE, "Detecting Wi-Fi IP on device $serial...", project)
        return getDeviceWifiIp(serial).thenCompose { ip ->
            if (ip == null) {
                val message = "Could not detect a Wi-Fi IP on $serial. Please make sure the device is connected to the same " +
                        "Wi-Fi network as this computer."
                notifications.showError("$AUTO_TITLE Failed", message, project)
                return@thenCompose completedFuture(false)
            }
            notifications.showInfo(AUTO_TITLE, "Detected IP: $ip. Switching to TCP/IP mode on port $DEFAULT_PORT...", project)
            AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "tcpip", "$DEFAULT_PORT")).thenCompose { switched ->
                if (!switched.isSuccess) {
                    notifications.showError("$AUTO_TITLE Failed", "Failed to switch to tcpip mode:\n${switched.fullOutput}", project)
                    completedFuture(false)
                } else {
                    connectAfterRestart(serial, ip, deviceName, project)
                }
            }
        }
    }

    /** El dispositivo tarda un momento en aceptar conexiones. Mientras se espera no se ocupa ningún hilo. */
    private fun connectAfterRestart(serial: String, ip: String, deviceName: String, project: Project?): CompletableFuture<Boolean> {
        val executor = AppExecutorUtil.getAppExecutorService()
        val delayed = CompletableFuture.delayedExecutor(RESTART_DELAY_MS, TimeUnit.MILLISECONDS, executor)
        return CompletableFuture.supplyAsync({ connect(ip, DEFAULT_PORT, deviceName, project) }, delayed)
            .thenCompose { it }
            .thenApply { result ->
                if (result.isConnected) {
                    val message = "Device $serial successfully connected via Wi-Fi at $ip:$DEFAULT_PORT!\nYou can now unplug the USB cable."
                    AdbNotificationService.instance.showInfo("Wireless ADB Ready", message, project)
                }
                result.isConnected
            }
    }

    /** Conecta todos los dispositivos guardados y devuelve cuántos respondieron. */
    fun reconnectAllSavedDevices(project: Project? = null): CompletableFuture<Int> {
        val saved = AdbSettingsState.instance.savedDevices.toList()
        val notifications = AdbNotificationService.instance
        if (saved.isEmpty()) {
            notifications.showInfo("Wireless ADB", "No saved Wi-Fi devices found to reconnect.", project)
            return completedFuture(0)
        }

        notifications.showInfo("Wireless ADB", "Reconnecting ${saved.size} saved Wi-Fi devices...", project)
        return reconnect(saved).thenApply { connected ->
            notifications.showInfo("Wireless ADB", "Reconnected ${connected.size} / ${saved.size} devices.", project)
            DeviceManagerService.instance.refreshDevices()
            connected.size
        }
    }

    /** Conecta los dispositivos guardados con reconexión automática. Si no hay ninguno, no ejecuta `adb`. */
    fun reconnectAutoReconnectDevices(project: Project? = null): CompletableFuture<Int> =
        reconnect(AdbSettingsState.instance.savedDevices.filter { it.autoReconnect }).thenApply { connected ->
            if (connected.isNotEmpty()) {
                val names = connected.joinToString { it.displayName }
                AdbNotificationService.instance.showInfo(
                    "Auto-Reconnect", "Auto-connected ${connected.size} device(s):\n$names", project
                )
                DeviceManagerService.instance.refreshDevices()
            }
            connected.size
        }

    /** Conecta [devices] a la vez y devuelve los que respondieron. */
    private fun reconnect(devices: List<SavedWirelessDevice>): CompletableFuture<List<SavedWirelessDevice>> {
        val results = devices.map { AdbCommandExecutor.instance.executeAsync(listOf("connect", it.target)) }
        return CompletableFuture.allOf(*results.toTypedArray())
            .thenApply { devices.filterIndexed { index, _ -> results[index].join().isConnected } }
    }

    /** `adb connect` puede terminar con código 0 sin haber conectado. */
    private val AdbCommandResult.isConnected: Boolean
        get() = isSuccess && "connected to" in stdout

    companion object {
        private const val PAIRING_TITLE = "Wireless ADB Pairing"
        private const val AUTO_TITLE = "Auto Wi-Fi Connect"
        private const val DEFAULT_PORT = 5555
        private const val RESTART_DELAY_MS = 1200L

        private val ADDRESS = Regex("""\binet ([0-9.]+)/""")
        private val ROUTE = Regex("""\bdev (\S+).*\bsrc ([0-9.]+)""")

        /** Interfaces de datos móviles, VPN y anclaje por USB: el equipo no llega a ellas por Wi-Fi. */
        private val NOT_WIFI = Regex("^(rmnet|ccmni|pdp|ppp|wwan|v4-|clat|tun|usb|rndis|dummy|lo)")

        /** Comandos que pueden dar la IP, del más preciso al más general, y cómo leerla en su salida. */
        private val IP_QUERIES = listOf<Pair<List<String>, (String) -> String?>>(
            listOf("ip", "-f", "inet", "addr", "show", "wlan0") to ::ipFromAddress,
            listOf("getprop", "dhcp.wlan0.ipaddress") to { it.trim() },
            listOf("ip", "route") to ::ipFromRoutes
        )

        internal fun ipFromAddress(output: String): String? = ADDRESS.find(output)?.groupValues?.get(1)

        /** IP de la interfaz `wlan` o, si no hay ninguna, de otra que no esté en [NOT_WIFI]. */
        internal fun ipFromRoutes(output: String): String? {
            val routes = output.lines().mapNotNull { ROUTE.find(it)?.destructured }
                .map { (device, ip) -> device to ip }
                .filterNot { (device, _) -> NOT_WIFI.containsMatchIn(device) }
            return (routes.firstOrNull { (device, _) -> device.startsWith("wlan") } ?: routes.firstOrNull())?.second
        }

        val instance: WirelessAdbManager
            get() = ApplicationManager.getApplication().getService(WirelessAdbManager::class.java)
    }
}
