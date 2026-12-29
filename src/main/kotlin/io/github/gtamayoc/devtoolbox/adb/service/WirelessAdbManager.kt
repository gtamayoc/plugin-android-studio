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
class WirelessAdbManager internal constructor(private val probe: DeviceProbe, private val ideRestartMs: Long) {

    /** Constructor que usa el IDE; el otro permite probar el servicio sin red ni esperas. */
    @Suppress("unused")
    constructor() : this(TcpDeviceProbe, IDE_RESTART_MS)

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

    /**
     * Conecta por Wi-Fi. Si el dispositivo responde pero [port] está cerrado, busca su puerto actual. Con [remember] en
     * false, el dispositivo no se guarda ni se modifica en la lista.
     */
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

        return inBackground { openConnection(cleanIp, port, searchPort = true, project) }.thenApply { attempt ->
            if (attempt.isConnected) {
                if (remember) AdbSettingsState.instance.updatePort(cleanIp, port, attempt.port)
                val change = attempt.portChange?.let { "\n$it" }.orEmpty()
                notifications.showInfo("Wireless ADB", "Successfully connected to $cleanIp:${attempt.port}$change", project)
                DeviceManagerService.instance.refreshDevices()
            } else {
                notifications.showError(
                    "Wireless ADB Connection Failed",
                    "Could not connect to $target:\n${attempt.explanation}" +
                            if (remember) "\n\n(Target saved to previous connections)" else "",
                    project
                )
            }
            attempt.result
        }
    }

    // ----------------- Intento de conexión -----------------

    /** Resultado de conectar. [port] es el puerto que se usó, que puede no ser el pedido. */
    private class Attempt(requestedPort: Int, val port: Int, val result: AdbCommandResult, advice: String) {

        val isConnected = result.isConnected

        val portChange = if (port == requestedPort) null else "The debugging port changed from $requestedPort to $port."

        /** Motivo del fallo y qué comprobar. */
        val explanation = "${result.fullOutput}\n$advice"
    }

    /** Antes de usar `adb` comprueba la red: `adb connect` tarda mucho en rendirse y no distingue los motivos. */
    private fun openConnection(ip: String, port: Int, searchPort: Boolean, project: Project?): Attempt {
        fun notTried(reason: String, advice: String): Attempt {
            AdbCommandExecutor.instance.log("$ip:$port: $reason")
            return Attempt(port, port, AdbCommandResult.notRun(reason), advice)
        }

        val state = probe.check(ip, port)
        if (state == PortState.UNREACHABLE) return notTried("$ip does not answer.", UNREACHABLE_ADVICE)
        val currentPort = if (state == PortState.OPEN) port else findPort(ip, port, searchPort, project)
        if (currentPort == null) {
            return notTried("$ip is on the network, but port $port is closed.", if (searchPort) DEBUGGING_OFF_ADVICE else SEARCH_ADVICE)
        }
        val result = AdbCommandExecutor.instance.executeSync(listOf("connect", "$ip:$currentPort"), CONNECT_TIMEOUT_SECONDS)
        return Attempt(port, currentPort, result, REJECTED_ADVICE)
    }

    /** Puerto de depuración actual: uno abierto que anuncie el dispositivo o, con [search], el que se encuentre. */
    private fun findPort(ip: String, closedPort: Int, search: Boolean, project: Project?): Int? {
        val services = AdbCommandExecutor.instance.executeSync(listOf("mdns", "services")).stdout
        // `adb` puede conservar anuncios antiguos y mostrarlos antes que el actual.
        val announced = announcedPorts(services, ip).filter { it != closedPort }.take(MAX_ANNOUNCED_PORTS)
        announced.firstOrNull { probe.check(ip, it) == PortState.OPEN }?.let { return it }
        if (!search) return null

        val message = "$ip is on the network, but port $closedPort is closed. Looking for its current debugging port. " +
                "This can take up to a minute..."
        AdbNotificationService.instance.showInfo("Wireless ADB", message, project)
        return probe.findAdbPort(ip)
    }

    private fun <T> inBackground(action: () -> T): CompletableFuture<T> =
        CompletableFuture.supplyAsync(action, AppExecutorUtil.getAppExecutorService())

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
                    val message = "Device $serial successfully connected via Wi-Fi at $ip!\nYou can now unplug the USB cable."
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
        return reconnect(saved, searchPort = true, project).thenApply { attempts ->
            val (connected, failed) = attempts.partition { (_, attempt) -> attempt.isConnected }
            val summary = "Reconnected ${connected.size} / ${attempts.size} devices."
            val changes = connected.mapNotNull { (device, attempt) -> attempt.portChange?.let { "${device.displayName}: $it" } }
            val message = (listOf(summary) + changes + failures(failed)).joinToString("\n")
            if (failed.isEmpty()) {
                notifications.showInfo("Wireless ADB", message, project)
            } else {
                notifications.showWarning("Wireless ADB", message, project)
            }
            DeviceManagerService.instance.refreshDevices()
            connected.size
        }
    }

    /**
     * Conecta los dispositivos guardados con reconexión automática. Si no hay ninguno, no ejecuta `adb`. Espera antes a
     * que el IDE termine de iniciar o reiniciar el servidor. Con [searchPort] en false no busca los puertos que hayan
     * cambiado: la dirección guardada puede ser hoy de otro equipo, y recorrer sus puertos lo debe pedir el usuario.
     */
    fun reconnectAutoReconnectDevices(project: Project? = null, searchPort: Boolean): CompletableFuture<Int> {
        if (AdbSettingsState.instance.savedDevices.none { it.autoReconnect }) return completedFuture(0)

        val delayed = CompletableFuture.delayedExecutor(ideRestartMs, TimeUnit.MILLISECONDS, AppExecutorUtil.getAppExecutorService())
        return CompletableFuture.supplyAsync({ AdbSettingsState.instance.savedDevices.filter { it.autoReconnect } }, delayed)
            .thenCompose { reconnect(it, searchPort, project) }
            .thenApply { attempts ->
                val notifications = AdbNotificationService.instance
                val (connected, failed) = attempts.partition { (_, attempt) -> attempt.isConnected }
                if (connected.isNotEmpty()) {
                    val names = connected.joinToString { (device, attempt) -> device.copy(port = attempt.port).displayName }
                    notifications.showInfo("Auto-Reconnect", "Auto-connected ${connected.size} device(s):\n$names", project)
                    DeviceManagerService.instance.refreshDevices()
                }
                if (failed.isNotEmpty()) {
                    notifications.showWarning("Auto-Reconnect", failures(failed).joinToString("\n"), project)
                }
                connected.size
            }
    }

    private fun failures(failed: List<Pair<SavedWirelessDevice, Attempt>>): List<String> =
        failed.map { (device, attempt) -> "${device.displayName}: ${attempt.explanation}" }

    /** Conecta [devices] a la vez, guarda los puertos que hayan cambiado y devuelve el resultado de cada uno. */
    private fun reconnect(
        devices: List<SavedWirelessDevice>,
        searchPort: Boolean,
        project: Project?
    ): CompletableFuture<List<Pair<SavedWirelessDevice, Attempt>>> {
        val attempts = devices.map { device ->
            inBackground {
                val attempt = openConnection(device.ip, device.port, searchPort, project)
                if (attempt.isConnected) AdbSettingsState.instance.updatePort(device.ip, device.port, attempt.port)
                device to attempt
            }
        }
        return CompletableFuture.allOf(*attempts.toTypedArray()).thenApply { attempts.map { it.join() } }
    }

    companion object {
        /** `adb connect` puede terminar con código 0 sin haber conectado. */
        private val AdbCommandResult.isConnected: Boolean
            get() = isSuccess && "connected to" in stdout

        private const val PAIRING_TITLE = "Wireless ADB Pairing"
        private const val AUTO_TITLE = "Auto Wi-Fi Connect"
        private const val DEFAULT_PORT = 5555
        private const val RESTART_DELAY_MS = 1200L

        /**
         * Android Studio detecta que el servidor se ha reiniciado y vuelve a reiniciarlo: tarda entre 5 y 6 s en total.
         * Las conexiones abiertas antes se pierden.
         */
        private const val IDE_RESTART_MS = 8000L

        /** En Windows, `adb connect` tarda unos 21 s en rendirse. Con un límite menor no llega a decir el motivo. */
        private const val CONNECT_TIMEOUT_SECONDS = 30L

        /** Cada puerto puede tardar varios segundos, y cualquier equipo de la red puede anunciar los que quiera. */
        private const val MAX_ANNOUNCED_PORTS = 5

        private const val UNREACHABLE_ADVICE = "Check that the device is on, with Wi-Fi active, and on the same network " +
                "as this computer. Its IP address may also have changed: the 'Wireless debugging' screen shows it."
        private const val DEBUGGING_OFF_ADVICE = "No debugging port was found. Turn on 'Developer options' > 'Wireless " +
                "debugging' on the device. On Android 10 or earlier, connect it by USB and click 'USB \u2192 Wi-Fi'."
        private const val SEARCH_ADVICE = "Its port changed or 'Wireless debugging' is off. Choose the device in 'Saved " +
                "Connections' to look for its current port."
        private const val REJECTED_ADVICE = "The device did not accept the connection. Accept the prompt on its screen, if " +
                "there is one, or pair it again in 'Connect Wi-Fi...' > 'Pair (Android 11+)'."

        /** Línea de `adb mdns services`: nombre, servicio y dirección. El puerto de emparejamiento no sirve para conectar. */
        private val ANNOUNCED = Regex("""\s_adb(?:-tls-connect)?\._tcp\.?\s+([0-9.]+):(\d+)""")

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

        internal fun announcedPorts(services: String, ip: String): List<Int> =
            ANNOUNCED.findAll(services).filter { it.groupValues[1] == ip }
                .mapNotNull { it.groupValues[2].toIntOrNull() }.distinct().toList()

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
