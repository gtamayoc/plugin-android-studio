package io.github.gtamayoc.devtoolbox.core

import com.intellij.openapi.Disposable
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.content.ContentFactory

/** Ventana «Dev Toolbelt»: una pestaña por cada módulo registrado en [ToolboxModule.EP_NAME]. */
class ToolboxToolWindowFactory : ToolWindowFactory, DumbAware {

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val contentFactory = ContentFactory.getInstance()
        for (module in ToolboxModule.EP_NAME.extensionList) {
            val panel = module.createPanel(project)
            val content = contentFactory.createContent(panel, module.displayName, false)
            if (panel is Disposable) {
                content.setDisposer(panel)
            }
            toolWindow.contentManager.addContent(content)
        }
    }
}
