package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.util.SystemInfo
import java.io.File
import java.util.concurrent.atomic.AtomicReference

@Service(Service.Level.APP)
class AdbPathResolver internal constructor(private val environment: (String) -> String?, private val userHome: String) {

    /** Constructor que usa el IDE; el otro permite probar la búsqueda sin depender del equipo. */
    @Suppress("unused")
    constructor() : this(System::getenv, System.getProperty("user.home").orEmpty())

    fun getAdbBinaryName(): String = if (SystemInfo.isWindows) "adb.exe" else "adb"

    fun isValidAdb(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        return file.exists() && file.isFile && (file.canExecute() || SystemInfo.isWindows)
    }

    /** Última ruta personalizada no válida de la que se avisó: `adb` se busca en cada comando. */
    private val reportedPath = AtomicReference("")

    /**
     * Resolves the ADB binary path using the required order of precedence:
     * 1. Custom ADB path in user settings
     * 2. Android Studio SDK directory
     * 3. ANDROID_HOME, ANDROID_SDK_ROOT or ANDROID_SDK environment variables
     * 4. System PATH
     */
    fun resolveAdbPath(): String? {
        val custom = AdbSettingsState.instance.customAdbPath.trim()
        if (isValidAdb(custom)) {
            reportedPath.set("")
            return custom
        }
        val found = findAdb()
        if (custom.isNotEmpty() && reportedPath.getAndSet(custom) != custom) {
            val replacement = if (found != null) "Using $found instead." else "No other adb was found."
            AdbNotificationService.instance.showWarning(
                "Custom ADB Path Not Valid", "$custom is not an executable file. $replacement\nChange it in Settings > Tools > Dev Toolbelt > ADB."
            )
        }
        return found
    }

    /** Busca `adb` en el SDK de Android Studio, en las variables `ANDROID_*` y en `PATH`, por ese orden. */
    private fun findAdb(): String? {
        val sdks = studioSdks() + listOf("ANDROID_HOME", "ANDROID_SDK_ROOT", "ANDROID_SDK").mapNotNull(environment)
        val folders = sdks.filter(String::isNotBlank).flatMap { listOf(it, "$it/platform-tools") } +
                environment("PATH").orEmpty().split(File.pathSeparator).filter(String::isNotBlank)
        return folders.asSequence().map { File(it.trim(), getAdbBinaryName()).absolutePath }.firstOrNull(::isValidAdb)
    }

    /** Carpetas en las que Android Studio instala el SDK si no se elige otra. */
    private fun studioSdks(): List<String> = when {
        SystemInfo.isWindows -> listOfNotNull(
            environment("LOCALAPPDATA")?.let { "$it/Android/Sdk" }, "$userHome/AppData/Local/Android/Sdk"
        )
        SystemInfo.isMac -> listOf("$userHome/Library/Android/sdk")
        else -> listOf("$userHome/Android/Sdk")
    }

    companion object {
        val instance: AdbPathResolver
            get() = ApplicationManager.getApplication().getService(AdbPathResolver::class.java)
    }
}
