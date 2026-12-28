package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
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
