package io.github.gtamayoc.devtoolbox.adb.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.util.xmlb.XmlSerializerUtil

data class SavedWirelessDevice(
    var ip: String = "",
    var port: Int = 5555,
    var name: String = "",
    var lastConnected: Long = System.currentTimeMillis(),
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
    var customAdbPath: String = ""
    var recentWirelessDevices: MutableList<String> = mutableListOf()
    var savedDevices: MutableList<SavedWirelessDevice> = mutableListOf()
    var ignoredDevices: MutableList<String> = mutableListOf()
    var lastSelectedPackage: String = ""
    var projectPackages: MutableMap<String, String> = mutableMapOf()
    var pollingIntervalSeconds: Int = DEFAULT_POLLING_SECONDS

    override fun getState(): AdbSettingsState = this

    override fun loadState(state: AdbSettingsState) {
        XmlSerializerUtil.copyBean(state, this)
    }

    fun getPackageForProject(projectPath: String): String? {
        val clean = projectPath.trim()
        if (clean.isEmpty()) return null
        return projectPackages[clean]?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun setPackageForProject(projectPath: String, packageName: String) {
        val cleanPath = projectPath.trim()
        val cleanPkg = packageName.trim()
        if (cleanPath.isNotEmpty() && cleanPkg.isNotEmpty()) {
            projectPackages[cleanPath] = cleanPkg
            lastSelectedPackage = cleanPkg
        }
    }

    /**
     * Adds or updates a wireless device in persistent state. A null [autoReconnect] keeps the saved value.
     */
    fun saveDevice(ip: String, port: Int = 5555, name: String = "", autoReconnect: Boolean? = null) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return
        val target = "$cleanIp:$port"

        // Update recent string list
        recentWirelessDevices.remove(target)
        recentWirelessDevices.add(0, target)
        if (recentWirelessDevices.size > 20) {
            recentWirelessDevices = recentWirelessDevices.subList(0, 20).toMutableList()
        }

        // Update structured saved devices list
        val existing = savedDevices.find { it.ip == cleanIp && it.port == port }
        val finalName = if (name.isNotBlank()) name.trim() else existing?.name ?: ""
        val finalAuto = autoReconnect ?: existing?.autoReconnect ?: false

        savedDevices.removeAll { it.ip == cleanIp && it.port == port }
        savedDevices.add(0, SavedWirelessDevice(cleanIp, port, finalName, System.currentTimeMillis(), finalAuto))
        if (savedDevices.size > 30) {
            savedDevices = savedDevices.subList(0, 30).toMutableList()
        }
    }

    fun deleteSavedDevice(ip: String, port: Int) {
        savedDevices.removeAll { it.ip == ip && it.port == port }
        recentWirelessDevices.remove("$ip:$port")
    }

    fun removeSavedDevice(ip: String, port: Int) {
        deleteSavedDevice(ip, port)
    }

    fun ignoreDevice(serial: String) {
        val clean = serial.trim()
        if (clean.isNotEmpty() && !ignoredDevices.contains(clean)) {
            ignoredDevices.add(clean)
        }
    }

    fun unignoreDevice(serial: String) {
        ignoredDevices.remove(serial.trim())
    }

    fun clearIgnoredDevices() {
        ignoredDevices.clear()
    }

    fun isDeviceIgnored(serial: String): Boolean {
        return ignoredDevices.contains(serial.trim())
    }

    companion object {
        const val DEFAULT_POLLING_SECONDS = 5
        const val MIN_POLLING_SECONDS = 2
        const val MAX_POLLING_SECONDS = 60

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
