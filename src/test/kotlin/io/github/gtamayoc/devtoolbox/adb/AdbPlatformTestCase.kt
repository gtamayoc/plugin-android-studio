package io.github.gtamayoc.devtoolbox.adb

import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.InputValidator
import com.intellij.openapi.ui.TestDialog
import com.intellij.openapi.ui.TestDialogManager
import com.intellij.openapi.ui.TestInputDialog
import com.intellij.openapi.ui.popup.ListPopup
import com.intellij.openapi.ui.popup.ListPopupStep
import com.intellij.openapi.util.Disposer
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.testFramework.replaceService
import com.intellij.ui.UiInterceptors
import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.service.AdbCommandExecutor
import io.github.gtamayoc.devtoolbox.adb.service.AdbProcessRunner
import io.github.gtamayoc.devtoolbox.adb.service.AppActionService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.service.DeviceProbe
import io.github.gtamayoc.devtoolbox.adb.service.PortState
import io.github.gtamayoc.devtoolbox.adb.service.ProcessOutput
import io.github.gtamayoc.devtoolbox.adb.service.WirelessAdbManager
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.SwingUtilities

/** Test con los servicios reales del IDE, ajustes propios y un `adb` simulado que registra cada comando. */
abstract class AdbPlatformTestCase : BasePlatformTestCase() {

    internal data class Call(val adb: String, val args: List<String>, val timeoutSeconds: Long)

    private val calls = CopyOnWriteArrayList<Call>()

    protected val state = AdbSettingsState()
    protected val notifications = CopyOnWriteArrayList<Notification>()

    /** Mensajes de los diálogos mostrados. */
    protected val dialogs = CopyOnWriteArrayList<String>()

    @Volatile
    protected var ranOnUiThread = false

    /** Respuesta de `adb` para los argumentos recibidos. */
    @Volatile
    internal var respond: (List<String>) -> ProcessOutput = { ProcessOutput(0) }

    /** Red simulada: cómo responde cada puerto y cuál es el de depuración del dispositivo. */
    @Volatile
    internal var portState: (Int) -> PortState = { PortState.OPEN }

    @Volatile
    protected var debuggingPort: Int? = null

    override fun setUp() {
        super.setUp()
        disableRealAdb()
        AdbSettingsState.testInstance = state

        val runner = AdbProcessRunner { command, timeout ->
            val args = command.drop(1)
            calls += Call(command.first(), args, timeout)
            if (SwingUtilities.isEventDispatchThread()) ranOnUiThread = true
            respond(args)
        }
        val application = ApplicationManager.getApplication()
        application.replaceService(AdbCommandExecutor::class.java, AdbCommandExecutor({ "adb" }, runner), testRootDisposable)
        val devices = DeviceManagerService()
        Disposer.register(testRootDisposable, devices)
        application.replaceService(DeviceManagerService::class.java, devices, testRootDisposable)

        useWirelessManager(ideRestartMs = 0)

        val listener = object : Notifications {
            override fun notify(notification: Notification) {
                notifications += notification
            }
        }
        // Los avisos sin proyecto llegan por el canal de la aplicación.
        for (bus in listOf(project.messageBus, application.messageBus)) {
            bus.connect(testRootDisposable).subscribe(Notifications.TOPIC, listener)
        }
    }

    override fun tearDown() {
        TestDialogManager.setTestDialog(TestDialog.DEFAULT)
        TestDialogManager.setTestInputDialog(TestInputDialog.DEFAULT)
        AdbSettingsState.testInstance = null
        super.tearDown()
    }

    /** Usa la red simulada. [ideRestartMs] es lo que espera la reconexión automática. */
    protected fun useWirelessManager(ideRestartMs: Long) {
        val probe = object : DeviceProbe {
            override fun check(ip: String, port: Int) = portState(port)
            override fun findAdbPort(ip: String) = debuggingPort
        }
        ApplicationManager.getApplication()
            .replaceService(WirelessAdbManager::class.java, WirelessAdbManager(probe, ideRestartMs), testRootDisposable)
    }

    /** Simula un dispositivo con las apps [installed]. [answer] recibe el comando y puede sustituir su respuesta. */
    internal fun device(vararg installed: String, answer: (String) -> ProcessOutput? = { null }) {
        respond = { args ->
            val command = args.drop(2).joinToString(" ")
            answer(command) ?: when {
                args.first() == "devices" -> devicesOutput(SERIAL)
                "pm path" in command -> ProcessOutput(0, if (args.last() in installed) "package:/data/app/base.apk" else "")
                "list packages" in command -> ProcessOutput(0, installed.joinToString("\n") { "package:$it" })
                "resolve-activity" in command -> ProcessOutput(0, "priority=0 isDefault=true\n${args.last()}/.MainActivity")
                "pm clear" in command || "uninstall" in command -> ProcessOutput(0, "Success")
                else -> ProcessOutput(0)
            }
        }
    }

    protected fun savedPackage(): String? =
        state.getPackageForProject(AppActionService.instance.getProjectKey(project))

    /** Comandos enviados, sin las consultas de dispositivos. */
    internal fun commands(): List<Call> = calls.filter { it.args.firstOrNull() != "devices" }

    /** Comandos enviados al shell del dispositivo, sin `-s <serie> shell`. */
    protected fun shellCommands(): List<String> =
        commands().filter { it.args.getOrNull(2) == "shell" }.map { it.args.drop(3).joinToString(" ") }

    /** Comprueba que no se envió nada: un comando posterior garantiza que los anteriores ya se habrían registrado. */
    protected fun assertNoCommands() {
        await(AdbCommandExecutor.instance.executeAsync(listOf("version")))
        assertEquals(listOf(listOf("version")), commands().map { it.args })
        calls.clear()
    }

    /** Pulsa el botón con ese texto o, si solo tiene un icono, con esa descripción. */
    protected fun clickButton(parent: JComponent, text: String) =
        UIUtil.findComponentsOfType(parent, JButton::class.java).single { it.text == text || it.toolTipText == text }.doClick()

    /** Ejecuta [open] y devuelve el menú que abre. */
    protected fun menuOpenedBy(open: () -> Unit): ListPopup = openedBy(ListPopup::class.java, open)

    /** Ejecuta [open] y devuelve el diálogo que abre. */
    protected fun dialogOpenedBy(open: () -> Unit): DialogWrapper =
        openedBy(DialogWrapper::class.java, open).also { Disposer.register(testRootDisposable, it.disposable) }

    private fun <T : Any> openedBy(type: Class<T>, open: () -> Unit): T {
        lateinit var opened: T
        UiInterceptors.register(object : UiInterceptors.UiInterceptor<T>(type) {
            override fun doIntercept(component: T) {
                opened = component
            }
        })
        open()
        return opened
    }

    @Suppress("UNCHECKED_CAST")
    private val ListPopup.items get() = listStep as ListPopupStep<Any>

    protected fun ListPopup.texts(): List<String> = items.values.map(items::getTextFor)

    private fun ListPopup.item(text: String): Any = items.values.single { items.getTextFor(it) == text }

    /** Encabezado de la sección que empieza en la entrada [text], si tiene. */
    protected fun ListPopup.headerOf(text: String): String? = items.getSeparatorAbove(item(text))?.text

    /** Elige una entrada del menú, como haría el usuario. */
    protected fun ListPopup.choose(text: String) {
        items.onChosen(item(text), true)
        items.finalRunnable?.run()
    }

    protected fun deviceQueries(): Int = calls.count { it.args.firstOrNull() == "devices" }

    protected fun <T> await(future: CompletableFuture<T>): T {
        PlatformTestUtil.waitForFuture(future, 10_000)
        return future.get()
    }

    protected fun waitUntil(message: String, condition: () -> Boolean) =
        PlatformTestUtil.waitWithEventsDispatching(message, condition, 10)

    protected fun perform(action: AnAction) =
        action.actionPerformed(TestActionEvent.createTestEvent(action, SimpleDataContext.getProjectContext(project)))

    /** Responde a los diálogos con [answer], que recibe su mensaje. */
    protected fun answerDialogs(answer: (String) -> Int) {
        TestDialogManager.setTestDialog { message ->
            dialogs += message
            answer(message)
        }
    }

    /** Responde por orden a los diálogos que piden un texto. Null equivale a cancelar. */
    protected fun answerInputs(vararg answers: String?) {
        val pending = answers.toMutableList()
        TestDialogManager.setTestInputDialog(object : TestInputDialog {
            override fun show(message: String): String? = show(message, null)

            override fun show(message: String, validator: InputValidator?): String? {
                dialogs += message
                return pending.removeAt(0)
            }
        })
    }

    /** Texto de los avisos, con el título delante. */
    protected fun notices(): List<String> = notifications.map { "${it.title}: ${it.content}" }

    companion object {
        const val SERIAL = "emulator-5554"
        const val WIFI_SERIAL = "192.168.1.50:5555"
        const val PACKAGE = "com.example.app"

        /** Lo que devuelve un diálogo al cerrarlo. */
        const val CLOSED = -1

        private var realAdbDisabled = false

        /** El equipo puede tener un dispositivo conectado: entre un test y otro tampoco se debe llegar a él. */
        private fun disableRealAdb() {
            if (realAdbDisabled) return
            realAdbDisabled = true
            val application = ApplicationManager.getApplication()
            val disabled = AdbCommandExecutor({ null }, { _, _ -> error("adb is disabled in tests") })
            application.replaceService(AdbCommandExecutor::class.java, disabled, application)
        }

        internal fun devicesOutput(vararg serials: String) =
            ProcessOutput(0, "List of devices attached\n" + serials.joinToString("\n") { "$it device model:Pixel" })
    }
}
