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
        fun fromSerial(serial: String): ConnectionType {
            val ipPortRegex = Regex("""^(\d{1,3}\.){3}\d{1,3}:\d+$""")
            return if (ipPortRegex.matches(serial.trim())) WIFI else USB
        }
    }
}

data class AdbDevice(
    val serial: String,
    val state: DeviceState = DeviceState.UNKNOWN,
    val product: String = "",
    val model: String = "",
    val device: String = "",
    val transportId: String = "",
    val connectionType: ConnectionType = ConnectionType.fromSerial(serial)
) {
    val displayName: String
        get() {
            val modelName = if (model.isNotBlank()) model else if (product.isNotBlank()) product else "Device"
            val typeStr = connectionType.displayName
            return "$modelName [$serial] ($typeStr - ${state.displayName})"
        }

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

    val fullOutput: String
        get() = buildString {
            if (stdout.isNotBlank()) append(stdout)
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(stderr)
            }
        }.trim()
}
