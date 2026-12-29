package io.github.gtamayoc.devtoolbox.adb.service

import io.github.gtamayoc.devtoolbox.adb.model.AdbCommandResult
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.text.StringUtil

@Service(Service.Level.APP)
class AdbNotificationService {

    fun showInfo(title: String, message: String, project: Project? = null) =
        showNotification(title, message, NotificationType.INFORMATION, project)

    fun showWarning(title: String, message: String, project: Project? = null) =
        showNotification(title, message, NotificationType.WARNING, project)

    fun showError(title: String, message: String, project: Project? = null) =
        showNotification(title, message, NotificationType.ERROR, project)

    /** Avisa de si [result] tuvo éxito y lo devuelve. Al texto de [failure] se añade la salida del comando. */
    fun showResult(
        result: AdbCommandResult,
        title: String,
        success: String,
        failure: String,
        project: Project?
    ): AdbCommandResult {
        if (result.isSuccess) showInfo(title, success, project) else showError(title, "$failure:\n${result.fullOutput}", project)
        return result
    }

    private fun showNotification(title: String, message: String, type: NotificationType, project: Project?) {
        // El IDE interpreta el contenido como HTML, y la salida de `adb` puede contener `<`, `>` o `&`.
        val content = StringUtil.escapeXmlEntities(message).replace("\n", "<br>")
        NotificationGroupManager.getInstance().getNotificationGroup(GROUP_ID).createNotification(title, content, type).notify(project)
    }

    companion object {
        private const val GROUP_ID = "Dev Toolbelt"

        val instance: AdbNotificationService
            get() = ApplicationManager.getApplication().getService(AdbNotificationService::class.java)
    }
}
