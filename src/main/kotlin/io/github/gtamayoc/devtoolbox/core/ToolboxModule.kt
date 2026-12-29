package io.github.gtamayoc.devtoolbox.core

import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.project.Project
import javax.swing.JComponent

/**
 * Módulo de Dev Toolbelt. Cada módulo aporta una pestaña en la ventana «Dev Toolbelt».
 *
 * Se registra en plugin.xml con `<module implementation="..."/>` dentro del punto de extensión [EP_NAME].
 * Sus menús y su página de ajustes se declaran también en plugin.xml, bajo `io.github.gtamayoc.devtoolbox.Menu`
 * y `io.github.gtamayoc.devtoolbox`.
 */
interface ToolboxModule {

    /** Nombre de la pestaña. */
    val displayName: String

    /**
     * Crea el contenido de la pestaña. Si el panel implementa [com.intellij.openapi.Disposable],
     * se libera cuando se cierra la pestaña.
     */
    fun createPanel(project: Project): JComponent

    companion object {
        val EP_NAME = ExtensionPointName<ToolboxModule>("io.github.gtamayoc.devtoolbox.module")
    }
}
