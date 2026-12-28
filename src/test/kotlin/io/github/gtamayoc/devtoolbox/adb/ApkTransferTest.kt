package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput

class ApkTransferTest : AdbPlatformTestCase() {

    fun testInstallUsesLongTimeout() {
        respond = { ProcessOutput(0, "Success") }

        assertTrue(await(AppActionService.instance.installApk(SERIAL, "/tmp/app.apk", project)).isSuccess)

        assertTrue(commands().single { "install" in it.args }.timeoutSeconds >= 300)
    }

    fun testExtractUsesLongTimeoutOnlyForPull() {
        respond = { args -> ProcessOutput(0, if ("path" in args) "package:/data/app/base.apk" else "") }

        assertTrue(await(AppActionService.instance.extractApk(SERIAL, "com.example.app", "/tmp", project)))

        assertTrue(commands().single { "pull" in it.args }.timeoutSeconds >= 300)
        val others = commands().filter { "pull" !in it.args }
        assertTrue(others.isNotEmpty())
        assertTrue(others.all { it.timeoutSeconds == AdbCommandExecutor.DEFAULT_TIMEOUT_SECONDS })
    }

    private companion object {
        const val SERIAL = "emulator-5554"
    }
}
