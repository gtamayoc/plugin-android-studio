package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.NotificationType
import io.github.gtamayoc.devtoolbox.adb.actions.GrantPermissionsAction
import io.github.gtamayoc.devtoolbox.adb.actions.RevokePermissionsAction
import io.github.gtamayoc.devtoolbox.adb.actions.RevokePermissionsAndRestartAction
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.PermissionParser
import io.github.gtamayoc.devtoolbox.adb.service.PermissionService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput

class PermissionServiceTest : AdbPlatformTestCase() {

    private val service get() = PermissionService.instance

    // Permisos de la app en el dispositivo simulado.
    private var requested = listOf(INTERNET, CAMERA, LOCATION, CUSTOM)
    private val install = linkedSetOf(INTERNET)
    private val runtime = linkedSetOf<String>()

    /** Respuesta de `pm` para los permisos que no puede cambiar. */
    private val errors = mutableMapOf<String, String>()

    override fun setUp() {
        super.setUp()
        device(PACKAGE) { command ->
            when {
                command.startsWith("shell dumpsys package") -> ProcessOutput(0, dumpsys())
                "for p in" in command -> ProcessOutput(0, runScript(command) + "@@\n" + dumpsys())
                else -> null
            }
        }
    }

    fun testParsesOnlyTheMainUserOfTheChosenPackage() {
        runtime += listOf(CAMERA, CUSTOM)

        val permissions = PermissionParser.parse(dumpsys(), PACKAGE)!!

        assertEquals(requested, permissions.requested)
        assertEquals(setOf(INTERNET), permissions.install)
        assertEquals(setOf(CAMERA, CUSTOM), permissions.runtime)
        assertNull(PermissionParser.parse(dumpsys(), "com.example"))
        assertNull(PermissionParser.parse("", PACKAGE))
    }

    // ----------------- Conceder -----------------

    fun testGrantUsesTwoProcessesAndSkipsGrantedPermissions() {
        runtime += CAMERA

        assertTrue(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertEquals(setOf(CAMERA, LOCATION, CUSTOM), runtime)
        val afterFindingTheApp = shellCommands().filter { !it.startsWith("pm path") }
        assertEquals(2, afterFindingTheApp.size)
        assertTrue(afterFindingTheApp[1], afterFindingTheApp[1].startsWith("for p in $LOCATION $CUSTOM; do"))
        assertNotice(NotificationType.INFORMATION, "Granted 2 permission(s) to $PACKAGE.")
    }

    fun testGrantDistinguishesSkippedAndFailedPermissions() {
        requested = listOf(CAMERA, LOCATION, SIGNATURE, "com.vendor.UNKNOWN", CUSTOM)
        errors[SIGNATURE] = "Exception occurred while executing 'grant':\n" +
                "java.lang.SecurityException: Permission $SIGNATURE requested by $PACKAGE is not a changeable permission type\n" +
                "\tat com.android.server.pm.permission.PermissionManagerServiceImpl.grant(PermissionManagerServiceImpl.java:1)"
        errors["com.vendor.UNKNOWN"] = "java.lang.IllegalArgumentException: Unknown permission: com.vendor.UNKNOWN"
        errors[LOCATION] = ""
        errors[CUSTOM] = "java.lang.SecurityException: Package $PACKAGE cannot get it"

        assertFalse(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertNotice(
            NotificationType.ERROR,
            "Granted 1 permission(s) to $PACKAGE.",
            "Skipped 2 that are not runtime permissions.",
            "Failed 2:",
            "ACCESS_FINE_LOCATION: Android did not apply the change",
            "$CUSTOM: Package $PACKAGE cannot get it"
        )
    }

    fun testDevelopmentPermissionIsGrantedAsAnInstallPermission() {
        requested = listOf(SIGNATURE)
        errors[SIGNATURE] = ""
        val before = dumpsys()
        install += SIGNATURE
        val after = dumpsys()
        device(PACKAGE) { if ("for p in" in it) ProcessOutput(0, "@@ $SIGNATURE\n@@\n$after") else ProcessOutput(0, before).takeIf { _ -> "dumpsys" in it } }

        assertTrue(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertNotice(NotificationType.INFORMATION, "Granted 1 permission(s) to $PACKAGE.")
    }

    fun testNothingIsGrantedWithoutRequestedPermissions() {
        requested = emptyList()

        assertTrue(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertNoChanges()
        assertNotice(NotificationType.INFORMATION, "does not request any permissions")
    }

    fun testInvalidPermissionNameIsNotSent() {
        requested = listOf("com.example;reboot", "$(reboot)", CAMERA)

        assertTrue(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertFalse(commands().toString(), commands().any { "reboot" in it.args.last() })
        assertNotice(NotificationType.INFORMATION, "Granted 1 permission(s)", "Skipped 2")
    }

    fun testUnreadablePermissionsAreReported() {
        device(PACKAGE) { if ("dumpsys" in it) ProcessOutput(1, "", "device offline") else null }

        assertFalse(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertNoChanges()
        assertNotice(NotificationType.ERROR, "Could not read the permissions of $PACKAGE", "device offline")
    }

    fun testLostConnectionIsReportedOnce() {
        val before = dumpsys()
        device(PACKAGE) {
            if ("for p in" in it) ProcessOutput(1, "@@ $CAMERA", "device offline")
            else ProcessOutput(0, before).takeIf { _ -> "dumpsys" in it }
        }

        assertFalse(await(service.grantAllPermissions(SERIAL, PACKAGE, project)))

        assertNotice(NotificationType.ERROR, "Granted 0", "CAMERA, ACCESS_FINE_LOCATION, $CUSTOM: device offline")
    }

    // ----------------- Revocar -----------------

    fun testRevokeChangesOnlyTheRuntimePermissionsOfTheApp() {
        runtime += listOf(CAMERA, CUSTOM)

        assertTrue(await(service.revokeAllPermissions(SERIAL, PACKAGE, project)))

        assertTrue(runtime.isEmpty())
        assertEquals(setOf(INTERNET), install)
        assertTrue(shellCommands().last(), shellCommands().last().startsWith("for p in $CAMERA $CUSTOM; do"))
        assertNotice(NotificationType.INFORMATION, "Revoked 2 permission(s) of $PACKAGE.")
    }

    fun testFailedRevocationIsReportedAndTheAppIsNotRestarted() {
        runtime += listOf(CAMERA, CUSTOM)
        errors[CAMERA] = "java.lang.SecurityException: Cannot revoke policy fixed permission $CAMERA"

        assertFalse(await(service.revokePermissionsAndRestart(SERIAL, PACKAGE, project)))

        assertEquals(setOf(CAMERA), runtime)
        assertNotice(NotificationType.ERROR, "Revoked 1", "Failed 1:", "CAMERA: Cannot revoke policy fixed permission")
        assertFalse(shellCommands().any { it.startsWith("am ") })
    }

    fun testAppIsRestartedAfterRevoking() {
        runtime += CAMERA

        assertTrue(await(service.revokePermissionsAndRestart(SERIAL, PACKAGE, project)))

        assertTrue(shellCommands().any { it == "am force-stop $PACKAGE" })
        assertTrue(shellCommands().last(), shellCommands().last().startsWith("am start"))
    }

    fun testNothingIsRevokedWithoutGrantedPermissions() {
        assertTrue(await(service.revokeAllPermissions(SERIAL, PACKAGE, project)))

        assertNoChanges()
        assertNotice(NotificationType.INFORMATION, "has no runtime permissions to revoke")
    }

    // ----------------- Menú -----------------

    fun testMenuActionsUseTheProjectPackage() {
        AppActionService.instance.setProjectPackage(project, PACKAGE)

        perform(GrantPermissionsAction())
        waitUntil("No se concedieron los permisos") { notices().any { "Granted 3 permission(s) to $PACKAGE" in it } }
        perform(RevokePermissionsAction())
        waitUntil("No se revocaron los permisos") { notices().any { "Revoked 3 permission(s) of $PACKAGE" in it } }

        runtime += CAMERA
        perform(RevokePermissionsAndRestartAction())
        waitUntil("No se reinició la app") { notices().any { "Started $PACKAGE" in it } }
        assertTrue(runtime.isEmpty())
    }

    private fun assertNoChanges() = assertFalse(shellCommands().toString(), shellCommands().any { "pm grant" in it || "pm revoke" in it })

    private fun assertNotice(type: NotificationType, vararg texts: String) {
        val notice = notifications.last()
        assertEquals(notice.content, type, notice.type)
        for (text in texts) assertTrue("Falta «$text» en: ${notice.content}", text in notice.content)
    }

    /** Aplica los cambios como lo haría `pm` y devuelve lo que escribe. */
    private fun runScript(command: String): String {
        val grant = "pm grant $PACKAGE" in command
        return command.substringAfter("for p in ").substringBefore(";").split(' ').joinToString("") { permission ->
            val error = errors[permission]
            if (error == null) if (grant) runtime += permission else runtime -= permission
            "@@ $permission\n" + if (error.isNullOrEmpty()) "" else "$error\n"
        }
    }

    /** Salida de `dumpsys package` con el formato de Android 14, otro usuario y la versión original de la app. */
    private fun dumpsys(): String = buildString {
        appendLine("Activity Resolver Table:")
        appendLine("  Non-Data Actions:")
        appendLine("Packages:")
        appendLine("  Package [$PACKAGE] (6135ef0):")
        appendLine("    appId=10189")
        appendLine("    declared permissions:")
        appendLine("      $PACKAGE.DECLARED: prot=signature, INSTALLED")
        if (requested.isNotEmpty()) appendLine("    requested permissions:")
        requested.forEach { appendLine("      $it") }
        appendLine("    install permissions:")
        install.forEach { appendLine("      $it: granted=true") }
        appendLine("    User 0: ceDataInode=1234 installed=true hidden=false")
        appendLine("      installReason=4")
        appendLine("      gids=[3003]")
        appendLine("      runtime permissions:")
        appendLine("        android.permission.READ_SMS: granted=false, flags=[ USER_SET]")
        runtime.forEach { appendLine("        $it: granted=true, flags=[ USER_SET|USER_SENSITIVE_WHEN_GRANTED]") }
        appendLine()
        appendLine("    User 10: ceDataInode=0 installed=true hidden=false")
        appendLine("      runtime permissions:")
        appendLine("        android.permission.READ_CONTACTS: granted=true")
        appendLine()
        appendLine("Hidden system packages:")
        appendLine("  Package [$PACKAGE] (1a2b3c):")
        appendLine("    requested permissions:")
        appendLine("      android.permission.WRITE_SETTINGS")
    }

    private companion object {
        const val INTERNET = "android.permission.INTERNET"
        const val CAMERA = "android.permission.CAMERA"
        const val LOCATION = "android.permission.ACCESS_FINE_LOCATION"
        const val SIGNATURE = "android.permission.WRITE_SECURE_SETTINGS"
        const val CUSTOM = "com.vendor.printer.permission.PRINT"
    }
}
