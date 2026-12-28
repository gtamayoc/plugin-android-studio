package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import io.github.gtamayoc.devtoolbox.adb.actions.ExtractApkAction
import io.github.gtamayoc.devtoolbox.adb.actions.InspectFocusedAppAction
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import javax.swing.SwingUtilities

class ActionContextTest : AdbPlatformTestCase() {

    override fun setUp() {
        super.setUp()
        respond = { args ->
            when {
                args.first() == "devices" -> ProcessOutput(0, "List of devices attached\n$SERIAL device model:Pixel")
                "path" in args -> ProcessOutput(0, "package:/data/app/base.apk")
                "dumpsys" in args -> ProcessOutput(0, "mCurrentFocus=Window{1a2b u0 $PACKAGE/$PACKAGE.MainActivity}")
                else -> ProcessOutput(0)
            }
        }
    }

    fun testExtractApkSavesInProjectFolder() {
        AppActionService.instance.setProjectPackage(project, PACKAGE)

        perform(ExtractApkAction())

        waitFor("No se extrajo el APK") { commands().any { "pull" in it.args } }
        val destination = commands().single { "pull" in it.args }.args.last()
        assertEquals("${project.basePath}/${PACKAGE}_base.apk", destination)
    }

    fun testFocusedAppDialogOpensOnUiThread() {
        var message: String? = null
        var onUiThread = false
        val previousDialog = TestDialogManager.setTestDialog(TestDialog { text ->
            message = text
            onUiThread = SwingUtilities.isEventDispatchThread()
            0
        })
        try {
            perform(InspectFocusedAppAction())
            waitFor("No se mostró el diálogo") { message != null }
        } finally {
            TestDialogManager.setTestDialog(previousDialog)
        }

        assertTrue(message!!.contains(PACKAGE))
        assertTrue(onUiThread)
    }

    private fun waitFor(message: String, condition: () -> Boolean) =
        PlatformTestUtil.waitWithEventsDispatching(message, condition, 10)

    private fun perform(action: AnAction) =
        action.actionPerformed(TestActionEvent.createTestEvent(action, SimpleDataContext.getProjectContext(project)))

    private companion object {
        const val SERIAL = "emulator-5554"
        const val PACKAGE = "com.example.app"
    }
}
