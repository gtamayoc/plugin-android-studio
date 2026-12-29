package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.util.concurrent.CompletableFuture

private val LOG = Logger.getInstance("#io.github.gtamayoc.devtoolbox.adb")

/** Ejecuta [action] con el resultado en el hilo de interfaz, salvo que [project] se haya cerrado. */
internal fun <T> CompletableFuture<T>.thenOnUiThread(project: Project?, action: (T) -> Unit) {
    whenComplete { value, error ->
        if (error != null) {
            LOG.warn("ADB background task failed", error)
        } else {
            ApplicationManager.getApplication().invokeLater({ action(value) }, { project?.isDisposed == true })
        }
    }
}

/** Pide confirmación desde cualquier hilo. Cerrar el diálogo equivale a cancelar. */
internal fun confirmOnUiThread(
    project: Project?,
    title: String,
    message: String,
    confirmText: String
): CompletableFuture<Boolean> {
    val answer = CompletableFuture<Boolean>()
    ApplicationManager.getApplication().invokeLater {
        val confirmed = runCatching { project?.isDisposed != true && confirm(project, title, message, confirmText) }
        confirmed.fold(answer::complete, answer::completeExceptionally)
    }
    return answer
}

/** Pide confirmación en el hilo de interfaz. Cerrar el diálogo equivale a cancelar. */
internal fun confirm(project: Project?, title: String, message: String, confirmText: String): Boolean =
    Messages.showYesNoDialog(
        project, message, title, confirmText, Messages.getCancelButton(), Messages.getWarningIcon()
    ) == Messages.YES
