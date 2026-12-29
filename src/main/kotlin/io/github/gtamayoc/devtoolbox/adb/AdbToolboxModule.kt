package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.project.Project
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import io.github.gtamayoc.devtoolbox.core.ToolboxModule
import javax.swing.JComponent

/** Módulo ADB de Dev Toolbelt: servidor, dispositivos, acciones sobre la app y sobre el equipo. */
class AdbToolboxModule : ToolboxModule {

    override val displayName: String = "ADB"

    override fun createPanel(project: Project): JComponent = AdbToolsPanel(project)
}
