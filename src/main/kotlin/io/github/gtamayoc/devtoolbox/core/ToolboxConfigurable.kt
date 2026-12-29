package io.github.gtamayoc.devtoolbox.core

import com.intellij.openapi.options.Configurable
import javax.swing.JComponent

/**
 * Página padre de Settings → Tools → Dev Toolbelt. No tiene opciones propias:
 * las páginas de cada módulo se declaran como hijas en plugin.xml.
 */
class ToolboxConfigurable : Configurable {

    override fun getDisplayName(): String = "Dev Toolbelt"

    override fun createComponent(): JComponent? = null

    override fun isModified(): Boolean = false

    override fun apply() {}
}
