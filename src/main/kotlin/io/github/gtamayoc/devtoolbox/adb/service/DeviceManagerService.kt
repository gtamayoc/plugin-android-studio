package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.model.AdbDevice
import io.github.gtamayoc.devtoolbox.adb.model.ConnectionType
import io.github.gtamayoc.devtoolbox.adb.model.DeviceState
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Mantiene la lista de dispositivos. Solo la consulta periódicamente mientras haya algún panel visible. */
@Service(Service.Level.APP)
class DeviceManagerService : Disposable {

    private val lock = Any()

    /** Se sustituye entera en cada consulta: ningún hilo la ve a medias. */
    @Volatile
    internal var devices: List<AdbDevice> = emptyList()
        private set

    @Volatile
    var selectedDevice: AdbDevice? = null
        private set

    /** Motivo por el que falló la última consulta, o null si funcionó. */
    @Volatile
    var lastError: String? = null
        private set

    private val visiblePanels = mutableSetOf<Any>()
    private var polling: ScheduledFuture<*>? = null

    /** Intervalo con el que se está sondeando ahora, o 0 si no hay sondeo. */
    @Volatile
    internal var pollingSeconds = 0L
        private set

    val isPolling: Boolean
        get() = pollingSeconds > 0

    private var refreshing = false
    private var nextRefresh: CompletableFuture<Boolean>? = null

    fun setSelectedDevice(serial: String?) = synchronized(lock) {
        selectedDevice = devices.find { it.serial == serial }
    }

    /**
     * Dispositivo de las acciones de menú: el seleccionado si sigue conectado o, si no, el primero conectado. Sin
     * sondeo la lista puede ser antigua, así que antes se consulta a `adb`.
     */
    fun findActiveDevice(): CompletableFuture<AdbDevice?> {
        val online = if (isPolling) selectOnlineDevice() else null
        if (online != null) return CompletableFuture.completedFuture(online)
        return refreshDevices().thenApply { updated -> if (updated) selectOnlineDevice() ?: selectedDevice else null }
    }

    private fun selectOnlineDevice(): AdbDevice? = synchronized(lock) {
        val online = selectedDevice?.takeIf { it.isOnline } ?: devices.firstOrNull { it.isOnline }
        online?.also { selectedDevice = it }
    }

    // ----------------- Sondeo -----------------

    /** Un panel avisa de que se muestra o se oculta. Al mostrarse, la lista se actualiza de inmediato. */
    fun setPanelVisible(panel: Any, visible: Boolean) {
        synchronized(lock) {
            if (visible) visiblePanels += panel else visiblePanels -= panel
            applyPollingInterval()
        }
        if (visible) refreshDevices()
    }

    /** Programa el sondeo con el intervalo de los ajustes o, sin paneles visibles, lo detiene. */
    fun applyPollingInterval() = synchronized(lock) {
        polling?.cancel(false)
        polling = null
        pollingSeconds = if (visiblePanels.isEmpty()) 0 else
            AdbSettingsState.instance.pollingIntervalSeconds.coerceAtLeast(AdbSettingsState.MIN_POLLING_SECONDS).toLong()
        if (isPolling) {
            polling = AppExecutorUtil.getAppScheduledExecutorService()
                .scheduleWithFixedDelay(::poll, pollingSeconds, pollingSeconds, TimeUnit.SECONDS)
        }
    }

    private fun poll() {
        synchronized(lock) {
            if (refreshing) return
            refreshing = true
        }
        query(CompletableFuture(), periodic = true)
    }

    // ----------------- Actualización -----------------

    /**
     * Consulta los dispositivos y avisa a los paneles. Si ya hay una consulta en curso, encadena otra: la actual pudo
     * empezar antes del cambio que motiva esta petición. El resultado indica si `adb` respondió.
     */
    fun refreshDevices(): CompletableFuture<Boolean> {
        val refresh = CompletableFuture<Boolean>()
        synchronized(lock) {
            if (refreshing) return nextRefresh ?: refresh.also { nextRefresh = it }
            refreshing = true
        }
        query(refresh, periodic = false)
        return refresh
    }

    private fun query(refresh: CompletableFuture<Boolean>, periodic: Boolean) {
        AdbCommandExecutor.instance.executeAsync(listOf("devices", "-l"), periodic = periodic).whenComplete { result, error ->
            try {
                if (error == null) update(result) else LOG.warn("Could not query the ADB devices", error)
            } catch (e: Exception) {
                LOG.warn("Could not update the ADB devices", e)
            } finally {
                val next = synchronized(lock) {
                    nextRefresh.also {
                        nextRefresh = null
                        refreshing = it != null
                    }
                }
                refresh.complete(error == null && result.isSuccess)
                if (next != null) query(next, periodic = false)
            }
        }
    }

    private fun update(result: AdbCommandResult) {
        lastError = if (result.isSuccess) null else result.fullOutput
        if (result.isSuccess) {
            val visible = filterVisibleDevices(parseDevicesOutput(result.stdout))
            synchronized(lock) {
                devices = visible
                selectedDevice = visible.find { it.serial == selectedDevice?.serial }
                    ?: visible.firstOrNull { it.isOnline }
                    ?: visible.firstOrNull()
            }
        }
        // También se avisa si falla: el panel actualiza el estado del servidor.
        ApplicationManager.getApplication().messageBus.syncPublisher(DeviceStateListener.TOPIC).onDevicesUpdated(devices)
    }

    // ----------------- Dispositivos ocultos y desconexión -----------------

    fun unhideAllDevices() {
        AdbSettingsState.instance.clearIgnoredDevices()
        refreshDevices()
    }

    /** Desconecta un dispositivo Wi-Fi. Los conectados por USB no se pueden desconectar: se ocultan de la lista. */
    fun disconnectOrRemoveDevice(serial: String, project: Project? = null): CompletableFuture<Boolean> {
        if (ConnectionType.fromSerial(serial) == ConnectionType.WIFI) {
            return WirelessAdbManager.instance.disconnect(serial, project).thenApply { it.isSuccess }
        }
        AdbSettingsState.instance.ignoreDevice(serial)
        refreshDevices()
        val message = "Device $serial hidden from the active list.\nUse 'Unhide Devices' to restore it."
        AdbNotificationService.instance.showInfo("Device Hidden", message, project)
        return CompletableFuture.completedFuture(true)
    }

    fun filterVisibleDevices(devices: List<AdbDevice>): List<AdbDevice> =
        devices.filter { !AdbSettingsState.instance.isDeviceIgnored(it.serial) }

    /** Interpreta la salida de `adb devices -l`. */
    fun parseDevicesOutput(output: String): List<AdbDevice> = output.lineSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("List of devices attached") && !it.startsWith("* daemon") }
        .mapNotNull(::parseDevice)
        .toList()

    private fun parseDevice(line: String): AdbDevice? {
        val (serial, state, details) = (DEVICE_LINE.find(line) ?: UNKNOWN_STATE_LINE.find(line))?.destructured ?: return null
        val values = details.split(WHITESPACE).associate { it.substringBefore(':') to it.substringAfter(':') }
        return AdbDevice(
            serial = serial,
            state = DeviceState.fromString(state),
            product = values["product"].orEmpty(),
            model = values["model"].orEmpty()
        )
    }

    override fun dispose() {
        synchronized(lock) {
            visiblePanels.clear()
            polling?.cancel(false)
        }
    }

    companion object {
        private val LOG = Logger.getInstance(DeviceManagerService::class.java)
        private val WHITESPACE = Regex("""\s+""")

        /** El número de serie puede contener espacios, así que termina donde empieza un estado conocido. */
        private val DEVICE_LINE = Regex(
            """^(.+?)\s+(device|offline|unauthorized|authorizing|connecting|bootloader|recovery|rescue|sideload|host""" +
                    """|detached|unknown|no permissions)\b(.*)$"""
        )
        private val UNKNOWN_STATE_LINE = Regex("""^(\S+)\s+(\S+)(.*)$""")

        val instance: DeviceManagerService
            get() = ApplicationManager.getApplication().getService(DeviceManagerService::class.java)
    }
}
