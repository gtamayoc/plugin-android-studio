package io.github.gtamayoc.devtoolbox.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionServiceTest {

    @Test
    fun testParseRequestedPermissionsFromDumpsys() {
        val dumpsysOutput = """
            Packages:
              Package [com.example.myapp] (6135ef0):
                userId=10189
                pkg=Package{86ad7f1 com.example.myapp}
                codePath=/data/app/~~.../com.example.myapp-...
                resourcePath=/data/app/~~.../com.example.myapp-...
                legacyNativeLibraryDir=/data/app/~~.../com.example.myapp-.../lib
                primaryCpuAbi=arm64-v8a
                requested permissions:
                  android.permission.INTERNET
                  android.permission.ACCESS_FINE_LOCATION
                  android.permission.ACCESS_COARSE_LOCATION
                  android.permission.CAMERA
                  android.permission.POST_NOTIFICATIONS
                install permissions:
                  android.permission.INTERNET: granted=true
                runtime permissions:
                  android.permission.CAMERA: granted=true
                  android.permission.ACCESS_FINE_LOCATION: granted=true
        """.trimIndent()

        val permissions = mutableListOf<String>()
        var inRequestedSection = false
        for (line in dumpsysOutput.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("requested permissions:")) {
                inRequestedSection = true
                continue
            }
            if (inRequestedSection) {
                if (trimmed.startsWith("install permissions:") || trimmed.startsWith("runtime permissions:")) {
                    break
                }
                val permMatch = Regex("""(android\.permission\.[A-Z0-9_]+)""").find(trimmed)
                if (permMatch != null) {
                    permissions.add(permMatch.groupValues[1])
                }
            }
        }

        assertEquals(5, permissions.size)
        assertTrue(permissions.contains("android.permission.INTERNET"))
        assertTrue(permissions.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(permissions.contains("android.permission.CAMERA"))
        assertTrue(permissions.contains("android.permission.POST_NOTIFICATIONS"))
    }
}
