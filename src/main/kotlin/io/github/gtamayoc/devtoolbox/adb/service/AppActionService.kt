package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class AppActionService {

    fun isPackageInstalled(serial: String, packageName: String): CompletableFuture<Boolean> {
        val cleanPkg = packageName.trim()
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "pm", "path", cleanPkg)
        ).thenApply { res ->
            res.isSuccess && res.stdout.contains("package:")
        }
    }

    fun getInstalledPackages(serial: String, thirdPartyOnly: Boolean = true): CompletableFuture<List<String>> {
        val args = if (thirdPartyOnly) {
            listOf("-s", serial, "shell", "pm", "list", "packages", "-3")
        } else {
            listOf("-s", serial, "shell", "pm", "list", "packages")
        }

        return AdbCommandExecutor.instance.executeAsync(args).thenApply { res ->
            val list = mutableListOf<String>()
            if (res.isSuccess) {
                for (line in res.stdout.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("package:")) {
                        list.add(trimmed.removePrefix("package:").trim())
                    }
                }
            }
            list.sorted()
        }
    }

    fun findSimilarInstalledPackages(serial: String, query: String): CompletableFuture<List<String>> {
        val cleanQuery = query.trim().lowercase()
        return getInstalledPackages(serial, thirdPartyOnly = false).thenApply { allPackages ->
            // Match substring or common keywords
            val keywords = cleanQuery.split(".", "_", "-").filter { it.length > 2 }
            allPackages.filter { pkg ->
                val lowerPkg = pkg.lowercase()
                lowerPkg.contains(cleanQuery) || keywords.any { kw -> lowerPkg.contains(kw) }
            }.take(5)
        }
    }

    fun getCurrentFocusedActivity(serial: String): CompletableFuture<String?> {
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "dumpsys", "window")
        ).thenApply { res ->
            if (res.isSuccess) {
                // Parse mCurrentFocus=Window{... u0 pkg/activity}
                val match = Regex("""mCurrentFocus=Window\{[^\}]+\s+([a-zA-Z0-9._]+/[a-zA-Z0-9._]+)\}""").find(res.stdout)
                if (match != null) {
                    return@thenApply match.groupValues[1]
                }
                val matchApp = Regex("""mFocusedApp=ActivityRecord\{[^\}]+\s+([a-zA-Z0-9._]+/[a-zA-Z0-9._]+)""").find(res.stdout)
                if (matchApp != null) {
                    return@thenApply matchApp.groupValues[1]
                }
            }
            null
        }
    }

    /**
     * Resolves the exact component (package/activity) to launch using a multi-step strategy.
     */
    fun resolveLaunchActivity(serial: String, packageName: String): CompletableFuture<String?> {
        val cleanPkg = packageName.trim()
        val executor = AdbCommandExecutor.instance

        // Strategy 1: cmd package resolve-activity --brief <pkg>
        return executor.executeAsync(listOf("-s", serial, "shell", "cmd", "package", "resolve-activity", "--brief", cleanPkg))
            .thenCompose { res1 ->
                val component = parseComponentFromResolve(res1.stdout, cleanPkg)
                if (component != null) {
                    CompletableFuture.completedFuture(component)
                } else {
                    // Strategy 2: dumpsys package <pkg> -> parse declared activities
                    executor.executeAsync(listOf("-s", serial, "shell", "dumpsys", "package", cleanPkg)).thenApply { res2 ->
                        parseActivityFromDumpsys(res2.stdout, cleanPkg)
                    }
                }
            }
    }

    private fun parseComponentFromResolve(output: String, targetPkg: String): String? {
        for (line in output.lines().reversed()) {
            val trimmed = line.trim()
            if (trimmed.contains("/") && !trimmed.startsWith("priority=") && !trimmed.contains("No activity found")) {
                val comp = trimmed.split(Regex("""\s+""")).lastOrNull() ?: trimmed
                if (comp.contains("/")) return comp
            }
        }
        return null
    }

    private fun parseActivityFromDumpsys(output: String, targetPkg: String): String? {
        var inActivitySection = false
        var candidateActivity: String? = null
        var foundMainActivity: String? = null

        for (line in output.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("Activity Resolver Table:") || trimmed.startsWith("Non-Data Actions:")) {
                inActivitySection = true
                continue
            }
            if (inActivitySection && (trimmed.startsWith("Receiver Resolver Table:") || trimmed.startsWith("Service Resolver Table:"))) {
                break
            }

            if (trimmed.contains("$targetPkg/")) {
                val match = Regex("""($targetPkg/[a-zA-Z0-9._]+)""").find(trimmed)
                if (match != null) {
                    val comp = match.groupValues[1]
                    if (candidateActivity == null) candidateActivity = comp
                }
            }

            if (trimmed.contains("android.intent.action.MAIN")) {
                if (candidateActivity != null) {
                    foundMainActivity = candidateActivity
                }
            }
        }

        return foundMainActivity ?: candidateActivity
    }

    fun clearData(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        val cleanPkg = packageName.trim()

        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            notifications.showInfo("App Actions", "Clearing data for $targetPkg on $serial...", project)

            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "pm", "clear", targetPkg)
            ).thenApply { res ->
                if (res.isSuccess && res.stdout.contains("Success")) {
                    notifications.showInfo("App Actions", "Successfully cleared data for $targetPkg", project)
                } else {
                    notifications.showError("App Actions", "Failed to clear data for $targetPkg:\n${res.fullOutput}", project)
                }
                res
            }
        }
    }

    fun forceStop(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        val cleanPkg = packageName.trim()

        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "am", "force-stop", targetPkg)
            ).thenApply { res ->
                if (res.isSuccess) {
                    notifications.showInfo("App Actions", "Killed/Force stopped $targetPkg on $serial", project)
                } else {
                    notifications.showError("App Actions", "Failed to force stop $targetPkg:\n${res.fullOutput}", project)
                }
                res
            }
        }
    }

    fun killApp(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        return forceStop(serial, packageName, project)
    }

    /**
     * Robust app launcher with automatic package verification, component resolution, and fallbacks.
     */
    fun startApp(
        serial: String,
        packageName: String,
        withDebugger: Boolean = false,
        project: Project? = null
    ): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        val cleanPkg = packageName.trim()

        // Step 1: Verify if package or variant is installed
        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            if (resolvedPkg == null) {
                // Search similar installed packages
                findSimilarInstalledPackages(serial, cleanPkg).thenApply { suggestions ->
                    val suggestionMsg = if (suggestions.isNotEmpty()) {
                        "\n\nInstalled packages found on device with similar names:\n" + suggestions.joinToString("\n") { " \u2022 $it" }
                    } else {
                        "\n\nPlease verify the package name or select it from 'Select from Device...'."
                    }
                    val errorMsg = "Package '$cleanPkg' is not installed on device $serial.$suggestionMsg"
                    notifications.showError("App Not Installed", errorMsg, project)
                    AdbCommandResult(
                        command = listOf("pm", "path", cleanPkg),
                        exitCode = 1,
                        stdout = "",
                        stderr = errorMsg,
                        durationMs = 0
                    )
                }
            } else {
                val targetPkg = resolvedPkg

                // Step 2: Configure debugger flag if requested
                val debugFuture = if (withDebugger) {
                    notifications.showInfo("App Actions", "Configuring debug mode for $targetPkg (Waiting for Debugger)...", project)
                    AdbCommandExecutor.instance.executeAsync(
                        listOf("-s", serial, "shell", "am", "set-debug-app", "-w", targetPkg)
                    )
                } else {
                    notifications.showInfo("App Actions", "Starting $targetPkg...", project)
                    AdbCommandExecutor.instance.executeAsync(
                        listOf("-s", serial, "shell", "am", "clear-debug-app")
                    )
                }

                // Step 3: Resolve exact launch activity
                debugFuture.thenCompose {
                    resolveLaunchActivity(serial, targetPkg).thenCompose { component ->
                        if (component != null) {
                            // Launch exact component via am start
                            val startCmd = mutableListOf("-s", serial, "shell", "am", "start", "-W")
                            if (withDebugger) startCmd.add("-D")
                            startCmd.addAll(listOf("-n", component))

                            AdbCommandExecutor.instance.executeAsync(startCmd).thenApply { res ->
                                if (res.isSuccess) {
                                    val dbgMsg = if (withDebugger) " (Waiting for Debugger)" else ""
                                    notifications.showInfo("App Actions", "Started $component$dbgMsg", project)
                                } else {
                                    notifications.showWarning("App Actions", "Launch output:\n${res.fullOutput}", project)
                                }
                                res
                            }
                        } else {
                            // Fallback 1: am start with MAIN & LAUNCHER intent
                            val intentCmd = mutableListOf("-s", serial, "shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", targetPkg)
                            if (withDebugger) intentCmd.add("-D")

                            AdbCommandExecutor.instance.executeAsync(intentCmd).thenCompose { resIntent ->
                                if (resIntent.isSuccess && !resIntent.stdout.contains("Error: Activity not started")) {
                                    notifications.showInfo("App Actions", "Started $targetPkg via intent", project)
                                    CompletableFuture.completedFuture(resIntent)
                                } else {
                                    // Fallback 2: monkey launcher
                                    AdbCommandExecutor.instance.executeAsync(
                                        listOf("-s", serial, "shell", "monkey", "-p", targetPkg, "-c", "android.intent.category.LAUNCHER", "1")
                                    ).thenApply { monkeyRes ->
                                        if (monkeyRes.isSuccess && monkeyRes.stdout.contains("Events injected: 1")) {
                                            notifications.showInfo("App Actions", "Started $targetPkg via monkey", project)
                                        } else {
                                            notifications.showError(
                                                "Failed to Start App",
                                                "Could not find a launcher activity for '$targetPkg':\n${monkeyRes.fullOutput}",
                                                project
                                            )
                                        }
                                        monkeyRes
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun restartApp(
        serial: String,
        packageName: String,
        withDebugger: Boolean = false,
        project: Project? = null
    ): CompletableFuture<AdbCommandResult> {
        val cleanPkg = packageName.trim()
        return forceStop(serial, cleanPkg, project).thenCompose {
            startApp(serial, cleanPkg, withDebugger, project)
        }
    }

    fun clearDataAndRestart(
        serial: String,
        packageName: String,
        withDebugger: Boolean = false,
        project: Project? = null
    ): CompletableFuture<AdbCommandResult> {
        val cleanPkg = packageName.trim()
        return clearData(serial, cleanPkg, project).thenCompose {
            startApp(serial, cleanPkg, withDebugger, project)
        }
    }

    fun uninstall(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val notifications = AdbNotificationService.instance
        val cleanPkg = packageName.trim()

        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            notifications.showInfo("App Actions", "Uninstalling $targetPkg from $serial...", project)

            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "uninstall", targetPkg)
            ).thenApply { res ->
                if (res.isSuccess && res.stdout.contains("Success")) {
                    notifications.showInfo("App Actions", "Successfully uninstalled $targetPkg", project)
                } else {
                    notifications.showError("App Actions", "Failed to uninstall $targetPkg:\n${res.fullOutput}", project)
                }
                res
            }
        }
    }

    fun openAppSettings(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val cleanPkg = packageName.trim()
        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "am", "start", "-a", "android.settings.APPLICATION_DETAILS_SETTINGS", "-d", "package:$targetPkg")
            )
        }
    }

    fun getAppMemoryInfo(serial: String, packageName: String, project: Project? = null): CompletableFuture<AdbCommandResult> {
        val cleanPkg = packageName.trim()
        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            AdbNotificationService.instance.showInfo("Memory Info", "Inspecting memory for $targetPkg...", project)
            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "dumpsys", "meminfo", targetPkg)
            )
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

    fun extractApk(serial: String, packageName: String, destDir: String, project: Project? = null): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        val cleanPkg = packageName.trim()

        return resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            notifications.showInfo("Extract APK", "Locating APK for $targetPkg...", project)

            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "pm", "path", targetPkg)
            ).thenCompose { res ->
                val match = Regex("""package:(/.*\.apk)""").find(res.stdout)
                if (match != null) {
                    val remoteApk = match.groupValues[1].trim()
                    val localApk = "$destDir/${targetPkg}_base.apk"
                    notifications.showInfo("Extract APK", "Pulling APK from $remoteApk...", project)

                    AdbCommandExecutor.instance.executeAsync(
                        listOf("-s", serial, "pull", remoteApk, localApk),
                        timeoutSeconds = AdbCommandExecutor.APK_TRANSFER_TIMEOUT_SECONDS
                    ).thenApply { pullRes ->
                        if (pullRes.isSuccess) {
                            notifications.showInfo("Extract APK", "APK extracted to $localApk", project)
                            true
                        } else {
                            notifications.showError("Extract APK Failed", pullRes.fullOutput, project)
                            false
                        }
                    }
                } else {
                    notifications.showError("Extract APK Failed", "Could not locate APK for $targetPkg on device.", project)
                    CompletableFuture.completedFuture(false)
                }
            }
        }
    }

    private fun isPackageInstalledSync(serial: String, packageName: String): Boolean {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return false
        val res = AdbCommandExecutor.instance.executeSync(
            listOf("-s", serial, "shell", "pm", "path", cleanPkg),
            timeoutSeconds = 3
        )
        return res.isSuccess && res.stdout.contains("package:")
    }

    /**
     * Resolves the target package by checking if the base package or any of its build variants
     * (e.g. .debug, .dev, or candidates from the Android Studio project) is actually installed on the device.
     */
    fun resolveInstalledPackageOrVariant(
        serial: String,
        targetPackage: String,
        project: Project? = null
    ): CompletableFuture<String?> {
        val clean = targetPackage.trim()
        if (clean.isEmpty()) return CompletableFuture.completedFuture(null)

        return isPackageInstalled(serial, clean).thenCompose { isInstalled ->
            if (isInstalled) {
                CompletableFuture.completedFuture(clean)
            } else {
                val projectCandidates = if (project != null) {
                    AndroidProjectPackageDetector.detect(project)?.candidatePackages ?: emptyList()
                } else {
                    emptyList()
                }

                val variants = (listOf(
                    "$clean.debug",
                    "$clean.dev",
                    "$clean.uat",
                    if (clean.endsWith(".debug")) clean.removeSuffix(".debug") else "",
                    if (clean.contains(".")) clean.substringBeforeLast(".") else ""
                ) + projectCandidates)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && it != clean }
                    .distinct()

                checkVariantsSequentially(serial, variants).thenApply { foundVariant ->
                    if (foundVariant != null) {
                        if (project != null) {
                            setProjectPackage(project, foundVariant)
                        } else {
                            AdbSettingsState.instance.lastSelectedPackage = foundVariant
                        }
                        AdbNotificationService.instance.showInfo(
                            "App Package Resolved",
                            "Resolved installed Android Studio app variant: $foundVariant (from $clean)",
                            project
                        )
                        foundVariant
                    } else {
                        null
                    }
                }
            }
        }
    }

    private fun checkVariantsSequentially(serial: String, variants: List<String>): CompletableFuture<String?> {
        if (variants.isEmpty()) return CompletableFuture.completedFuture(null)
        val head = variants.first()
        val tail = variants.drop(1)
        return isPackageInstalled(serial, head).thenCompose { installed ->
            if (installed) {
                CompletableFuture.completedFuture(head)
            } else {
                checkVariantsSequentially(serial, tail)
            }
        }
    }

    fun getProjectKey(project: Project?): String {
        if (project == null || project.isDisposed) return ""
        return project.basePath ?: project.projectFilePath ?: project.name
    }

    fun setProjectPackage(project: Project?, packageName: String) {
        val cleanPkg = packageName.trim()
        if (cleanPkg.isEmpty()) return
        val key = getProjectKey(project)
        if (key.isNotEmpty()) {
            AdbSettingsState.instance.setPackageForProject(key, cleanPkg)
        } else {
            AdbSettingsState.instance.lastSelectedPackage = cleanPkg
        }
    }

    /** Busca en segundo plano el paquete de la app del proyecto. Devuelve un texto vacío si no lo encuentra. */
    fun detectCurrentProjectPackage(
        project: Project?,
        serial: String? = null,
        forceRefresh: Boolean = false
    ): CompletableFuture<String> = CompletableFuture.supplyAsync(
        { findProjectPackage(project, serial, forceRefresh) },
        AppExecutorUtil.getAppExecutorService()
    )

    private fun findProjectPackage(project: Project?, serial: String?, forceRefresh: Boolean): String {
        val projectKey = getProjectKey(project)
        val targetSerial = serial ?: DeviceManagerService.instance.selectedDevice?.takeIf { it.isOnline }?.serial

        // 1. If not forcing refresh, check saved package for this specific project
        if (!forceRefresh && projectKey.isNotEmpty()) {
            val savedForProject = AdbSettingsState.instance.getPackageForProject(projectKey)
            if (!savedForProject.isNullOrBlank()) {
                if (targetSerial != null) {
                    if (isPackageInstalledSync(targetSerial, savedForProject)) {
                        return savedForProject
                    }
                } else {
                    return savedForProject
                }
            }
        }

        // 2. Live detection from open project (Android Studio model or project files)
        val detectedInfo = AndroidProjectPackageDetector.detect(project)
        if (detectedInfo != null) {
            val candidates = detectedInfo.candidatePackages
            // If device is online, check which candidate is actually installed on the device
            if (targetSerial != null && candidates.isNotEmpty()) {
                for (cand in candidates) {
                    if (isPackageInstalledSync(targetSerial, cand)) {
                        if (projectKey.isNotEmpty()) {
                            AdbSettingsState.instance.setPackageForProject(projectKey, cand)
                        } else {
                            AdbSettingsState.instance.lastSelectedPackage = cand
                        }
                        return cand
                    }
                }
            }

            // If none are installed yet on device, return the primary application package
            val primary = detectedInfo.primaryPackage
            if (primary.isNotBlank()) {
                if (projectKey.isNotEmpty()) {
                    AdbSettingsState.instance.setPackageForProject(projectKey, primary)
                } else {
                    AdbSettingsState.instance.lastSelectedPackage = primary
                }
                return primary
            }
        }

        // 3. Fallback: check saved project package
        if (projectKey.isNotEmpty()) {
            val saved = AdbSettingsState.instance.getPackageForProject(projectKey)
            if (!saved.isNullOrBlank()) return saved
        }

        // 4. Global fallback
        return AdbSettingsState.instance.lastSelectedPackage.trim()
    }

    companion object {
        val instance: AppActionService
            get() = ApplicationManager.getApplication().getService(AppActionService::class.java)
    }
}
