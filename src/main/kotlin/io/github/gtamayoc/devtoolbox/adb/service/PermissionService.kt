package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture

@Service(Service.Level.APP)
class PermissionService {

    /**
     * Extracts all permissions requested in the package manifest via dumpsys.
     */
    fun getRequestedPermissions(serial: String, packageName: String): CompletableFuture<List<String>> {
        return AdbCommandExecutor.instance.executeAsync(
            listOf("-s", serial, "shell", "dumpsys", "package", packageName.trim())
        ).thenApply { res ->
            val permissions = mutableListOf<String>()
            if (res.isSuccess) {
                var inRequestedSection = false
                for (line in res.stdout.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("requested permissions:")) {
                        inRequestedSection = true
                        continue
                    }
                    if (inRequestedSection) {
                        if (trimmed.startsWith("install permissions:") || trimmed.startsWith("runtime permissions:") || (trimmed.endsWith(":") && !trimmed.startsWith("android."))) {
                            break
                        }
                        val permMatch = Regex("""(android\.permission\.[A-Z0-9_]+)""").find(trimmed)
                        if (permMatch != null) {
                            permissions.add(permMatch.groupValues[1])
                        }
                    }
                }
            }
            permissions.distinct()
        }
    }

    /**
     * Grants all runtime permissions declared by the app.
     */
    fun grantAllPermissions(serial: String, packageName: String, project: Project? = null): CompletableFuture<Boolean> {
        val cleanPkg = packageName.trim()

        return AppActionService.instance.resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            val notifications = AdbNotificationService.instance
            notifications.showInfo("Permissions", "Granting permissions for $targetPkg...", project)

            getRequestedPermissions(serial, targetPkg).thenCompose { permissions ->
                if (permissions.isEmpty()) {
                    // If dumpsys didn't parse requested section, try pm grant on common dangerous permissions
                    val commonRuntimePerms = listOf(
                        "android.permission.ACCESS_FINE_LOCATION",
                        "android.permission.ACCESS_COARSE_LOCATION",
                        "android.permission.CAMERA",
                        "android.permission.RECORD_AUDIO",
                        "android.permission.READ_CONTACTS",
                        "android.permission.WRITE_CONTACTS",
                        "android.permission.READ_CALENDAR",
                        "android.permission.WRITE_CALENDAR",
                        "android.permission.READ_EXTERNAL_STORAGE",
                        "android.permission.WRITE_EXTERNAL_STORAGE",
                        "android.permission.READ_MEDIA_IMAGES",
                        "android.permission.READ_MEDIA_VIDEO",
                        "android.permission.READ_MEDIA_AUDIO",
                        "android.permission.POST_NOTIFICATIONS"
                    )
                    grantPermissionsList(serial, targetPkg, commonRuntimePerms, project)
                } else {
                    grantPermissionsList(serial, targetPkg, permissions, project)
                }
            }
        }
    }

    private fun grantPermissionsList(
        serial: String,
        packageName: String,
        permissions: List<String>,
        project: Project?
    ): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        var grantedCount = 0

        val futures = permissions.map { perm ->
            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "pm", "grant", packageName, perm)
            ).thenApply { res ->
                if (res.isSuccess && !res.stderr.contains("not a runtime permission") && !res.stdout.contains("Unknown permission")) {
                    grantedCount++
                }
            }
        }

        return CompletableFuture.allOf(*futures.toTypedArray()).thenApply {
            notifications.showInfo("Permissions", "Granted runtime permissions for $packageName ($grantedCount applied)", project)
            true
        }
    }

    /**
     * Revokes all granted runtime permissions for the app.
     */
    fun revokeAllPermissions(serial: String, packageName: String, project: Project? = null): CompletableFuture<Boolean> {
        val cleanPkg = packageName.trim()

        return AppActionService.instance.resolveInstalledPackageOrVariant(serial, cleanPkg, project).thenCompose { resolvedPkg ->
            val targetPkg = resolvedPkg ?: cleanPkg
            val notifications = AdbNotificationService.instance
            notifications.showInfo("Permissions", "Revoking permissions for $targetPkg...", project)

            // Try pm reset-permissions first
            AdbCommandExecutor.instance.executeAsync(
                listOf("-s", serial, "shell", "pm", "reset-permissions", "-p", targetPkg)
            ).thenCompose { res ->
                if (res.isSuccess) {
                    notifications.showInfo("Permissions", "Permissions reset for $targetPkg", project)
                    CompletableFuture.completedFuture(true)
                } else {
                    // Fallback: get requested permissions and revoke each
                    getRequestedPermissions(serial, targetPkg).thenCompose { permissions ->
                        val targets = if (permissions.isNotEmpty()) permissions else listOf(
                            "android.permission.ACCESS_FINE_LOCATION",
                            "android.permission.CAMERA",
                            "android.permission.RECORD_AUDIO",
                            "android.permission.READ_CONTACTS",
                            "android.permission.READ_EXTERNAL_STORAGE",
                            "android.permission.READ_MEDIA_IMAGES",
                            "android.permission.POST_NOTIFICATIONS"
                        )

                        val futures = targets.map { perm ->
                            AdbCommandExecutor.instance.executeAsync(
                                listOf("-s", serial, "shell", "pm", "revoke", targetPkg, perm)
                            )
                        }

                        CompletableFuture.allOf(*futures.toTypedArray()).thenApply {
                            notifications.showInfo("Permissions", "Revoked runtime permissions for $targetPkg", project)
                            true
                        }
                    }
                }
            }
        }
    }

    /**
     * Revokes permissions and restarts the app.
     */
    fun revokePermissionsAndRestart(serial: String, packageName: String, project: Project? = null): CompletableFuture<Boolean> {
        return revokeAllPermissions(serial, packageName, project).thenCompose {
            AppActionService.instance.restartApp(serial, packageName, withDebugger = false, project = project).thenApply {
                true
            }
        }
    }

    companion object {
        val instance: PermissionService
            get() = ApplicationManager.getApplication().getService(PermissionService::class.java)
    }
}
