package io.github.gtamayoc.devtoolbox.adb.settings

import io.github.gtamayoc.devtoolbox.adb.model.isValidPackageName
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.xmlb.XmlSerializerUtil

data class SavedWirelessDevice(
    var ip: String = "",
    var port: Int = 5555,
    var name: String = "",
    var autoReconnect: Boolean = false
) {
    val target: String
        get() = "$ip:$port"

    val displayName: String
        get() = if (name.isNotBlank()) "$name ($target)" else target

    override fun toString(): String = displayName
}

@State(
    name = "io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState",
    storages = [Storage("devToolboxAdb.xml")]
)
class AdbSettingsState : PersistentStateComponent<AdbSettingsState> {
    @Volatile
    var customAdbPath: String = ""

    // Cada cambio sustituye la colección en vez de modificarla: el IDE y el sondeo las leen desde otros hilos.
    // Las iniciales son de Java porque, al cargar los ajustes, el IDE las rellena, y las vacías de Kotlin no lo admiten.
    @Volatile
    var savedDevices: List<SavedWirelessDevice> = ArrayList()

    @Volatile
    var ignoredDevices: List<String> = ArrayList()

    @Volatile
    var projectPackages: Map<String, String> = LinkedHashMap()

    @Volatile
    var lastSelectedPackage: String = ""

    @Volatile
    var pollingIntervalSeconds: Int = DEFAULT_POLLING_SECONDS

    override fun getState(): AdbSettingsState = this

    override fun loadState(state: AdbSettingsState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    /** Paquete guardado para el proyecto. Con una ruta vacía, el último elegido. Ignora los nombres no válidos. */
    fun getPackageForProject(projectPath: String): String? {
        val path = projectPath.trim()
        val saved = if (path.isEmpty()) lastSelectedPackage else projectPackages[path]
        return saved?.trim()?.takeIf(::isValidPackageName)
    }

    /** Guarda el paquete del proyecto, o solo el último elegido si la ruta está vacía. Ignora los no válidos. */
    @Synchronized
    fun setPackageForProject(projectPath: String, packageName: String) {
        val path = projectPath.trim()
        val pkg = packageName.trim()
        if (!isValidPackageName(pkg)) return
        if (path.isNotEmpty()) projectPackages = projectPackages + (path to pkg)
        lastSelectedPackage = pkg
    }

    /**
     * Adds or updates a wireless device in persistent state. An empty [name] or a null [autoReconnect] keeps the saved
     * value.
     */
    @Synchronized
    fun saveDevice(ip: String, port: Int = 5555, name: String = "", autoReconnect: Boolean? = null) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return
        val (same, others) = savedDevices.partition { it.ip == cleanIp && it.port == port }
        val existing = same.firstOrNull()
        val device = SavedWirelessDevice(
            ip = cleanIp,
            port = port,
            name = name.trim().ifEmpty { existing?.name.orEmpty() },
            autoReconnect = autoReconnect ?: existing?.autoReconnect ?: false
        )
        savedDevices = (listOf(device) + others).take(MAX_SAVED_DEVICES)
    }

    /**
     * Cambia el puerto de un dispositivo guardado. Si ya había otro con el puerto nuevo, solo queda este, que conserva del
     * otro el nombre, si no tenía uno propio, y la reconexión automática.
     */
    @Synchronized
    fun updatePort(ip: String, oldPort: Int, newPort: Int) {
        if (oldPort == newPort) return
        val moved = savedDevices.find { it.ip == ip && it.port == oldPort } ?: return
        val replaced = savedDevices.find { it.ip == ip && it.port == newPort }
        val updated = moved.copy(
            port = newPort,
            name = moved.name.ifBlank { replaced?.name.orEmpty() },
            autoReconnect = moved.autoReconnect || replaced?.autoReconnect == true
        )
        savedDevices = savedDevices.filterNot { it === replaced }.map { if (it === moved) updated else it }
    }

    @Synchronized
    fun deleteSavedDevice(ip: String, port: Int) {
        savedDevices = savedDevices.filterNot { it.ip == ip && it.port == port }
    }

    @Synchronized
    fun clearSavedDevices() {
        savedDevices = ArrayList()
    }

    @Synchronized
    fun ignoreDevice(serial: String) {
        val clean = serial.trim()
        if (clean.isNotEmpty() && clean !in ignoredDevices) ignoredDevices = ignoredDevices + clean
    }

    @Synchronized
    fun clearIgnoredDevices() {
        ignoredDevices = ArrayList()
    }

    fun isDeviceIgnored(serial: String): Boolean = serial.trim() in ignoredDevices

    companion object {
        const val DEFAULT_POLLING_SECONDS = 5
        const val MIN_POLLING_SECONDS = 2
        const val MAX_POLLING_SECONDS = 60
        private const val MAX_SAVED_DEVICES = 30

        @Volatile
        var testInstance: AdbSettingsState? = null

        val instance: AdbSettingsState
            get() = testInstance ?: try {
                ApplicationManager.getApplication()?.getService(AdbSettingsState::class.java) ?: AdbSettingsState()
            } catch (_: Exception) {
                AdbSettingsState()
            }
    }
}
