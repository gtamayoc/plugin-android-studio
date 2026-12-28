package io.github.gtamayoc.devtoolbox.adb.service

/** Prepara texto para `adb shell input text`. */
internal object InputTextEncoder {

    /** Caracteres que `input text` no puede escribir: solo admite ASCII imprimible. */
    fun unsupportedCharacters(text: String): List<Char> = text.filter { it !in ' '..'~' }.toList().distinct()

    /**
     * Entre comillas simples el shell del dispositivo no interpreta nada, salvo la propia comilla simple, que se
     * cierra, se escapa y se vuelve a abrir. `input text` convierte `%s` en un espacio.
     */
    fun encode(text: String): String = "'" + text.replace(" ", "%s").replace("'", "'\\''") + "'"
}
