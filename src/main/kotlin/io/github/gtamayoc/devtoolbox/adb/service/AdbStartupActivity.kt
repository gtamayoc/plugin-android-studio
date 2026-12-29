package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/** Al abrir un proyecto solo usa `adb` si hay dispositivos guardados con reconexión automática. */
class AdbStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        WirelessAdbManager.instance.reconnectAutoReconnectDevices(project, searchPort = false)
    }
}
