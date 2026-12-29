package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.wm.ToolWindowEP
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.toolWindow.ToolWindowHeadlessManagerImpl
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.actions.KeyWakeUnlockAction
import io.github.gtamayoc.devtoolbox.adb.actions.ResetScreenAction
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsConfigurable
import io.github.gtamayoc.devtoolbox.core.ToolboxConfigurable
import io.github.gtamayoc.devtoolbox.core.ToolboxToolWindowFactory
import javax.swing.JComponent

/** Lo que declara `plugin.xml` existe y se puede usar. */
class PluginRegistrationTest : AdbPlatformTestCase() {

    /** Una acción que no lo indique queda desactivada mientras el IDE indexa el proyecto. */
    fun testMenuActionsAreAvailableWhileIndexing() {
        val manager = ActionManager.getInstance()
        val actions = manager.getActionIdList(PLUGIN_ID).associateWith { manager.getAction(it) }.filterValues { it !is ActionGroup }

        assertTrue(actions.size > 30)
        assertEquals(emptyList<String>(), actions.filterValues { it == null || !it.isDumbAware }.keys.toList())
    }

    /** En el texto de una acción, un `&` marca un atajo y no se muestra: «Wake & Unlock» se veía como «Wake  Unlock». */
    fun testMenuTextsAreShownInFull() {
        val manager = ActionManager.getInstance()
        val ids = manager.getActionIdList(PLUGIN_ID)
        assertEquals(emptyList<String>(), ids.filter { manager.getAction(it).templatePresentation.mnemonic != 0 })

        // El panel y el menú rápido crean las acciones con el texto de la clase, no con el de plugin.xml.
        val created = listOf(KeyWakeUnlockAction(), ResetScreenAction())
        assertEquals(emptyList<String>(), created.map { it.templatePresentation }.filter { it.mnemonic != 0 }.map { it.text })
    }

    fun testMenuIsTheFirstEntryInTools() {
        val tools = ActionManager.getInstance().getAction("ToolsMenu") as DefaultActionGroup
        assertEquals("$PLUGIN_ID.Menu", ActionManager.getInstance().getId(tools.childActionsOrStubs.first()))
    }

    fun testSettingsPages() {
        val pages = Configurable.APPLICATION_CONFIGURABLE.extensionList
            .filter { it.id.orEmpty().startsWith(PLUGIN_ID) }
            .map { it.createConfigurable()!! }

        assertEquals(setOf(ToolboxConfigurable::class.java, AdbSettingsConfigurable::class.java), pages.map { it.javaClass }.toSet())
        assertEquals(setOf("Dev Toolbelt", "ADB"), pages.map { it.displayName }.toSet())
        assertNull("La página padre no tiene opciones", pages.first { it is ToolboxConfigurable }.createComponent())
    }

    fun testToolWindowReleasesItsPanelWhenItIsClosed() {
        val registered = ToolWindowEP.EP_NAME.extensionList.single { it.id == "Dev Toolbelt" }
        assertEquals(ToolboxToolWindowFactory::class.java.name, registered.factoryClass)

        val contents = ToolWindowHeadlessManagerImpl.MockToolWindow(project)
            .also { ToolboxToolWindowFactory().createToolWindowContent(project, it) }
            .contentManager
        val tab = contents.contents.single()
        assertEquals("ADB", tab.displayName)
        val console = UIUtil.findComponentsOfType(tab.component as JComponent, JBTextArea::class.java).single()

        contents.removeContent(tab, true)
        AdbCommandExecutor.instance.log("closed")
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse("closed" in console.text)
    }

    private companion object {
        const val PLUGIN_ID = "io.github.gtamayoc.devtoolbox"
    }
}
