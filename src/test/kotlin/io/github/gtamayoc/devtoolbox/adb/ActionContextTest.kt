package io.github.gtamayoc.devtoolbox.adb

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

        waitUntil("No se extrajo el APK") { commands().any { "pull" in it.args } }
        val destination = commands().single { "pull" in it.args }.args.last()
        assertEquals("${project.basePath}/${PACKAGE}_base.apk", destination)
    }

    fun testFocusedAppDialogOpensOnUiThread() {
        var onUiThread = false
        answerDialogs {
            onUiThread = SwingUtilities.isEventDispatchThread()
            0
        }
        perform(InspectFocusedAppAction())
        waitUntil("No se mostró el diálogo") { dialogs.isNotEmpty() }

        assertTrue(PACKAGE in dialogs.single())
        assertTrue(onUiThread)
    }
}
