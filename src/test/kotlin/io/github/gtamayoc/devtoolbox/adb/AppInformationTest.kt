package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.actions.AppMemoryInfoAction
import io.github.gtamayoc.devtoolbox.adb.actions.OpenAppSettingsAction
import io.github.gtamayoc.devtoolbox.adb.service.AdbNotificationService
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel

/** Consultas sobre la app y avisos con su resultado. */
class AppInformationTest : AdbPlatformTestCase() {

    private val service get() = AppActionService.instance

    fun testNoticesShowTheTextAsItIs() {
        AdbNotificationService.instance.showError("ADB", "Intent { <b>a</b> & c }\nsecond line", project)

        assertEquals("Intent { &lt;b&gt;a&lt;/b&gt; &amp; c }<br>second line", notifications.single().content)
    }

    fun testFailureToOpenAppSettingsIsReported() {
        device(PACKAGE) { if ("am start" in it) ProcessOutput(0, "Error: Activity not started, unable to resolve Intent") else null }

        assertFalse(await(service.openAppSettings(SERIAL, PACKAGE, project)).isSuccess)

        assertEquals(NotificationType.ERROR, notifications.last().type)
        assertTrue(notices().last(), "unable to resolve Intent" in notices().last())
    }

    fun testMemoryResultIsExplained() {
        device(PACKAGE) { if ("meminfo" in it) ProcessOutput(0, "Applications Memory Usage (in Kilobytes)") else null }
        await(service.getAppMemoryInfo(SERIAL, PACKAGE, project))
        assertTrue(notices().last(), "Output Console" in notices().last())

        device(PACKAGE) { if ("meminfo" in it) ProcessOutput(0, "No process found for: $PACKAGE") else null }
        await(service.getAppMemoryInfo(SERIAL, PACKAGE, project))
        assertEquals(NotificationType.WARNING, notifications.last().type)
        assertTrue(notices().last(), "is not running" in notices().last())

        device(PACKAGE) { if ("meminfo" in it) ProcessOutput(1, "", "device offline") else null }
        await(service.getAppMemoryInfo(SERIAL, PACKAGE, project))
        assertEquals(NotificationType.ERROR, notifications.last().type)
    }

    fun testMenuActionsUseTheProjectPackage() {
        device(PACKAGE)
        service.setProjectPackage(project, PACKAGE)

        perform(OpenAppSettingsAction())
        waitUntil("No se abrieron los ajustes") {
            "am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$PACKAGE" in shellCommands()
        }
        perform(AppMemoryInfoAction())
        waitUntil("No se consultó la memoria") { "dumpsys meminfo $PACKAGE" in shellCommands() }
    }

    fun testCurrentAppButtonSetsTheTargetPackage() {
        device(PACKAGE) {
            if ("dumpsys window" in it) ProcessOutput(0, "mCurrentFocus=Window{1a u0 $PACKAGE/.Main\$Inner}") else null
        }
        val panel = panel()

        clickButton(panel, "Current App")

        waitUntil("No se cambió el paquete") { packageField(panel).text == PACKAGE }
        assertEquals(PACKAGE, savedPackage())
    }

    fun testFromDeviceButtonListsTheInstalledApps() {
        device(PACKAGE, "com.other.app")
        val panel = panel()
        answerInputs("com.other.app")

        clickButton(panel, "From Device...")

        waitUntil("No se cambió el paquete") { packageField(panel).text == "com.other.app" }
        assertTrue("pm list packages -3" in shellCommands())
    }

    fun testFailedPackageListIsNotShownAsEmpty() {
        device { if ("list packages" in it) ProcessOutput(1, "", "device offline") else null }
        val panel = panel()
        answerDialogs { 0 }

        clickButton(panel, "From Device...")

        waitUntil("No se avisó del fallo") { notices().any { "device offline" in it } }
        assertTrue(dialogs.isEmpty())
    }

    private fun panel(): AdbToolsPanel {
        await(DeviceManagerService.instance.refreshDevices())
        return AdbToolsPanel(project).also { Disposer.register(testRootDisposable, it) }
    }

    private fun packageField(panel: AdbToolsPanel) = UIUtil.findComponentsOfType(panel, JBTextField::class.java).first()
}
