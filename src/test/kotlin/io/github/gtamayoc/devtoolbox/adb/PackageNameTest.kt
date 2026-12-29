package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.model.isValidPackageName
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageNameTest {

    @Test
    fun testValidNames() {
        for (name in listOf("com.example.app", "android", "com.example.App_2.debug", "a.b")) {
            assertTrue(name, isValidPackageName(name))
        }
    }

    @Test
    fun testInvalidNames() {
        val names = listOf(
            "com.example;reboot", "$(reboot)", "a|b", "com.example`reboot`", "com.example app", "com.example\nreboot",
            "", ".com", "com.", "com..example", "com.1app", "com._app", "com.señal", "com.example-app", "-w"
        )
        for (name in names) assertFalse(name, isValidPackageName(name))
    }
}
