package io.github.gtamayoc.devtoolbox.adb.service

import com.intellij.util.messages.Topic

/** Avisa del paquete elegido para un proyecto: el panel debe mostrar el mismo que usan los menús. */
fun interface ProjectPackageListener {

    fun onPackageChosen(previous: String, current: String)

    companion object {
        val TOPIC = Topic.create("ADB Target Package", ProjectPackageListener::class.java)
    }
}
