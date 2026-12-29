package io.github.gtamayoc.devtoolbox.adb

import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.ui.components.JBTextArea
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbLogListener
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.ui.AdbToolsPanel
import io.github.gtamayoc.devtoolbox.adb.ui.LogConsole
import javax.swing.JTextArea

class ConsoleTest : AdbPlatformTestCase() {

    private val executor get() = AdbCommandExecutor.instance

    fun testPeriodicQueriesAreNotLogged() {
        run(periodic = true)
        assertTrue(history().isEmpty())

        run(periodic = false)
        assertEquals(1, history().size)
    }

    fun testRepeatedPeriodicFailureIsLoggedOnce() {
        respond = { ProcessOutput(1, "", "device offline") }
        repeat(3) { run(periodic = true) }
        assertEquals(listOf("> adb devices -l", "[STDERR] device offline"), history())

        respond = { ProcessOutput(0) }
        run(periodic = true)
        respond = { ProcessOutput(1, "", "device offline") }
        run(periodic = true)
        assertEquals("Tras recuperarse, un fallo nuevo se vuelve a mostrar", 4, history().size)
    }

    fun testHistoryKeepsTheLast500Entries() {
        repeat(510) { executor.log("entry $it") }

        assertEquals(500, history().size)
        assertEquals("entry 10", history().first())
        assertEquals("entry 509", history().last())

        executor.clearLogs()
        assertTrue(history().isEmpty())
    }

    fun testLongOutputIsShortenedOnlyInTheConsole() {
        val output = (1..350).joinToString("\n") { "line $it" }
        respond = { ProcessOutput(0, output) }

        assertEquals(output, run(periodic = false).stdout)

        val shown = history().last().lines()
        assertEquals("line 200", shown[199])
        assertEquals("... (150 more lines not shown)", shown[200])
        assertEquals(201, shown.size)
    }

    fun testConsoleDiscardsTheOldestEntries() {
        val area = JTextArea()
        val console = LogConsole(area, maxEntries = 3)
        listOf("one", "two\nlines", "three", "four").forEach(console::append)
        assertEquals("two\nlines\nthree\nfour\n", area.text)

        console.append("five")
        assertEquals("three\nfour\nfive\n", area.text)

        console.clear()
        console.append("six")
        assertEquals("six\n", area.text)
    }

    fun testPanelShowsPreviousAndNewEntriesOnceUntilItIsClosed() {
        executor.log("before")
        val panel = AdbToolsPanel(project)
        val area = UIUtil.findComponentsOfType(panel, JBTextArea::class.java).single()
        executor.log("after")
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertEquals(listOf("before", "after"), area.text.trim().lines().map { it.substringAfter("] ") })

        executor.log("pending")
        Disposer.dispose(panel)
        executor.log("closed")
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        assertFalse(area.text, "pending" in area.text || "closed" in area.text)
    }

    fun testClearLogsButtonEmptiesTheConsoleAndTheHistory() {
        executor.log("before")
        val panel = AdbToolsPanel(project).also { Disposer.register(testRootDisposable, it) }

        clickButton(panel, "Clear Logs")

        assertEquals("", UIUtil.findComponentsOfType(panel, JBTextArea::class.java).single().text)
        assertTrue(history().isEmpty())
    }

    fun testFailingListenerDoesNotStopTheOthers() {
        val received = mutableListOf<String>()
        executor.addLogListener { throw IllegalStateException("broken listener") }
        val listener = AdbLogListener { received += it }
        executor.addLogListener(listener)
        executor.log("one")
        executor.removeLogListener(listener)
        executor.log("two")

        assertEquals(1, received.size)
    }

    private fun run(periodic: Boolean) = await(executor.executeAsync(listOf("devices", "-l"), periodic = periodic))

    /** Entradas que recibe un panel al abrirse, sin la hora. */
    private fun history(): List<String> {
        val panel = AdbLogListener { }
        return executor.addLogListener(panel).map { it.substringAfter("] ") }.also { executor.removeLogListener(panel) }
    }
}
