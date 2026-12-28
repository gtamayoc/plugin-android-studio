package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.util.SystemInfo
import java.io.File

@Service(Service.Level.APP)
class AdbPathResolver {

    fun getAdbBinaryName(): String = if (SystemInfo.isWindows) "adb.exe" else "adb"

    fun isValidAdb(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        return file.exists() && file.isFile && (file.canExecute() || SystemInfo.isWindows)
    }

    /**
     * Resolves the ADB binary path using the required order of precedence:
     * 1. Custom ADB path in user settings
     * 2. Android Studio SDK directory
     * 3. ANDROID_HOME / ANDROID_SDK_ROOT environment variables
     * 4. System PATH
     */
    fun resolveAdbPath(): String? {
        // 1. Check custom path in settings
        findInCustomSettings()?.let { return it }

        // 2. Check Android Studio SDK directory
        findInAndroidStudioSdk()?.let { return it }

        // 3. Check ANDROID_HOME / ANDROID_SDK_ROOT
        findInEnv()?.let { return it }

        // 4. Check system PATH
        findInPath()?.let { return it }

        return null
    }

    fun findInCustomSettings(): String? {
        return try {
            val custom = AdbSettingsState.instance.customAdbPath.trim()
            if (custom.isNotEmpty() && isValidAdb(custom)) custom else null
        } catch (_: Exception) {
            null
        }
    }

    fun findInAndroidStudioSdk(): String? {
        val binaryName = getAdbBinaryName()

        // Standard user home locations
        val userHome = System.getProperty("user.home") ?: ""
        val candidateSdkDirs = mutableListOf<String>()

        if (SystemInfo.isWindows) {
            val localAppData = System.getenv("LOCALAPPDATA")
            if (!localAppData.isNullOrBlank()) {
                candidateSdkDirs.add("$localAppData\\Android\\Sdk")
                candidateSdkDirs.add("$localAppData\\Android\\Sdk\\platform-tools")
            }
            candidateSdkDirs.add("$userHome\\AppData\\Local\\Android\\Sdk")
        } else if (SystemInfo.isMac) {
            candidateSdkDirs.add("$userHome/Library/Android/sdk")
        } else {
            candidateSdkDirs.add("$userHome/Android/Sdk")
        }

        for (dir in candidateSdkDirs) {
            val directPath = File(dir, binaryName)
            if (isValidAdb(directPath.absolutePath)) return directPath.absolutePath

            val platformToolsPath = File(dir, "platform-tools/$binaryName")
            if (isValidAdb(platformToolsPath.absolutePath)) return platformToolsPath.absolutePath
        }

        return null
    }

    fun findInEnv(): String? {
        val binaryName = getAdbBinaryName()
        val envKeys = listOf("ANDROID_HOME", "ANDROID_SDK_ROOT", "ANDROID_SDK")

        for (key in envKeys) {
            val envVal = System.getenv(key)
            if (!envVal.isNullOrBlank()) {
                val direct = File(envVal, binaryName)
                if (isValidAdb(direct.absolutePath)) return direct.absolutePath

                val platformTools = File(envVal, "platform-tools/$binaryName")
                if (isValidAdb(platformTools.absolutePath)) return platformTools.absolutePath
            }
        }
        return null
    }

    fun findInPath(): String? {
        val binaryName = getAdbBinaryName()
        val pathEnv = System.getenv("PATH") ?: return null
        val separator = File.pathSeparator

        for (dir in pathEnv.split(separator)) {
            val candidate = File(dir.trim(), binaryName)
            if (isValidAdb(candidate.absolutePath)) {
                return candidate.absolutePath
            }
        }
        return null
    }

    companion object {
        val instance: AdbPathResolver
            get() = ApplicationManager.getApplication().getService(AdbPathResolver::class.java)
    }
}
