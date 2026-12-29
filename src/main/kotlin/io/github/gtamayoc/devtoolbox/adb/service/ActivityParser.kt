package io.github.gtamayoc.devtoolbox.adb.service

/** Busca actividades, con el formato `paquete/actividad`, en la salida de los comandos de Android. */
internal object ActivityParser {

    private const val ACTION_MAIN = "Action: \"android.intent.action.MAIN\""
    private const val CATEGORY_LAUNCHER = "Category: \"android.intent.category.LAUNCHER\""

    private val filterLine = Regex("""^[0-9a-f]+ (\S+/\S+) filter\b""")
    private val focusPatterns = listOf(
        Regex("""mCurrentFocus=Window\{[^}\n]*\s([\w.]+/[^\s}]+)}"""),
        // Hasta Android 9 la actividad va dentro de AppWindowToken{... ActivityRecord{...}}.
        Regex("""mFocusedApp=.*?\s([\w.]+/[^\s}]+)""")
    )

    /**
     * Actividad que indica `cmd package resolve-activity --brief`. Se descarta si no es de [packageName]: con varios
     * iconos de inicio, Android devuelve su propio selector.
     */
    fun fromResolveActivity(output: String, packageName: String): String? =
        output.lineSequence().map(String::trim).lastOrNull { it.startsWith("$packageName/") && ' ' !in it }

    /** Primera actividad de [packageName] con icono de inicio en `dumpsys package` o, si no hay, la principal. */
    fun fromDumpsysPackage(output: String, packageName: String): String? {
        var activity: String? = null
        var isMain = false
        var firstMain: String? = null
        for (line in output.lineSequence().map(String::trim)) {
            val filter = filterLine.find(line)
            when {
                line.startsWith("Receiver Resolver Table:") -> break
                filter != null -> {
                    activity = filter.groupValues[1].takeIf { it.startsWith("$packageName/") }
                    isMain = false
                }
                line == ACTION_MAIN -> {
                    isMain = true
                    firstMain = firstMain ?: activity
                }
                line == CATEGORY_LAUNCHER && isMain && activity != null -> return activity
            }
        }
        return firstMain
    }

    /** Actividad en primer plano según `dumpsys window`. */
    fun fromDumpsysWindow(output: String): String? =
        focusPatterns.firstNotNullOfOrNull { it.find(output)?.groupValues?.get(1) }
}
