package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project

@Service(Service.Level.APP)
class AdbNotificationService {

    private val notificationGroupId = "Dev Toolbox"

    fun showInfo(title: String, message: String, project: Project? = null) {
        showNotification(title, message, NotificationType.INFORMATION, project)
    }

    fun showWarning(title: String, message: String, project: Project? = null) {
        showNotification(title, message, NotificationType.WARNING, project)
    }

    fun showError(title: String, message: String, project: Project? = null) {
        showNotification(title, message, NotificationType.ERROR, project)
    }

    private fun showNotification(
        title: String,
        message: String,
        type: NotificationType,
        project: Project? = null
    ) {
        try {
            val group = NotificationGroupManager.getInstance().getNotificationGroup(notificationGroupId)
            group.createNotification(title, message, type).notify(project)
        } catch (_: Exception) {
            // Fallback for headless test environments
        }
    }

    companion object {
        val instance: AdbNotificationService
            get() = ApplicationManager.getApplication().getService(AdbNotificationService::class.java)
    }
}
