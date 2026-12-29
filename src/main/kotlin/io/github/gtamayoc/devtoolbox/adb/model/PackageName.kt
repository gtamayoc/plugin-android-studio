package io.github.gtamayoc.devtoolbox.adb.model

private val PACKAGE_SEGMENT = Regex("[A-Za-z][A-Za-z0-9_]*")

/**
 * Comprueba un nombre de paquete con las reglas de Android. Es obligatorio antes de enviarlo a `adb shell`, que
 * interpretaría como comandos caracteres como `;`, `|` o `$`.
 */
fun isValidPackageName(name: String): Boolean = name.split('.').all(PACKAGE_SEGMENT::matches)
