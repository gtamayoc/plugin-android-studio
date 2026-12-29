package io.github.gtamayoc.devtoolbox.adb.service

/** Prepara texto para `adb shell input text`. */
internal object InputTextEncoder {

    /** Caracteres que `input text` no puede escribir: solo admite ASCII imprimible. */
    fun unsupportedCharacters(text: String): List<Char> = text.filter { it !in ' '..'~' }.toList().distinct()

    /**
     * Comando que escribe [text]. `input text` convierte siempre `%s` en un espacio, sin forma de evitarlo: para
     * escribir ese texto, el `%` y la `s` se envían en dos comandos.
     */
    fun command(text: String): String =
        text.split(PERCENT_S).joinToString(" && ") { part -> "input text ${shellQuote(part.replace(" ", "%s"))}" }

    /** Posición entre un `%` y una `s`. */
    private val PERCENT_S = Regex("(?<=%)(?=s)")
}
