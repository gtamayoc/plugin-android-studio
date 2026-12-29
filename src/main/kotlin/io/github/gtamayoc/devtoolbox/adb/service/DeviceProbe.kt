package io.github.gtamayoc.devtoolbox.adb.service

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.TimeUnit

/** Cómo responde un puerto: con CLOSED, el dispositivo está en la red pero ahí no escucha nadie. */
internal enum class PortState { OPEN, CLOSED, UNREACHABLE }

/** Consulta la red sin usar `adb`. Los tests lo sustituyen para no depender de ella. Sus funciones bloquean. */
internal interface DeviceProbe {

    fun check(ip: String, port: Int): PortState

    /** Busca el puerto de depuración de [ip]. Devuelve null si no hay ninguno. */
    fun findAdbPort(ip: String): Int?
}

internal object TcpDeviceProbe : DeviceProbe {

    private const val CONNECT_TIMEOUT_MS = 4000
    private const val PING_TIMEOUT_MS = 1500
    private const val REPLY_TIMEOUT_MS = 2000

    /** Puertos que se prueban a la vez y tiempo que se les da. Con 2000 a la vez, Windows rechaza parte de ellos. */
    private const val BATCH_SIZE = 800
    private const val BATCH_TIMEOUT_MS = 800L

    /** Límite de toda la búsqueda: un equipo que acepte conexiones en todos sus puertos la alargaría durante horas. */
    private const val SEARCH_TIMEOUT_MS = 60_000L

    /** El de `adb tcpip` y los que Android asigna al azar a «Wireless debugging», con los más habituales primero. */
    private val DEBUGGING_PORTS = listOf(5555) + (35000..45000) + (32768..34999) + (45001..60999)

    /** Respuestas de un dispositivo al saludo de `adb`. */
    private val ADB_REPLIES = setOf("CNXN", "AUTH", "STLS")

    override fun check(ip: String, port: Int): PortState {
        val address = InetSocketAddress(ip, port)
        try {
            Socket().use { it.connect(address, CONNECT_TIMEOUT_MS) }
            return PortState.OPEN
        } catch (e: IOException) {
            if ("refused" in e.message.orEmpty()) return PortState.CLOSED
        }
        // Algunos dispositivos no rechazan las conexiones a un puerto cerrado: las ignoran.
        val answers = try {
            address.address.isReachable(PING_TIMEOUT_MS)
        } catch (_: IOException) {
            false
        }
        return if (answers) PortState.CLOSED else PortState.UNREACHABLE
    }

    override fun findAdbPort(ip: String): Int? = findAdbPort(ip, DEBUGGING_PORTS)

    /** Se detiene al pasar [timeoutMs], después de terminar la comprobación en curso. */
    internal fun findAdbPort(ip: String, ports: List<Int>, timeoutMs: Long = SEARCH_TIMEOUT_MS): Int? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        fun isLate() = System.nanoTime() - deadline >= 0

        for (batch in ports.chunked(BATCH_SIZE)) {
            for (port in openPorts(ip, batch)) {
                if (isLate()) return null
                if (speaksAdb(ip, port)) return port
            }
            if (isLate()) return null
        }
        return null
    }

    private fun openPorts(ip: String, ports: List<Int>): List<Int> {
        val open = mutableListOf<Int>()
        val channels = mutableListOf<SocketChannel>()
        Selector.open().use { selector ->
            try {
                var pending = 0
                for (port in ports) {
                    val channel = SocketChannel.open().also { channels += it }
                    channel.configureBlocking(false)
                    try {
                        if (channel.connect(InetSocketAddress(ip, port))) open += port else {
                            channel.register(selector, SelectionKey.OP_CONNECT, port)
                            pending++
                        }
                    } catch (_: IOException) {
                        // Rechazado al momento: está cerrado.
                    }
                }
                val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BATCH_TIMEOUT_MS)
                while (pending > 0) {
                    val remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime())
                    if (remainingMs <= 0) break
                    selector.select(remainingMs)
                    for (key in selector.selectedKeys()) {
                        pending--
                        try {
                            if ((key.channel() as SocketChannel).finishConnect()) open += key.attachment() as Int
                        } catch (_: IOException) {
                            // Cerrado.
                        }
                        key.cancel()
                    }
                    selector.selectedKeys().clear()
                }
            } finally {
                channels.forEach { it.close() }
            }
        }
        return open
    }

    /** Saluda como `adb`: otro programa del dispositivo puede tener abierto un puerto del mismo rango. */
    private fun speaksAdb(ip: String, port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), REPLY_TIMEOUT_MS)
            socket.soTimeout = REPLY_TIMEOUT_MS
            socket.getOutputStream().write(hello())
            String(socket.getInputStream().readNBytes(4), Charsets.US_ASCII) in ADB_REPLIES
        }
    } catch (_: IOException) {
        false
    }

    /** Mensaje CNXN del protocolo ADB: orden, versión, tamaño máximo, longitud, suma de los datos y orden invertida. */
    private fun hello(): ByteArray {
        val data = "host::\u0000".toByteArray(Charsets.US_ASCII)
        val command = 0x4e584e43
        return ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(command).putInt(0x01000001).putInt(1 shl 20)
            .putInt(data.size).putInt(data.sumOf { it.toInt() }).putInt(command.inv())
            .put(data).array()
    }
}
