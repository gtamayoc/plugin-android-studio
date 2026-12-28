package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.LoggedErrorProcessor
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.ui.components.JBTextField
import io.github.gtamayoc.devtoolbox.adb.actions.KillAppAction
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import io.github.gtamayoc.devtoolbox.adb.ui.fillIfUnchanged

/** Los métodos de test se ejecutan en el hilo de interfaz. */
class UiThreadTest : AdbPlatformTestCase() {

    fun testExecuteSyncOnUiThreadIsReported() {
        val error = loggedErrorOf { AdbCommandExecutor.instance.executeSync(listOf("version")) }
        assertTrue(error.message.orEmpty().contains("UI thread"))
    }

    fun testPanelRunsAdbInBackground() {
        respondWithDevice()
        val panel = AdbToolsPanel(project)
        try {
            PlatformTestUtil.waitWithEventsDispatching("El panel no consultó los dispositivos", { ranDevices() }, 10)
            assertFalse(ranOnUiThread)
        } finally {
            Disposer.dispose(panel)
        }
    }

    fun testActionResolvesDeviceAndPackageInBackground() {
        respondWithDevice()
        AppActionService.instance.setProjectPackage(project, PACKAGE)

        perform(KillAppAction())

        PlatformTestUtil.waitWithEventsDispatching(
            "La acción no detuvo la app",
            { commands().any { it.args == listOf("-s", SERIAL, "shell", "am", "force-stop", PACKAGE) } },
            10
        )
        assertFalse(ranOnUiThread)
    }

    fun testDetectedPackageDoesNotReplaceUserText() {
        val field = JBTextField("com.example.typed")
        assertFalse(fillIfUnchanged(field, "", "com.example.detected"))
        assertEquals("com.example.typed", field.text)

        assertTrue(fillIfUnchanged(field, "com.example.typed", "com.example.detected"))
        assertEquals("com.example.detected", field.text)
    }

    /** Fuera del método de test: JUnit tomaría por un test la función que Kotlin genera para el Runnable. */
    private fun loggedErrorOf(action: () -> Unit): Throwable =
        LoggedErrorProcessor.executeAndReturnLoggedError { action() }

    private fun perform(action: AnAction) =
        action.actionPerformed(TestActionEvent.createTestEvent(action, SimpleDataContext.getProjectContext(project)))

    private fun respondWithDevice() {
        respond = { args ->
            when {
                args.first() == "devices" -> ProcessOutput(0, "List of devices attached\n$SERIAL device model:Pixel")
                "path" in args -> ProcessOutput(0, "package:/data/app/base.apk")
                else -> ProcessOutput(0)
            }
        }
    }

    private companion object {
        const val SERIAL = "emulator-5554"
        const val PACKAGE = "com.example.app"
    }
}
