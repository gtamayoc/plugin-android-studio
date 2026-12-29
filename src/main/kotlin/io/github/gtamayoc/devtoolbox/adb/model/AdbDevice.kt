package io.github.gtamayoc.devtoolbox.adb.model

enum class DeviceState(val displayName: String) {
    ONLINE("device"),
    OFFLINE("offline"),
    UNAUTHORIZED("unauthorized"),
    NO_PERMISSIONS("no permissions"),
    UNKNOWN("unknown");

    companion object {
        fun fromString(value: String): DeviceState {
            val lower = value.trim().lowercase()
            return when {
                lower == "device" -> ONLINE
                lower == "offline" -> OFFLINE
                lower == "unauthorized" -> UNAUTHORIZED
                lower.contains("no permissions") -> NO_PERMISSIONS
                else -> UNKNOWN
            }
        }
    }
}

enum class ConnectionType(val displayName: String) {
    USB("USB"),
    WIFI("Wi-Fi");

    companion object {
        private val IP_AND_PORT = Regex("""(\d{1,3}\.){3}\d{1,3}:\d+""")

        /** Nombre que usa `adb` para los dispositivos que encuentra en la red con «Wireless debugging». */
        private const val WIRELESS_SERVICE = "._adb-tls-connect._tcp"

        fun fromSerial(serial: String): ConnectionType =
            if (IP_AND_PORT.matches(serial.trim()) || WIRELESS_SERVICE in serial) WIFI else USB
    }
}

data class AdbDevice(
    val serial: String,
    val state: DeviceState = DeviceState.UNKNOWN,
    val product: String = "",
    val model: String = "",
    val connectionType: ConnectionType = ConnectionType.fromSerial(serial)
) {
    val isOnline: Boolean
        get() = state == DeviceState.ONLINE

    val isWifi: Boolean
        get() = connectionType == ConnectionType.WIFI
}

data class AdbCommandResult(
    val command: List<String>,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val durationMs: Long
) {
    val isSuccess: Boolean
        get() = exitCode == 0

    /** Indica si el texto describe un error, aunque el código sea 0. Solo sirve para comandos que cambian algo. */
    val hasErrorText: Boolean
        get() = ERROR_TEXT.containsMatchIn(fullOutput)

    val fullOutput: String
        get() = buildString {
            if (stdout.isNotBlank()) append(stdout)
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(stderr)
            }
        }.trim()

    companion object {
        /** Formas en que `am`, `cmd`, `svc` y el shell del dispositivo describen un error. */
        private val ERROR_TEXT = Regex(
            """^Error\b|Exception(:| occurred|$)|^No shell command implementation|^Unknown command""" +
                    """|: (inaccessible or )?not found|operation failed""",
            RegexOption.MULTILINE
        )

        /** Resultado de una acción que no llegó a ejecutar `adb`. */
        fun notRun(reason: String) =
            AdbCommandResult(command = emptyList(), exitCode = -1, stdout = "", stderr = reason, durationMs = 0)
    }
}
