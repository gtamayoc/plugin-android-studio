package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.PortState
import io.github.gtamayoc.devtoolbox.adb.service.TcpDeviceProbe
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** Usa puertos reales del equipo. */
class TcpDeviceProbeTest {

    private val servers = mutableListOf<ServerSocket>()

    @After
    fun closeServers() = servers.forEach { it.close() }

    /** Abre un puerto que contesta [reply] a cada conexión después de recibir algo. */
    private fun listen(reply: String): Int {
        val server = ServerSocket(0, 8, InetAddress.getByName(IP)).also { servers += it }
        thread(isDaemon = true) {
            while (true) runCatching {
                server.accept().use {
                    it.getInputStream().read()
                    it.getOutputStream().write(reply.toByteArray())
                }
            }.onFailure { if (server.isClosed) return@thread }
        }
        return server.localPort
    }

    private fun closedPort(): Int = ServerSocket(0, 1, InetAddress.getByName(IP)).use { it.localPort }

    @Test
    fun openAndClosedPortsAreToldApart() {
        assertEquals(PortState.OPEN, TcpDeviceProbe.check(IP, listen("CNXN")))
        assertEquals(PortState.CLOSED, TcpDeviceProbe.check(IP, closedPort()))
    }

    @Test
    fun onlyAPortThatSpeaksAdbIsFound() {
        val closed = closedPort()
        val web = listen("HTTP/1.1 400")
        assertNull(TcpDeviceProbe.findAdbPort(IP, listOf(closed, web)))

        for (reply in listOf("STLS", "AUTH", "CNXN")) {
            val adb = listen(reply)
            assertEquals(adb, TcpDeviceProbe.findAdbPort(IP, listOf(closed, web, adb)))
        }
    }

    /** El puerto de `adb` está en el segundo grupo: no se llega a él si el primero agota el tiempo. */
    @Test
    fun searchStopsWhenItsTimeIsOver() {
        // Acepta la conexión, pero nunca contesta.
        val silent = ServerSocket(0, 8, InetAddress.getByName(IP)).also { servers += it }.localPort
        val adb = listen("CNXN")
        val closed = closedPort()
        val ports = listOf(silent) + List(1000) { closed } + adb

        assertEquals(adb, TcpDeviceProbe.findAdbPort(IP, ports))
        assertNull(TcpDeviceProbe.findAdbPort(IP, ports, timeoutMs = 1000))
    }

    private companion object {
        const val IP = "127.0.0.1"
    }
}
