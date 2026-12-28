package io.github.gtamayoc.devtoolbox.adb

import com.intellij.util.ui.UIUtil
import io.github.gtamayoc.devtoolbox.adb.service.DeviceManagerService
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsConfigurable
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import javax.swing.JSpinner
import javax.swing.SpinnerNumberModel

class PollingSettingsTest : AdbPlatformTestCase() {

    private val state = AdbSettingsState()

    override fun setUp() {
        super.setUp()
        AdbSettingsState.testInstance = state
    }

    override fun tearDown() {
        AdbSettingsState.testInstance = null
        super.tearDown()
    }

    fun testNewIntervalIsAppliedWithoutRestart() {
        val devices = DeviceManagerService.instance
        devices.startPolling()
        assertEquals(AdbSettingsState.DEFAULT_POLLING_SECONDS.toLong(), devices.pollingSeconds)

        withSpinner { configurable, spinner ->
            spinner.value = 20
            assertTrue(configurable.isModified)
            configurable.apply()
            assertFalse(configurable.isModified)
        }

        assertEquals(20, state.pollingIntervalSeconds)
        assertEquals(20L, devices.pollingSeconds)
    }

    fun testSpinnerMinimumMatchesRealMinimum() {
        state.pollingIntervalSeconds = 1

        withSpinner { configurable, spinner ->
            assertEquals(AdbSettingsState.MIN_POLLING_SECONDS, (spinner.model as SpinnerNumberModel).minimum)
            assertEquals(AdbSettingsState.MIN_POLLING_SECONDS, spinner.value)
            assertFalse(configurable.isModified)
        }
    }

    private fun withSpinner(test: (AdbSettingsConfigurable, JSpinner) -> Unit) {
        val configurable = AdbSettingsConfigurable()
        try {
            val component = configurable.createComponent()
            test(configurable, UIUtil.findComponentsOfType(component, JSpinner::class.java).single())
        } finally {
            configurable.disposeUIResources()
        }
    }
}
