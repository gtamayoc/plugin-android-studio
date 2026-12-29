package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import com.intellij.openapi.actionSystem.AnAction
import io.github.gtamayoc.devtoolbox.adb.actions.DisableMobileDataAction
import io.github.gtamayoc.devtoolbox.adb.actions.EnableMobileDataAction
import io.github.gtamayoc.devtoolbox.adb.actions.EnableWifiAction
import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.service.DeviceNetworkService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import java.util.concurrent.CompletableFuture

class DeviceNetworkServiceTest : AdbPlatformTestCase() {

    private val service get() = DeviceNetworkService.instance

    fun testFirstCommandIsEnough() {
        for (change in changes()) {
            val before = shellCommands().size
            assertTrue(await(change.run()).isSuccess)
            assertEquals(change.commands.take(1), shellCommands().drop(before))
            assertEquals(NotificationType.INFORMATION, notifications.last().type)
            assertTrue(notices().last(), change.success in notices().last())
        }
    }

    /** En Android 8 y anteriores `cmd wifi` no existe, pero termina con código 0. */
    fun testAlternativeIsUsedWhenTheFirstCommandDoesNotExist() {
        for (answer in listOf("No shell command implementation.", "Unknown command: set-wifi-enabled")) {
            respond = { args -> ProcessOutput(0, if ("cmd wifi" in args.last()) answer else "") }
            for (change in changes().filter { it.commands.size == 2 }) {
                val before = shellCommands().size
                assertTrue(await(change.run()).isSuccess)
                assertEquals(change.commands, shellCommands().drop(before))
                assertTrue(notices().last(), change.success in notices().last())
            }
        }
    }

    fun testFailureIsReported() {
        respond = { ProcessOutput(0, "java.lang.SecurityException: not allowed") }
        for (change in changes()) {
            assertFalse(await(change.run()).isSuccess)
            assertEquals(NotificationType.ERROR, notifications.last().type)
            assertTrue(notices().last(), "Failed to" in notices().last() && "not allowed" in notices().last())
        }
    }

    fun testMenuActions() {
        device()
        val actions = mapOf<AnAction, String>(
            EnableWifiAction() to "cmd wifi set-wifi-enabled enabled",
            EnableMobileDataAction() to "svc data enable",
            DisableMobileDataAction() to "svc data disable"
        )
        for ((action, command) in actions) {
            perform(action)
            waitUntil("No se ejecutó «$command»") { command in shellCommands() }
        }
    }

    private class Change(val commands: List<String>, val success: String, val run: () -> CompletableFuture<AdbCommandResult>)

    private fun changes() = listOf(
        Change(listOf("cmd wifi set-wifi-enabled enabled", "svc wifi enable"), "Wi-Fi enabled") { service.enableWifi(SERIAL, project) },
        Change(listOf("cmd wifi set-wifi-enabled disabled", "svc wifi disable"), "Wi-Fi disabled") { service.disableWifi(SERIAL, project) },
        Change(listOf("svc data enable"), "Mobile Data enabled") { service.enableMobileData(SERIAL, project) },
        Change(listOf("svc data disable"), "Mobile Data disabled") { service.disableMobileData(SERIAL, project) }
    )
}
