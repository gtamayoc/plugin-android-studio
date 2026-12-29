package io.github.gtamayoc.devtoolbox.adb.service

/** Permisos que pide una app y los que tiene concedidos: al instalarse ([install]) o al usarse ([runtime]). */
internal data class AppPermissions(val requested: List<String>, val install: Set<String>, val runtime: Set<String>)

/** Lee los permisos de una app en la salida de `dumpsys package`. */
internal object PermissionParser {

    private val grantedLine = Regex("""^\s*(\S+): granted=true\b""")

    /** Permisos de [packageName] en el usuario principal, el que usan `pm grant` y `pm revoke`. Null si no aparece. */
    fun parse(output: String, packageName: String): AppPermissions? {
        val app = output.lines().filter(String::isNotBlank).blockUnder("Package [$packageName]") ?: return null
        return AppPermissions(
            requested = app.blockUnder("requested permissions:").orEmpty().map { it.trim().substringBefore(':') }.distinct(),
            install = grantedIn(app.blockUnder("install permissions:")),
            runtime = grantedIn(app.blockUnder("User 0:")?.blockUnder("runtime permissions:"))
        )
    }

    private fun grantedIn(lines: List<String>?): Set<String> =
        lines.orEmpty().mapNotNull { grantedLine.find(it)?.groupValues?.get(1) }.toSet()

    /** Líneas que siguen a [header] con más sangría que él. */
    private fun List<String>.blockUnder(header: String): List<String>? {
        val start = indexOfFirst { it.trimStart().startsWith(header) }
        if (start < 0) return null
        return drop(start + 1).takeWhile { indentation(it) > indentation(this[start]) }
    }

    private fun indentation(line: String): Int = line.indexOfFirst { !it.isWhitespace() }
}
