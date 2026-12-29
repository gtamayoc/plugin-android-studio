package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture

/** Concede y revoca los permisos de una app, y comprueba el resultado en el dispositivo. */
@Service(Service.Level.APP)
class PermissionService {

    private enum class Change(val command: String, val progress: String, val done: String) {
        GRANT("grant", "Granting permissions to", "Granted %d permission(s) to"),
        REVOKE("revoke", "Revoking permissions of", "Revoked %d permission(s) of");

        fun pending(permissions: AppPermissions): List<String> = when (this) {
            GRANT -> permissions.requested - permissions.install - permissions.runtime
            REVOKE -> permissions.runtime.toList()
        }

        fun isApplied(permission: String, permissions: AppPermissions): Boolean = permission !in pending(permissions)
    }

    private enum class Status { APPLIED, SKIPPED, FAILED }

    private data class Outcome(val permission: String, val status: Status, val reason: String = "")

    /** Concede los permisos que pide la app y aún no tiene. Devuelve false si falla alguno. */
    fun grantAllPermissions(serial: String, packageName: String, project: Project? = null): CompletableFuture<Boolean> =
        onTargetApp(serial, packageName, project) { pkg -> change(Change.GRANT, serial, pkg, project) }

    /** Revoca los permisos de ejecución concedidos a la app. Devuelve false si falla alguno. */
    fun revokeAllPermissions(serial: String, packageName: String, project: Project? = null): CompletableFuture<Boolean> =
        onTargetApp(serial, packageName, project) { pkg -> change(Change.REVOKE, serial, pkg, project) }

    /** Revoca los permisos y reinicia la app. Si falla alguno, no la reinicia. */
    fun revokePermissionsAndRestart(serial: String, packageName: String, project: Project? = null): CompletableFuture<Boolean> =
        onTargetApp(serial, packageName, project) { pkg ->
            change(Change.REVOKE, serial, pkg, project).thenCompose { revoked ->
                if (!revoked) return@thenCompose completedFuture(false)
                AppActionService.instance.restartApp(serial, pkg, project = project).thenApply { it.isSuccess }
            }
        }

    private fun onTargetApp(
        serial: String,
        packageName: String,
        project: Project?,
        action: (pkg: String) -> CompletableFuture<Boolean>
    ): CompletableFuture<Boolean> =
        AppActionService.instance.findTargetApp(serial, packageName, project)
            .thenCompose { pkg -> if (pkg != null) action(pkg) else completedFuture(false) }

    private fun change(change: Change, serial: String, pkg: String, project: Project?): CompletableFuture<Boolean> {
        val notifications = AdbNotificationService.instance
        notifications.showInfo(TITLE, "${change.progress} $pkg...", project)

        return AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "shell", "dumpsys", "package", pkg))
            .thenCompose { result ->
                val permissions = PermissionParser.parse(result.stdout, pkg)
                if (permissions == null) {
                    notifications.showError(TITLE, "Could not read the permissions of $pkg:\n${result.fullOutput}", project)
                    return@thenCompose completedFuture(false)
                }
                val pending = change.pending(permissions)
                if (pending.isEmpty()) {
                    notifications.showInfo(TITLE, nothingToChange(change, pkg, permissions), project)
                    return@thenCompose completedFuture(true)
                }

                // Los nombres los elige el autor de la app: solo se envían al shell los que no puede interpretar.
                val (valid, invalid) = pending.partition(PERMISSION_NAME::matches)
                apply(change, serial, pkg, valid).thenApply { outcomes ->
                    notifyOutcomes(change, pkg, outcomes + invalid.map { Outcome(it, Status.SKIPPED) }, project)
                }
            }
    }

    private fun nothingToChange(change: Change, pkg: String, permissions: AppPermissions): String = when {
        permissions.requested.isEmpty() -> "$pkg does not request any permissions."
        change == Change.GRANT -> "$pkg already has all the permissions it requests."
        else -> "$pkg has no runtime permissions to revoke."
    }

    private fun apply(change: Change, serial: String, pkg: String, permissions: List<String>): CompletableFuture<List<Outcome>> =
        permissions.chunked(MAX_PER_CALL).fold(completedFuture(emptyList())) { previous, group ->
            previous.thenCompose { outcomes -> applyGroup(change, serial, pkg, group).thenApply { outcomes + it } }
        }

    /**
     * Cambia los permisos en una sola llamada, que termina con `dumpsys package`: `pm` no siempre indica si aplicó el
     * cambio. Una línea [MARK] precede a la salida de cada permiso y otra, sin nombre, al estado final.
     */
    private fun applyGroup(change: Change, serial: String, pkg: String, permissions: List<String>): CompletableFuture<List<Outcome>> {
        val script = "for p in ${permissions.joinToString(" ")}; do echo $MARK \$p; pm ${change.command} $pkg \$p 2>&1; done; " +
                "echo $MARK; dumpsys package $pkg"
        return AdbCommandExecutor.instance.executeAsync(listOf("-s", serial, "shell", script), TIMEOUT_SECONDS).thenApply { result ->
            val messages = result.stdout.split(MARK_LINE).associate { it.substringBefore('\n').trim() to it.substringAfter('\n', "") }
            val current = PermissionParser.parse(messages[""].orEmpty(), pkg)
            permissions.map { permission ->
                val message = messages[permission].orEmpty()
                when {
                    current == null -> Outcome(permission, Status.FAILED, result.stderr.ifBlank { NO_RESULT })
                    change.isApplied(permission, current) -> Outcome(permission, Status.APPLIED)
                    change == Change.GRANT && NOT_RUNTIME.any { it in message } -> Outcome(permission, Status.SKIPPED)
                    else -> Outcome(permission, Status.FAILED, reasonIn(message))
                }
            }
        }
    }

    private fun reasonIn(message: String): String =
        EXCEPTION_MESSAGE.find(message)?.groupValues?.get(1) ?: message.lines().firstOrNull(String::isNotBlank)?.trim() ?: NOT_APPLIED

    private fun notifyOutcomes(change: Change, pkg: String, outcomes: List<Outcome>, project: Project?): Boolean {
        val byStatus = outcomes.groupBy { it.status }
        val failed = byStatus[Status.FAILED].orEmpty()
        val lines = mutableListOf("${change.done.format(byStatus[Status.APPLIED].orEmpty().size)} $pkg.")
        byStatus[Status.SKIPPED]?.let { lines += "Skipped ${it.size} that are not runtime permissions." }
        if (failed.isNotEmpty()) {
            lines += "Failed ${failed.size}:"
            failed.groupBy({ it.reason }, { it.permission.removePrefix("android.permission.") })
                .mapTo(lines) { (reason, names) -> " \u2022 ${names.joinToString()}: $reason" }
        }

        val notifications = AdbNotificationService.instance
        val message = lines.joinToString("\n")
        if (failed.isEmpty()) notifications.showInfo(TITLE, message, project) else notifications.showError(TITLE, message, project)
        return failed.isEmpty()
    }

    companion object {
        private const val TITLE = "Permissions"

        /** Los dispositivos antiguos no admiten comandos de más de 4 KB. */
        private const val MAX_PER_CALL = 60
        private const val TIMEOUT_SECONDS = 60L

        private const val MARK = "@@"
        private val MARK_LINE = Regex("(?m)^$MARK")
        private val PERMISSION_NAME = Regex("[A-Za-z][A-Za-z0-9_.-]*")

        /** Mensajes de `pm grant` para los permisos que Android no permite conceder así. */
        private val NOT_RUNTIME = listOf("not a changeable permission type", "Unknown permission", "is managed by role")
        private val EXCEPTION_MESSAGE = Regex("""Exception: (.+)""")
        private const val NO_RESULT = "the device did not report the result"
        private const val NOT_APPLIED = "Android did not apply the change; the permission may be restricted or fixed by a policy"

        val instance: PermissionService
            get() = ApplicationManager.getApplication().getService(PermissionService::class.java)
    }
}
