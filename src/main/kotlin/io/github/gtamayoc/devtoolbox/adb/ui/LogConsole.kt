package io.github.gtamayoc.devtoolbox.adb.ui

import javax.swing.JTextArea

/** Escribe entradas en [area] y descarta las más antiguas al superar [maxEntries]. Se usa en el hilo de interfaz. */
internal class LogConsole(private val area: JTextArea, private val maxEntries: Int) {

    private val lengths = ArrayDeque<Int>()

    fun append(entry: String) {
        area.append("$entry\n")
        lengths.addLast(entry.length + 1)
        if (lengths.size > maxEntries) area.document.remove(0, lengths.removeFirst())
        area.caretPosition = area.document.length
    }

    fun clear() {
        area.text = ""
        lengths.clear()
    }
}
