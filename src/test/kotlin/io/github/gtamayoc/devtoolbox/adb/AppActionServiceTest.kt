package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.ui.Messages
import io.github.gtamayoc.devtoolbox.adb.actions.StartAppAction
import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.PermissionService
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import java.util.concurrent.CompletableFuture

class AppActionServiceTest : AdbPlatformTestCase() {

    private val service get() = AppActionService.instance

    // ----------------- Nombre del paquete -----------------

    fun testInvalidPackageIsRejectedWithoutRunningAdb() {
        val permissions = PermissionService.instance
        val actions = listOf<(String) -> CompletableFuture<*>>(
            { service.clearData(SERIAL, it, project) },
            { service.clearDataAndRestart(SERIAL, it, project = project) },
            { service.killApp(SERIAL, it, project) },
            { service.startApp(SERIAL, it, project = project) },
            { service.restartApp(SERIAL, it, project = project) },
            { service.uninstall(SERIAL, it, project) },
            { service.openAppSettings(SERIAL, it, project) },
            { service.getAppMemoryInfo(SERIAL, it, project) },
            { service.extractApk(SERIAL, it, "/tmp", project) },
            { permissions.grantAllPermissions(SERIAL, it, project) },
            { permissions.revokeAllPermissions(SERIAL, it, project) },
            { permissions.revokePermissionsAndRestart(SERIAL, it, project) }
        )
        val names = listOf("com.example;reboot", "$(reboot)", "a|b", "")

        for (name in names) for (action in actions) await(action(name))

        assertTrue(commands().toString(), commands().isEmpty())
        assertEquals(names.size * actions.size, notices().count { it.startsWith("Invalid Package Name") })
    }

    fun testPackageOfAnotherProjectIsNotUsed() {
        state.setPackageForProject("/another/project", "com.other.app")

        assertEquals("", await(service.detectCurrentProjectPackage(project, SERIAL)))
    }

    fun testChosenPackageIsKeptAlthoughItIsNotInstalled() {
        device(VARIANT)
        service.setProjectPackage(project, PACKAGE)

        assertEquals(PACKAGE, await(service.detectCurrentProjectPackage(project, SERIAL)))
        assertTrue(commands().isEmpty())
        assertEquals(PACKAGE, savedPackage())
    }

    // ----------------- Confirmación -----------------

    fun testActionsOnAVariantAreConfirmedWithBothNames() {
        for ((command, action) in destructiveActions()) {
            device(VARIANT)
            dialogs.clear()
            answerDialogs { Messages.YES }
            service.setProjectPackage(project, PACKAGE)

            assertTrue(await(action()).isSuccess)

            val message = dialogs.single()
            assertTrue(message, "$PACKAGE is not installed" in message && "$VARIANT on $SERIAL?" in message)
            assertTrue(commands().any { it.args.joinToString(" ").endsWith("$command $VARIANT") })
            assertEquals(VARIANT, savedPackage())
        }
    }

    fun testCancellingChangesNothing() {
        device(VARIANT)
        service.setProjectPackage(project, PACKAGE)

        for (answer in listOf(Messages.NO, CLOSED)) {
            answerDialogs { answer }
            for ((_, action) in destructiveActions()) assertFalse(await(action()).isSuccess)
        }

        assertEquals(6, dialogs.size)
        assertOnlyQueries()
        assertEquals(PACKAGE, savedPackage())
    }

    fun testUninstallIsAlwaysConfirmedOnce() {
        device(PACKAGE)
        answerDialogs { Messages.YES }

        assertTrue(await(service.uninstall(SERIAL, PACKAGE, project)).isSuccess)

        assertEquals("Uninstall $PACKAGE on $SERIAL?", dialogs.single())
        assertEquals(listOf("-s", SERIAL, "uninstall", PACKAGE), commands().last().args)
    }

    fun testClearingTheRequestedAppNeedsNoConfirmation() {
        device(PACKAGE)
        answerDialogs { Messages.NO }

        assertTrue(await(service.clearData(SERIAL, PACKAGE, project)).isSuccess)

        assertTrue(dialogs.isEmpty())
        assertEquals("pm clear $PACKAGE", shellCommands().last())
    }

    fun testNothingRunsWhenTheAppIsNotInstalled() {
        device("com.example.wallet", "com.other")
        val actions = destructiveActions().map { it.second } + { service.killApp(SERIAL, PACKAGE, project) }

        for (action in actions) {
            notifications.clear()
            assertFalse(await(action()).isSuccess)
            val notice = notices().single()
            assertTrue(notice, "App Not Installed" in notice && "com.example.wallet" in notice && "com.other" !in notice)
        }

        assertOnlyQueries()
    }

    fun testFailureToListPackagesIsReported() {
        device { if ("list packages" in it) ProcessOutput(1, "", "device offline") else null }

        assertNull(await(service.getInstalledPackages(SERIAL, thirdPartyOnly = true, project = project)))
        assertFalse(await(service.clearData(SERIAL, PACKAGE, project)).isSuccess)

        assertTrue(notices().all { "device offline" in it })
        assertOnlyQueries()
    }

    // ----------------- Inicio -----------------

    fun testErrorWithCodeZeroStartsWithTheNextMethod() {
        device(PACKAGE) { if ("am start -W -n" in it) ProcessOutput(0, "Error: Activity class does not exist.") else null }

        assertTrue(await(service.startApp(SERIAL, PACKAGE, project = project)).isSuccess)

        assertEquals(
            listOf("am start -W -n '$PACKAGE/.MainActivity'", "am start -W -a android.intent.action.MAIN -c $LAUNCHER -p $PACKAGE"),
            startCommands()
        )
        assertTrue(notices().last(), "Started $PACKAGE" in notices().last())
    }

    fun testWarningMeansTheAppIsAlreadyOpen() {
        device(PACKAGE) { if ("am start" in it) ProcessOutput(0, "Warning: Activity not started, already on top") else null }

        assertTrue(await(service.startApp(SERIAL, PACKAGE, project = project)).isSuccess)

        assertEquals(1, startCommands().size)
    }

    fun testFirstErrorIsReportedWhenEveryMethodFails() {
        device(PACKAGE) {
            when {
                "am start -W -n" in it -> ProcessOutput(0, "Error: first")
                "am start" in it -> ProcessOutput(0, "Error: second")
                "monkey" in it -> ProcessOutput(0, "** No activities found to run, monkey aborted.")
                else -> null
            }
        }

        assertFalse(await(service.startApp(SERIAL, PACKAGE, project = project)).isSuccess)

        assertEquals(3, startCommands().size)
        assertTrue(notices().last(), "Error: first" in notices().last())
    }

    fun testDebuggerStartDoesNotWaitForTheApp() {
        device(PACKAGE)

        assertTrue(await(service.startApp(SERIAL, PACKAGE, withDebugger = true, project = project)).isSuccess)

        assertTrue("am set-debug-app -w $PACKAGE" in shellCommands())
        assertEquals(listOf("am start -D -n '$PACKAGE/.MainActivity'"), startCommands())
    }

    fun testSystemChooserIsNotStarted() {
        device(PACKAGE) {
            when {
                "resolve-activity" in it -> ProcessOutput(0, "priority=0\nandroid/com.android.internal.app.ResolverActivity")
                "dumpsys package" in it -> ProcessOutput(
                    0, "1a2b $PACKAGE/.Main\$Inner filter 3c4d\n  Action: \"android.intent.action.MAIN\"\n  Category: \"$LAUNCHER\""
                )
                else -> null
            }
        }

        await(service.startApp(SERIAL, PACKAGE, project = project))

        assertEquals(listOf("am start -W -n '$PACKAGE/.Main\$Inner'"), startCommands())
    }

    fun testAppIsNotStartedWhenThePreviousStepFails() {
        device(PACKAGE) { if ("force-stop" in it || "pm clear" in it) ProcessOutput(1, "Failed") else null }

        assertFalse(await(service.restartApp(SERIAL, PACKAGE, project = project)).isSuccess)
        assertFalse(await(service.clearDataAndRestart(SERIAL, PACKAGE, project = project)).isSuccess)

        assertTrue(startCommands().isEmpty())
    }

    fun testRestartStopsAndStartsTheApp() {
        device(PACKAGE)

        assertTrue(await(service.restartApp(SERIAL, PACKAGE, project = project)).isSuccess)
        assertTrue(await(service.clearDataAndRestart(SERIAL, PACKAGE, project = project)).isSuccess)

        val steps = shellCommands().filter { "force-stop" in it || "pm clear" in it || "am start" in it }
        assertEquals(listOf("am force-stop", "am start", "pm clear", "am start"), steps.map { it.split(' ').take(2).joinToString(" ") })
    }

    // ----------------- Número de procesos -----------------

    fun testStartingFromTheMenuUsesFourProcesses() {
        device(PACKAGE)
        service.setProjectPackage(project, PACKAGE)

        perform(StartAppAction())
        waitUntil("La app no se inició") { notices().any { "Started $PACKAGE" in it } }

        assertEquals(commands().toString(), 4, commands().size)
    }

    fun testVariantIsFoundWithOneQuery() {
        device("$PACKAGE.uat")

        assertEquals("$PACKAGE.uat", await(service.findTargetApp(SERIAL, PACKAGE, project)))

        assertEquals(listOf("pm path $PACKAGE", "pm list packages"), shellCommands())
    }

    fun testSuggestionsIgnoreGenericWords() {
        val installed = listOf("android", "com.acme.possettings", "com.example.shop", "com.pos.master", "com.acme.pay.demo")

        assertEquals(
            listOf("com.acme.pay.demo", "com.acme.possettings"),
            AppActionService.findSimilarPackages("com.acme.pay.debug", installed)
        )
    }

    /** Comando de cada acción que elimina datos y la propia acción. */
    private fun destructiveActions() = listOf<Pair<String, () -> CompletableFuture<AdbCommandResult>>>(
        "pm clear" to { service.clearData(SERIAL, PACKAGE, project) },
        "pm clear" to { service.clearDataAndRestart(SERIAL, PACKAGE, project = project) },
        "uninstall" to { service.uninstall(SERIAL, PACKAGE, project) }
    )

    private fun startCommands() = shellCommands().filter { it.startsWith("am start") || it.startsWith("monkey") }

    private fun assertOnlyQueries() {
        val others = commands().filter { "path" !in it.args && "list" !in it.args }
        assertTrue(others.toString(), others.isEmpty())
    }

    private companion object {
        const val VARIANT = "$PACKAGE.debug"
        const val LAUNCHER = "android.intent.category.LAUNCHER"
    }
}
