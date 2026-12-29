package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.model.isValidPackageName
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture

@Service(Service.Level.APP)
class AppActionService {

    /** Acción que elimina datos: pide confirmación si la app instalada no es la pedida o si [alwaysAsk]. */
    private enum class DestructiveAction(val title: String, val verb: String, val alwaysAsk: Boolean) {
        CLEAR_DATA("Clear Data", "Clear all data of", alwaysAsk = false),
        UNINSTALL("Uninstall", "Uninstall", alwaysAsk = true)
    }

    // ----------------- Búsqueda de la app -----------------

    /** Paquetes instalados, en orden alfabético. Si la consulta falla, muestra el motivo y devuelve null. */
    fun getInstalledPackages(
        serial: String,
        thirdPartyOnly: Boolean,
        project: Project? = null
    ): CompletableFuture<List<String>?> =
        AdbCommandExecutor.instance.executeAsync(listPackagesCommand(serial, thirdPartyOnly)).thenApply { result ->
            if (result.isSuccess) {
                parsePackages(result.stdout)
            } else {
                AdbNotificationService.instance.showError(
                    "Installed Packages", "Could not list the packages installed on $serial:\n${result.fullOutput}", project
                )
                null
            }
        }

    /**
     * Busca la app instalada que corresponde a [packageName]: el propio paquete o una variante de compilación, que
     * queda guardada como paquete del proyecto. Si el nombre no es válido, no hay ninguna instalada o el usuario
     * cancela una acción destructiva, muestra el motivo y devuelve null.
     */
    fun findTargetApp(serial: String, packageName: String, project: Project? = null): CompletableFuture<String?> =
        findTargetApp(serial, packageName, project, destructive = null)

    private fun findTargetApp(
        serial: String,
        packageName: String,
        project: Project?,
        destructive: DestructiveAction?
    ): CompletableFuture<String?> {
        val requested = packageName.trim()
        if (!isValidPackageName(requested)) {
            AdbNotificationService.instance.showError(
                "Invalid Package Name", "'$requested' is not a valid Android package name.", project
            )
            return completedFuture(null)
        }

        return AdbCommandExecutor.instance.executeAsync(pathCommand(serial, requested)).thenCompose { path ->
            if ("package:" in path.stdout) completedFuture(requested) else findInstalledVariant(serial, requested, project)
        }.thenCompose { installed ->
            when {
                installed == null -> completedFuture(null)
                destructive == null || (installed == requested && !destructive.alwaysAsk) -> completedFuture(installed)
                else -> confirmDestructive(destructive, serial, requested, installed, project)
                    .thenApply { confirmed -> installed.takeIf { confirmed } }
            }
        }.thenApply { installed ->
            if (installed != null && installed != requested) {
                setProjectPackage(project, installed)
                AdbNotificationService.instance.showInfo(
                    "App Package Resolved", "Using the installed variant $installed ($requested is not installed)", project
                )
            }
            installed
        }
    }

    private fun confirmDestructive(
        action: DestructiveAction,
        serial: String,
        requested: String,
        installed: String,
        project: Project?
    ): CompletableFuture<Boolean> {
        val reason = if (installed == requested) "" else
            "$requested is not installed on $serial, but its variant $installed is.\n\n"
        return confirmOnUiThread(project, action.title, "$reason${action.verb} $installed on $serial?", action.title)
    }

    /** Busca una variante con una sola consulta de los paquetes instalados. */
    private fun findInstalledVariant(serial: String, requested: String, project: Project?): CompletableFuture<String?> =
        getInstalledPackages(serial, thirdPartyOnly = false, project = project).thenApply { installed ->
            if (installed == null) return@thenApply null
            val variant = variantsOf(requested, project).firstOrNull { it in installed }
            if (variant == null) showNotInstalled(serial, requested, findSimilarPackages(requested, installed), project)
            variant
        }

    private fun variantsOf(packageName: String, project: Project?): List<String> {
        val fromProject = AndroidProjectPackageDetector.detect(project)?.candidatePackages.orEmpty()
        return listOf(
            "$packageName.debug",
            "$packageName.dev",
            "$packageName.uat",
            packageName.removeSuffix(".debug"),
            packageName.substringBeforeLast('.')
        ) + fromProject - packageName
    }

    private fun showNotInstalled(serial: String, packageName: String, similar: List<String>, project: Project?) {
        val suggestions = if (similar.isEmpty()) {
            "Please verify the package name or select it with 'From Device...'."
        } else {
            "Installed packages with similar names:\n" + similar.joinToString("\n") { " \u2022 $it" }
        }
        AdbNotificationService.instance.showError(
            "App Not Installed", "Package '$packageName' is not installed on device $serial.\n\n$suggestions", project
        )
    }

    // ----------------- Ciclo de vida -----------------

    fun clearData(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project, DestructiveAction.CLEAR_DATA) { pkg -> clear(serial, pkg, project) }

    fun killApp(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project) { pkg -> forceStop(serial, pkg, project) }

    fun startApp(
        serial: String,
        packageName: String,
        withDebugger: Boolean = false,
        project: Project? = null
    ): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project) { pkg -> launch(serial, pkg, withDebugger, project) }

    /** Detiene la app y la inicia. Si no se puede detener, no la inicia. */
    fun restartApp(
        serial: String,
        packageName: String,
        withDebugger: Boolean = false,
        project: Project? = null
    ): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project) { pkg ->
            forceStop(serial, pkg, project).thenLaunch(serial, pkg, withDebugger, project)
        }

    /** Borra los datos de la app y la inicia. Si no se pueden borrar, no la inicia. */
    fun clearDataAndRestart(
        serial: String,
        packageName: String,
        withDebugger: Boolean = false,
        project: Project? = null
    ): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project, DestructiveAction.CLEAR_DATA) { pkg ->
            clear(serial, pkg, project).thenLaunch(serial, pkg, withDebugger, project)
        }

    fun uninstall(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project, DestructiveAction.UNINSTALL) { pkg ->
            val notifications = AdbNotificationService.instance
            notifications.showInfo("App Actions", "Uninstalling $pkg from $serial...", project)
            AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "uninstall", pkg)).thenApply { result ->
                if (result.isSuccess && "Success" in result.stdout) {
                    notifications.showInfo("App Actions", "Successfully uninstalled $pkg", project)
                } else {
                    notifications.showError("App Actions", "Failed to uninstall $pkg:\n${result.fullOutput}", project)
                }
                result
            }
        }

    private fun onTargetApp(
        serial: String,
        packageName: String,
        project: Project?,
        destructive: DestructiveAction? = null,
        action: (pkg: String) -> CompletableFuture<AdbCommandResult>
    ): CompletableFuture<AdbCommandResult> =
        findTargetApp(serial, packageName, project, destructive).thenCompose { pkg ->
            if (pkg != null) action(pkg) else completedFuture(AdbCommandResult.notRun("No action performed on $packageName"))
        }

    private fun CompletableFuture<AdbCommandResult>.thenLaunch(
        serial: String,
        pkg: String,
        withDebugger: Boolean,
        project: Project?
    ): CompletableFuture<AdbCommandResult> =
        thenCompose { if (it.isSuccess) launch(serial, pkg, withDebugger, project) else completedFuture(it) }

    private fun clear(serial: String, pkg: String, project: Project?): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("App Actions", "Clearing data for $pkg on $serial...", project)
        return AdbCommandExecutor.instance.shellAction(serial, "pm", "clear", pkg).thenApply { result ->
            if (result.isSuccess && "Success" in result.stdout) {
                notifications.showInfo("App Actions", "Successfully cleared data for $pkg", project)
                result
            } else {
                notifications.showError("App Actions", "Failed to clear data for $pkg:\n${result.fullOutput}", project)
                result.copy(exitCode = 1)
            }
        }
    }

    private fun forceStop(serial: String, pkg: String, project: Project?): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        return AdbCommandExecutor.instance.shellAction(serial, "am", "force-stop", pkg).thenApply { result ->
            if (result.isSuccess) {
                notifications.showInfo("App Actions", "Killed/Force stopped $pkg on $serial", project)
            } else {
                notifications.showError("App Actions", "Failed to force stop $pkg:\n${result.fullOutput}", project)
            }
            result
        }
    }

    // ----------------- Inicio -----------------

    private fun launch(
        serial: String,
        pkg: String,
        withDebugger: Boolean,
        project: Project?
    ): CompletableFuture<AdbCommandResult> {
        val executor = AdbCommandExecutor.instance
        val notifications = AdbNotificationService.instance
        notifications.showInfo("App Actions", "Starting $pkg...", project)

        val debugApp = if (withDebugger) {
            executor.shellAction(serial, "am", "set-debug-app", "-w", pkg)
        } else {
            executor.shellAction(serial, "am", "clear-debug-app")
        }
        return debugApp
            .thenCompose { findLaunchActivity(serial, pkg) }
            .thenCompose { activity -> startWithFirst(serial, startCommands(pkg, activity, withDebugger)) }
            .thenApply { result ->
                if (result.isSuccess) {
                    val waiting = if (withDebugger) " (Waiting for Debugger)" else ""
                    notifications.showInfo("App Actions", "Started $pkg$waiting", project)
                } else {
                    notifications.showError("Failed to Start App", "Could not start '$pkg':\n${result.fullOutput}", project)
                }
                result
            }
    }

    /** Actividad de inicio como `paquete/actividad`, o null si no se encuentra. */
    private fun findLaunchActivity(serial: String, pkg: String): CompletableFuture<String?> {
        val executor = AdbCommandExecutor.instance
        return executor.executeAsync(listOf("-s", serial, "shell", "cmd", "package", "resolve-activity", "--brief", pkg))
            .thenCompose { resolved ->
                val activity = ActivityParser.fromResolveActivity(resolved.stdout, pkg)
                if (activity != null) {
                    completedFuture(activity)
                } else {
                    executor.executeAsync(listOf("-s", serial, "shell", "dumpsys", "package", pkg))
                        .thenApply { ActivityParser.fromDumpsysPackage(it.stdout, pkg) }
                }
            }
    }

    /** Formas de iniciar la app, de la más precisa a la más genérica. */
    private fun startCommands(pkg: String, activity: String?, withDebugger: Boolean): List<List<String>> {
        // Con el depurador no se usa -W: esperaría a que la app arranque, y la app espera al depurador.
        val start = listOf("am", "start", if (withDebugger) "-D" else "-W")
        return listOfNotNull(
            activity?.let { start + listOf("-n", shellQuote(it)) },
            start + listOf("-a", "android.intent.action.MAIN", "-c", LAUNCHER, "-p", pkg),
            listOf(MONKEY, "-p", pkg, "-c", LAUNCHER, "1")
        )
    }

    /** Prueba [commands] en orden hasta que uno inicia la app. Si todos fallan, devuelve el primer error. */
    private fun startWithFirst(
        serial: String,
        commands: List<List<String>>,
        firstError: AdbCommandResult? = null
    ): CompletableFuture<AdbCommandResult> {
        val command = commands.firstOrNull() ?: return completedFuture(firstError ?: AdbCommandResult.notRun(""))
        return AdbCommandExecutor.instance.shellAction(serial, *command.toTypedArray()).thenCompose { result ->
            val started = result.isSuccess && (command.first() != MONKEY || "Events injected: 1" in result.stdout)
            if (started) {
                completedFuture(result)
            } else {
                startWithFirst(serial, commands.drop(1), firstError ?: result.copy(exitCode = 1))
            }
        }
    }

    // ----------------- Información y APK -----------------

    fun getCurrentFocusedActivity(serial: String): CompletableFuture<String?> =
        AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "shell", "dumpsys", "window"))
            .thenApply { ActivityParser.fromDumpsysWindow(it.stdout) }

    fun openAppSettings(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project) { pkg ->
            AdbCommandExecutor.instance.shellAction(
                serial, "am", "start", "-a", "android.settings.APPLICATION_DETAILS_SETTINGS", "-d", "package:$pkg"
            ).thenApply { result ->
                if (!result.isSuccess) {
                    AdbNotificationService.instance.showError(
                        "App Settings", "Could not open the settings of $pkg:\n${result.fullOutput}", project
                    )
                }
                result
            }
        }

    /** Escribe en la consola el uso de memoria de la app, que debe estar en ejecución. */
    fun getAppMemoryInfo(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> =
        onTargetApp(serial, packageName, project) { pkg ->
            AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "shell", "dumpsys", "meminfo", pkg)).thenApply { result ->
                val notifications = AdbNotificationService.instance
                when {
                    !result.isSuccess -> notifications.showError(
                        MEMORY_TITLE, "Could not read the memory usage of $pkg:\n${result.fullOutput}", project
                    )
                    "No process found for" in result.fullOutput ->
                        notifications.showWarning(MEMORY_TITLE, "$pkg is not running on $serial.", project)
                    else -> notifications.showInfo(
                        MEMORY_TITLE, "The memory usage of $pkg is in the Output Console of the Dev Toolbelt window.", project
                    )
                }
                result
            }
        }

    fun installApk(serial: String, apkPath: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo("Install APK", "Installing APK on $serial...", project)
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "install", "-r", "-t", "-g", apkPath),
            timeoutSeconds = AdbCommandExecutor.APK_TRANSFER_TIMEOUT_SECONDS
        ).thenApply { res ->
            if (res.isSuccess && res.stdout.contains("Success")) {
                notifications.showInfo("Install APK", "APK installed successfully on $serial!", project)
            } else {
                notifications.showError("Install APK Failed", "Error installing APK:\n${res.fullOutput}", project)
            }
            res
        }
    }

    /**
     * Copia a [destDir] todas las partes de la app: un archivo si solo hay una o, si hay varias, la carpeta
     * `<paquete>_apk`. Devuelve false si falla alguna.
     */
    fun extractApk(serial: String, packageName: String, destDir: String, project: Project? = null): CompletableFuture<Boolean> =
        findTargetApp(serial, packageName, project).thenCompose { pkg ->
            if (pkg == null) return@thenCompose completedFuture(false)
            AdbCommandExecutor.instance.executeAsync(pathCommand(serial, pkg)).thenCompose { result ->
                val parts = APK_PATH.findAll(result.stdout).map { it.groupValues[1] }.toList()
                if (parts.isEmpty()) {
                    AdbNotificationService.instance.showError(
                        EXTRACT_FAILED, "Could not locate the APK of $pkg on $serial.\n${result.fullOutput}", project
                    )
                    completedFuture(false)
                } else {
                    pullApk(serial, pkg, parts, destDir, project)
                }
            }
        }

    private fun pullApk(
        serial: String,
        pkg: String,
        parts: List<String>,
        destDir: String,
        project: Project?
    ): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        val folder = "$destDir/${pkg}_apk"
        val targets = if (parts.size == 1) listOf("$destDir/${pkg}_base.apk") else parts.map { "$folder/${File(it).name}" }
        try {
            if (parts.size > 1) Files.createDirectories(Path.of(folder))
        } catch (e: IOException) {
            notifications.showError(EXTRACT_FAILED, "Could not create $folder:\n${e.message}", project)
            return completedFuture(false)
        }

        notifications.showInfo("Extract APK", "Pulling ${parts.size} APK file(s) of $pkg...", project)
        return parts.zip(targets).fold(completedFuture(emptyList<String>())) { previous, (remote, local) ->
            previous.thenCompose { failures ->
                AdbCommandExecutor.instance.executeAsync(
                    listOf("-s", serial, "pull", remote, local),
                    timeoutSeconds = AdbCommandExecutor.APK_TRANSFER_TIMEOUT_SECONDS
                ).thenApply { if (it.isSuccess) failures else failures + "${File(remote).name}: ${it.fullOutput}" }
            }
        }.thenApply { failures ->
            when {
                failures.isNotEmpty() -> notifications.showError(
                    EXTRACT_FAILED,
                    "Could not extract ${failures.size} of ${parts.size} APK file(s):\n${failures.joinToString("\n")}",
                    project
                )
                parts.size == 1 -> notifications.showInfo("Extract APK", "APK extracted to ${targets.single()}", project)
                else -> {
                    val names = targets.joinToString(" ") { File(it).name }
                    val message = "${parts.size} APK files extracted to $folder\nInstall them with: adb install-multiple $names"
                    notifications.showInfo("Extract APK", message, project)
                }
            }
            failures.isEmpty()
        }
    }

    // ----------------- Paquete del proyecto -----------------

    /** Identifica el proyecto en los ajustes. Está vacío si no hay proyecto. */
    fun getProjectKey(project: Project?): String {
        if (project == null || project.isDisposed) return ""
        return project.basePath ?: project.projectFilePath ?: project.name
    }

    /** Guarda el paquete del proyecto y avisa al panel. Si el nombre no es válido, conserva el anterior. */
    fun setProjectPackage(project: Project?, packageName: String) {
        val chosen = packageName.trim()
        if (!isValidPackageName(chosen)) return
        val state = AdbSettingsState.instance
        val key = getProjectKey(project)
        val previous = state.getPackageForProject(key).orEmpty()
        state.setPackageForProject(key, chosen)
        if (project != null && !project.isDisposed) {
            project.messageBus.syncPublisher(ProjectPackageListener.TOPIC).onPackageChosen(previous, chosen)
        }
    }

    /**
     * Paquete elegido para el proyecto o, si no hay ninguno o se pide con [forceRefresh], el que se detecta en
     * segundo plano. Devuelve un texto vacío si no lo encuentra.
     */
    fun detectCurrentProjectPackage(
        project: Project?,
        serial: String? = null,
        forceRefresh: Boolean = false
    ): CompletableFuture<String> {
        val saved = AdbSettingsState.instance.getPackageForProject(getProjectKey(project)).orEmpty()
        if (saved.isNotEmpty() && !forceRefresh) return completedFuture(saved)
        return CompletableFuture.supplyAsync(
            { detectPackage(project, serial) ?: saved },
            AppExecutorUtil.getAppExecutorService()
        )
    }

    /** Lee el proyecto y elige la variante instalada en el dispositivo o, si no hay ninguna, el paquete principal. */
    private fun detectPackage(project: Project?, serial: String?): String? {
        val detected = AndroidProjectPackageDetector.detect(project) ?: return null
        val device = serial ?: DeviceManagerService.instance.selectedDevice?.takeIf { it.isOnline }?.serial
        val installed = device?.let {
            parsePackages(AdbCommandExecutor.instance.executeSync(listPackagesCommand(it, thirdPartyOnly = false)).stdout)
        }.orEmpty()
        val variant = detected.candidatePackages.firstOrNull { it in installed } ?: return detected.primaryPackage
        setProjectPackage(project, variant)
        return variant
    }

    companion object {
        private const val LAUNCHER = "android.intent.category.LAUNCHER"
        private const val MONKEY = "monkey"
        private const val MAX_SUGGESTIONS = 5
        private const val EXTRACT_FAILED = "Extract APK Failed"
        private const val MEMORY_TITLE = "Memory Info"

        /** Cada parte de la app en la salida de `pm path`. */
        private val APK_PATH = Regex("""(?m)^package:(/.+\.apk)\s*$""")

        /** Partes de un nombre de paquete que no distinguen una app de otra. */
        private val GENERIC_WORDS = setOf("com", "org", "net", "app", "android", "debug", "dev", "uat")

        val instance: AppActionService
            get() = ApplicationManager.getApplication().getService(AppActionService::class.java)

        private fun pathCommand(serial: String, pkg: String) = listOf("-s", serial, "shell", "pm", "path", pkg)

        private fun listPackagesCommand(serial: String, thirdPartyOnly: Boolean) =
            listOf("-s", serial, "shell", "pm", "list", "packages") + if (thirdPartyOnly) listOf("-3") else emptyList()

        internal fun parsePackages(output: String): List<String> =
            output.lines().map(String::trim).filter { it.startsWith("package:") }.map { it.removePrefix("package:") }.sorted()

        /** Paquetes de [installed] que comparten palabras con [packageName], primero los que comparten más. */
        internal fun findSimilarPackages(packageName: String, installed: List<String>): List<String> {
            val words = packageName.lowercase().split('.', '_').filter { it.length > 2 && it !in GENERIC_WORDS }.toSet()
            return installed.associateWith { pkg -> words.count { it in pkg.lowercase() } }
                .filterValues { it > 0 }.entries
                .sortedByDescending { it.value }
                .take(MAX_SUGGESTIONS)
                .map { it.key }
        }
    }
}
