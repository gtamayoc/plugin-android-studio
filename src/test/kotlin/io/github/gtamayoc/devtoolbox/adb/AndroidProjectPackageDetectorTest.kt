package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.AndroidProjectPackageDetector
import io.github.gtamayoc.devtoolbox.adb.settings.AdbSettingsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AndroidProjectPackageDetectorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testDetectApplicationModuleKotlinDsl() {
        val root = tempFolder.newFolder("TestAppKotlin")
        val appDir = File(root, "app").apply { mkdirs() }
        val buildFile = File(appDir, "build.gradle.kts")
        buildFile.writeText(
            """
            plugins {
                alias(libs.plugins.android.application)
                alias(libs.plugins.kotlin.android)
            }
            android {
                namespace = "com.example.shopapp"
                defaultConfig {
                    applicationId = "com.example.shopapp"
                    minSdk = 26
                }
                buildTypes {
                    getByName("debug") {
                        applicationIdSuffix = ".debug"
                    }
                }
            }
            """.trimIndent()
        )

        val detected = AndroidProjectPackageDetector.detectFromProjectFiles(root)
        assertNotNull(detected)
        assertEquals("com.example.shopapp", detected!!.primaryPackage)
        assertTrue(detected.candidatePackages.contains("com.example.shopapp.debug"))
        assertTrue(detected.candidatePackages.contains("com.example.shopapp"))
    }

    @Test
    fun testCommentedLinesAreIgnored() {
        val root = tempFolder.newFolder("TestAppCommented")
        File(root, "app").apply { mkdirs() }.resolve("build.gradle").writeText(
            """
            apply plugin: 'com.android.application'
            android {
                defaultConfig {
                    // applicationId "com.example.old"
                    //applicationId = "com.example.older"
                    applicationId "com.example.current" // applicationId "com.example.next"
                }
            }
            """.trimIndent()
        )

        assertEquals("com.example.current", AndroidProjectPackageDetector.detectFromProjectFiles(root)!!.primaryPackage)
    }

    @Test
    fun testInvalidPackageNamesAreDiscarded() {
        val root = tempFolder.newFolder("TestAppMalicious")
        val buildFile = File(root, "app").apply { mkdirs() }.resolve("build.gradle")
        buildFile.writeText(
            """
            apply plugin: 'com.android.application'
            android {
                namespace 'com.example.shop'
                defaultConfig { applicationId "com.example;reboot" }
                buildTypes { debug { applicationIdSuffix ".$(reboot)" } }
            }
            """.trimIndent()
        )
        val detected = AndroidProjectPackageDetector.detectFromProjectFiles(root)!!
        assertEquals("com.example.shop", detected.primaryPackage)
        assertEquals(listOf("com.example.shop.debug", "com.example.shop"), detected.candidatePackages)

        buildFile.writeText("""android { defaultConfig { applicationId "a|b" } }""")
        File(root, "app/AndroidManifest.xml").writeText("""<manifest package="com.example`reboot`"/>""")
        assertNull(AndroidProjectPackageDetector.detectFromProjectFiles(root))
    }

    @Test
    fun testDetectApplicationModuleGroovyDsl() {
        val root = tempFolder.newFolder("TestAppGroovy")
        val appDir = File(root, "app").apply { mkdirs() }
        val buildFile = File(appDir, "build.gradle")
        buildFile.writeText(
            """
            apply plugin: 'com.android.application'
            android {
                namespace 'com.example.pos'
                defaultConfig {
                    applicationId "com.example.pos"
                    versionCode 1
                }
                buildTypes {
                    debug {
                        applicationIdSuffix ".dev"
                    }
                }
            }
            """.trimIndent()
        )

        val detected = AndroidProjectPackageDetector.detectFromProjectFiles(root)
        assertNotNull(detected)
        assertEquals("com.example.pos", detected!!.primaryPackage)
        assertTrue(detected.candidatePackages.contains("com.example.pos.dev"))
        assertTrue(detected.candidatePackages.contains("com.example.pos"))
    }

    @Test
    fun testPrioritizeAppModuleOverLibraryModule() {
        // Multi-module setup:
        // root/
        //   build.gradle.kts
        //   core/
        //     build.gradle.kts (library with namespace "com.example.core")
        //   app/
        //     build.gradle.kts (application with applicationId "com.example.shopapp")
        val root = tempFolder.newFolder("MultiModuleProject")
        File(root, "build.gradle.kts").writeText("// Root build file")

        val coreDir = File(root, "core").apply { mkdirs() }
        File(coreDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.library")
            }
            android {
                namespace = "com.example.core"
            }
            """.trimIndent()
        )

        val appDir = File(root, "app").apply { mkdirs() }
        File(appDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
            }
            android {
                namespace = "com.example.shopapp"
                defaultConfig {
                    applicationId = "com.example.shopapp"
                }
            }
            """.trimIndent()
        )

        val detected = AndroidProjectPackageDetector.detectFromProjectFiles(root)
        assertNotNull(detected)
        assertEquals("com.example.shopapp", detected!!.primaryPackage)
        assertTrue(detected.candidatePackages.contains("com.example.shopapp"))
        // Library module namespace should NOT be the primary package
        assertTrue(detected.primaryPackage != "com.example.core")
    }

    @Test
    fun testDetectAgp8NamespaceWhenApplicationIdOmitted() {
        val root = tempFolder.newFolder("Agp8Project")
        val appDir = File(root, "app").apply { mkdirs() }
        File(appDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("com.android.application")
            }
            android {
                namespace = "com.example.modernapp"
            }
            """.trimIndent()
        )

        val detected = AndroidProjectPackageDetector.detectFromProjectFiles(root)
        assertNotNull(detected)
        assertEquals("com.example.modernapp", detected!!.primaryPackage)
        assertTrue(detected.candidatePackages.contains("com.example.modernapp"))
        assertTrue(detected.candidatePackages.contains("com.example.modernapp.debug"))
    }

    @Test
    fun testPerProjectPackageIsolation() {
        val state = AdbSettingsState()
        state.setPackageForProject("C:/Projects/ProjectA", "com.company.projecta")
        state.setPackageForProject("C:/Projects/ProjectB", "com.company.projectb")

        assertEquals("com.company.projecta", state.getPackageForProject("C:/Projects/ProjectA"))
        assertEquals("com.company.projectb", state.getPackageForProject("C:/Projects/ProjectB"))
    }
}
