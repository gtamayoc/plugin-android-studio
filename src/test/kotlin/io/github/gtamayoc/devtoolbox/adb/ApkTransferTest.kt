package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import java.io.File
import java.nio.file.Files

class ApkTransferTest : AdbPlatformTestCase() {

    private val service get() = AppActionService.instance
    private lateinit var destination: File

    override fun setUp() {
        super.setUp()
        destination = Files.createTempDirectory("apk").toFile()
    }

    override fun tearDown() {
        destination.deleteRecursively()
        super.tearDown()
    }

    fun testInstallUsesLongTimeout() {
        respond = { ProcessOutput(0, "Success") }

        assertTrue(await(service.installApk(SERIAL, "/tmp/app.apk", project)).isSuccess)

        assertTrue(commands().single { "install" in it.args }.timeoutSeconds >= 300)
    }

    fun testFailedInstallationIsReported() {
        respond = { ProcessOutput(1, "", "adb: failed to install app.apk: Failure [INSTALL_FAILED_VERSION_DOWNGRADE]") }

        assertFalse(await(service.installApk(SERIAL, "/tmp/app.apk", project)).isSuccess)

        assertEquals(NotificationType.ERROR, notifications.last().type)
        assertTrue(notices().last(), "INSTALL_FAILED_VERSION_DOWNGRADE" in notices().last())
    }

    fun testSingleApkIsSavedAsOneFile() {
        device(PACKAGE)

        assertTrue(extract())

        assertEquals(listOf("/data/app/base.apk", "$destination/${PACKAGE}_base.apk"), pulls().single())
        assertEmpty(destination.list()!!)
        val others = commands().filter { "pull" !in it.args }
        assertTrue(others.all { it.timeoutSeconds == AdbCommandExecutor.DEFAULT_TIMEOUT_SECONDS })
        assertTrue(commands().single { "pull" in it.args }.timeoutSeconds >= 300)
    }

    fun testEveryPartIsSavedInAFolder() {
        device(PACKAGE) { if ("pm path" in it) ProcessOutput(0, PARTS.joinToString("\r\n") { part -> "package:$FOLDER/$part" }) else null }

        assertTrue(extract())

        assertEquals(PARTS.map { listOf("$FOLDER/$it", "$destination/${PACKAGE}_apk/$it") }, pulls())
        assertTrue(File(destination, "${PACKAGE}_apk").isDirectory)
        assertTrue(notices().last(), "adb install-multiple ${PARTS.joinToString(" ")}" in notices().last())
    }

    fun testFailedPartIsNamed() {
        device(PACKAGE) {
            when {
                "pm path" in it -> ProcessOutput(0, PARTS.joinToString("\n") { part -> "package:$FOLDER/$part" })
                PARTS[1] in it -> ProcessOutput(1, "", "adb: error: failed to copy: Permission denied")
                else -> null
            }
        }

        assertFalse(extract())

        assertEquals("Las demás partes se extraen igualmente", PARTS.size, pulls().size)
        assertEquals(NotificationType.ERROR, notifications.last().type)
        val notice = notices().last()
        assertTrue(notice, "Could not extract 1 of 3" in notice && "${PARTS[1]}: adb: error" in notice && PARTS[2] !in notice)
    }

    fun testMissingPathIsReported() {
        var queries = 0
        device(PACKAGE) { if ("pm path" in it && ++queries > 1) ProcessOutput(1, "", "device offline") else null }

        assertFalse(extract())

        assertTrue(pulls().isEmpty())
        assertTrue(notices().last(), "Could not locate the APK of $PACKAGE" in notices().last())
    }

    private fun extract() = await(service.extractApk(SERIAL, PACKAGE, destination.path, project))

    /** Origen y destino de cada copia. */
    private fun pulls() = commands().filter { "pull" in it.args }.map { it.args.takeLast(2) }

    private companion object {
        const val FOLDER = "/data/app/~~Ab1==/com.example.app-Cd2=="
        val PARTS = listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.es.apk")
    }
}
