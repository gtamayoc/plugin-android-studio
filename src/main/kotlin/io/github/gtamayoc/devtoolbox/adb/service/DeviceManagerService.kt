package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import io.github.gtamayoc.devtoolbox.adb.model.ConnectionType
import io.github.gtamayoc.devtoolbox.adb.model.DeviceState
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

@Service(Service.Level.APP)
class DeviceManagerService : Disposable {

    private val deviceList = CopyOnWriteArrayList<AdbDevice>()
    @Volatile
    var selectedDevice: AdbDevice? = null
        private set

    private var scheduler: ScheduledExecutorService? = null

    /** Intervalo con el que se está sondeando ahora. */
    internal var pollingSeconds = 0L
        private set

    private var isRefreshing = false

    init {
        // Fuera del IDE (tests unitarios) no hay servicios de aplicación: no se arranca el sondeo.
        if (ApplicationManager.getApplication() != null) {
            startPolling()
            refreshDevices()
        }
    }

    fun getDevices(): List<AdbDevice> = deviceList.toList()

    fun setSelectedDevice(serial: String?) {
        selectedDevice = if (serial != null) {
            deviceList.find { it.serial == serial }
        } else {
            null
        }
    }

    /** Dispositivo activo. Si no hay ninguno conectado en la lista, consulta a `adb` en segundo plano. */
    fun findActiveDevice(): CompletableFuture<AdbDevice?> {
        val online = selectedDevice?.takeIf { it.isOnline } ?: deviceList.firstOrNull { it.isOnline }
        if (online != null) {
            selectedDevice = online
            return CompletableFuture.completedFuture(online)
        }

        return AdbCommandExecutor.instance.executeAsync(listOf("devices", "-l"), timeoutSeconds = 2).thenApply { result ->
            if (!result.isSuccess) return@thenApply null
            val visible = filterVisibleDevices(parseDevicesOutput(result.stdout))
            deviceList.clear()
            deviceList.addAll(visible)
            (visible.firstOrNull { it.isOnline } ?: visible.firstOrNull()).also { selectedDevice = it }
        }
    }

    /** Arranca el sondeo con el intervalo de los ajustes; si ya estaba activo, lo reinicia. */
    @Synchronized
    fun startPolling() {
        stopPolling()
        val interval = AdbSettingsState.instance.pollingIntervalSeconds
            .coerceAtLeast(AdbSettingsState.MIN_POLLING_SECONDS)
            .toLong()
        pollingSeconds = interval

        scheduler = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "ADB-Device-Monitor").apply { isDaemon = true }
        }
        scheduler?.scheduleWithFixedDelay({
            try {
                refreshDevices()
            } catch (_: Exception) {
            }
        }, 1L, interval, TimeUnit.SECONDS)
    }

    @Synchronized
    fun stopPolling() {
        scheduler?.shutdownNow()
        scheduler = null
    }

    fun unhideAllDevices() {
        AdbSettingsState.instance.clearIgnoredDevices()
        refreshDevices()
    }

    fun hideDevice(serial: String) {
        AdbSettingsState.instance.ignoreDevice(serial)
        refreshDevices()
    }

    fun disconnectOrRemoveDevice(serial: String, project: Project? = null): CompletableFuture<Boolean> {
        val target = deviceList.find { it.serial == serial }
        return if (target != null && target.isWifi) {
            WirelessAdbManager.instance.disconnect(serial, project).thenApply { res ->
                refreshDevices()
                res.isSuccess
            }
        } else {
            hideDevice(serial)
            AdbNotificationService.instance.showInfo("Device Hidden", "Device $serial hidden from active list.", project)
            CompletableFuture.completedFuture(true)
        }
    }

    fun filterVisibleDevices(devices: List<AdbDevice>): List<AdbDevice> {
        return devices.filter { !AdbSettingsState.instance.isDeviceIgnored(it.serial) }
    }

    @Synchronized
    fun refreshDevices() {
        if (isRefreshing) return
        isRefreshing = true

        AdbCommandExecutor.instance.executeAsync(listOf("devices", "-l"))
            .thenAccept { result ->
                isRefreshing = false
                if (result.isSuccess) {
                    val parsed = parseDevicesOutput(result.stdout)
                    // Filter out user-ignored devices
                    val visibleDevices = filterVisibleDevices(parsed)

                    deviceList.clear()
                    deviceList.addAll(visibleDevices)

                    // Keep selected device if still present, or pick first online
                    if (selectedDevice == null || visibleDevices.none { it.serial == selectedDevice?.serial }) {
                        selectedDevice = visibleDevices.firstOrNull { it.isOnline } ?: visibleDevices.firstOrNull()
                    } else {
                        selectedDevice = visibleDevices.firstOrNull { it.serial == selectedDevice?.serial }
                    }

                    // Publish to IntelliJ MessageBus
                    ApplicationManager.getApplication()?.messageBus
                        ?.syncPublisher(DeviceStateListener.TOPIC)
                        ?.onDevicesUpdated(visibleDevices)
                }
            }
            .exceptionally {
                isRefreshing = false
                null
            }
    }

    /**
     * Parses the output of `adb devices -l`
     */
    fun parseDevicesOutput(output: String): List<AdbDevice> {
        val result = mutableListOf<AdbDevice>()
        val lines = output.lines()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("List of devices attached") || trimmed.startsWith("* daemon")) {
                continue
            }

            val tokens = trimmed.split(Regex("""\s+"""))
            if (tokens.isEmpty()) continue

            val serial = tokens[0]
            if (tokens.size < 2) continue

            val rawState = tokens[1]
            val state = DeviceState.fromString(rawState)

            var product = ""
            var model = ""
            var device = ""
            var transportId = ""

            for (i in 2 until tokens.size) {
                val token = tokens[i]
                when {
                    token.startsWith("product:") -> product = token.removePrefix("product:")
                    token.startsWith("model:") -> model = token.removePrefix("model:")
                    token.startsWith("device:") -> device = token.removePrefix("device:")
                    token.startsWith("transport_id:") -> transportId = token.removePrefix("transport_id:")
                }
            }

            val connType = ConnectionType.fromSerial(serial)

            result.add(
                AdbDevice(
                    serial = serial,
                    state = state,
                    product = product,
                    model = model,
                    device = device,
                    transportId = transportId,
                    connectionType = connType
                )
            )
        }

        return result
    }

    override fun dispose() {
        stopPolling()
    }

    companion object {
        val instance: DeviceManagerService
            get() = ApplicationManager.getApplication().getService(DeviceManagerService::class.java)
    }
}
