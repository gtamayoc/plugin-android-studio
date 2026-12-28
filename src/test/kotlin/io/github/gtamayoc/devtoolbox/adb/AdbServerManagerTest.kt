package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.AdbServerManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket

class AdbServerManagerTest {

    @Test
    fun testOpenPortIsReportedAsRunning() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            assertTrue(AdbServerManager.isListening(server.localPort))
        }
    }

    @Test
    fun testClosedPortIsReportedAsStopped() {
        val freePort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        assertFalse(AdbServerManager.isListening(freePort))
    }

    @Test
    fun testServerPortFromEnvironment() {
        assertEquals(6000, AdbServerManager.serverPort("6000"))
        assertEquals(AdbServerManager.DEFAULT_PORT, AdbServerManager.serverPort(null))
        assertEquals(AdbServerManager.DEFAULT_PORT, AdbServerManager.serverPort("abc"))
        assertEquals(AdbServerManager.DEFAULT_PORT, AdbServerManager.serverPort("70000"))
    }
}
