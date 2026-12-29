package io.github.gtamayoc.devtoolbox.adb.service

/**
 * Entre comillas simples el shell del dispositivo no interpreta nada, salvo la propia comilla simple, que se cierra,
 * se escapa y se vuelve a abrir.
 */
internal fun shellQuote(text: String): String = "'" + text.replace("'", "'\\''") + "'"
