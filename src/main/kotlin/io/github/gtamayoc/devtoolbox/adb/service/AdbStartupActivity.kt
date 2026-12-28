package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

class AdbStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        DeviceManagerService.instance.refreshDevices()
        WirelessAdbManager.instance.reconnectAutoReconnectDevices(project)
    }
}
