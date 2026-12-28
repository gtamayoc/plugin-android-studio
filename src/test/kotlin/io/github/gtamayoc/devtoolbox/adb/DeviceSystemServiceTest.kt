package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.Notification
import com.intellij.notification.NotificationType
import com.intellij.notification.Notifications
import com.intellij.testFramework.PlatformTestUtil
import io.github.gtamayoc.devtoolbox.adb.service.DeviceSystemService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

class DeviceSystemServiceTest : AdbPlatformTestCase() {

    private val notifications = CopyOnWriteArrayList<Notification>()
    private val service get() = DeviceSystemService.instance

    override fun setUp() {
        super.setUp()
        project.messageBus.connect(testRootDisposable).subscribe(Notifications.TOPIC, object : Notifications {
            override fun notify(notification: Notification) {
                notifications += notification
            }
        })
    }

    fun testFailedCommandsAreReportedAsErrors() {
        respond = { ProcessOutput(1, "", "device offline") }

        assertNotifies(NotificationType.ERROR) { service.toggleAirplaneMode(SERIAL, true, project) }
        assertNotifies(NotificationType.ERROR) { service.wakeAndUnlock(SERIAL, project) }
        assertNotifies(NotificationType.ERROR) { service.setAnimationsScale(SERIAL, 0f, project) }
        assertNotifies(NotificationType.ERROR) { service.resetScreenResolution(SERIAL, project) }
    }

    fun testSuccessfulCommandsAreReportedAsInformation() {
        assertNotifies(NotificationType.INFORMATION) { service.setAnimationsScale(SERIAL, 0f, project) }

        assertEquals(3, commands().size)
    }

    fun testScreenshotRemovesTemporaryFile() {
        assertTrue(await(service.captureScreenshot(SERIAL, "/tmp/shot.png", project)))

        assertEquals(listOf("screencap", "pull", "rm"), commands().map { call -> STEPS.first { it in call.args } })
    }

    fun testFailedDownloadStillRemovesTemporaryFile() {
        respond = { args -> ProcessOutput(if ("pull" in args) 1 else 0) }

        assertFalse(await(service.captureScreenshot(SERIAL, "/tmp/shot.png", project)))

        assertTrue(commands().any { "rm" in it.args })
    }

    fun testUnsupportedTextIsNotSent() {
        assertNotifies(NotificationType.WARNING) { service.sendText(SERIAL, "ñandú", project) }

        assertTrue(commands().isEmpty())
    }

    private fun assertNotifies(type: NotificationType, action: () -> CompletableFuture<*>) {
        notifications.clear()
        await(action())
        PlatformTestUtil.waitWithEventsDispatching("No se mostró ningún aviso", { notifications.isNotEmpty() }, 10)
        assertEquals(type, notifications.last().type)
    }

    private companion object {
        const val SERIAL = "emulator-5554"
        val STEPS = listOf("screencap", "pull", "rm")
    }
}
