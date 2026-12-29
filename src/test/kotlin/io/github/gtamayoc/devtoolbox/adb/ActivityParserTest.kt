package io.github.gtamayoc.devtoolbox.adb

import io.github.gtamayoc.devtoolbox.adb.service.ActivityParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActivityParserTest {

    @Test
    fun testResolvedActivity() {
        assertEquals("$PACKAGE/.ui.Start\$Main", resolve("priority=0 match=0x108000 isDefault=true\n$PACKAGE/.ui.Start\$Main"))
    }

    @Test
    fun testResolvedActivityOfAnotherPackageIsDiscarded() {
        assertNull(resolve("priority=0 match=0x0\nandroid/com.android.internal.app.ResolverActivity"))
        assertNull(resolve("$PACKAGE.other/.MainActivity"))
        assertNull(resolve("No activity found"))
    }

    @Test
    fun testLauncherActivityInDumpsys() {
        assertEquals("$PACKAGE/.ui.StartActivity", ActivityParser.fromDumpsysPackage(DUMPSYS, PACKAGE))
    }

    @Test
    fun testMainActivityWithoutLauncherIconInDumpsys() {
        val output = DUMPSYS.replace("category.LAUNCHER", "category.HOME")
        assertEquals("$PACKAGE/.ReportActivity", ActivityParser.fromDumpsysPackage(output, PACKAGE))
    }

    @Test
    fun testReceiversAndOtherPackagesInDumpsysAreIgnored() {
        assertNull(ActivityParser.fromDumpsysPackage(DUMPSYS.replace("$PACKAGE/", "com.other/"), PACKAGE))
        assertNull(ActivityParser.fromDumpsysPackage(DUMPSYS.replace("Activity Resolver", "Receiver Resolver"), PACKAGE))
    }

    @Test
    fun testFocusedActivity() {
        val focused = "  mCurrentFocus=Window{1a2b3c u0 $PACKAGE/$PACKAGE.Main\$Inner}"
        assertEquals("$PACKAGE/$PACKAGE.Main\$Inner", ActivityParser.fromDumpsysWindow(focused))

        val withoutFocus = "  mCurrentFocus=null\n  mFocusedApp=ActivityRecord{4d5e6f u0 $PACKAGE/.MainActivity t12}"
        assertEquals("$PACKAGE/.MainActivity", ActivityParser.fromDumpsysWindow(withoutFocus))

        val android9 = "  mCurrentFocus=Window{1a2b3c u0 StatusBar}\n" +
                "  mFocusedApp=AppWindowToken{1a2b token=Token{3c4d ActivityRecord{5e6f u0 $PACKAGE/.Main\$Inner t12}}}"
        assertEquals("$PACKAGE/.Main\$Inner", ActivityParser.fromDumpsysWindow(android9))

        assertNull(ActivityParser.fromDumpsysWindow("  mCurrentFocus=null\n  mFocusedApp=null"))
    }

    private fun resolve(output: String) = ActivityParser.fromResolveActivity(output, PACKAGE)

    private companion object {
        const val PACKAGE = "com.example.app"

        val DUMPSYS = """
            Activity Resolver Table:
              Schemes:
                  shop:
                    2f1c7d $PACKAGE/.LinkActivity filter 3b2a
                      Action: "android.intent.action.VIEW"
                      Category: "android.intent.category.LAUNCHER"
              Non-Data Actions:
                  android.intent.action.MAIN:
                    a1b2c3 $PACKAGE/.ReportActivity filter d4e5
                      Action: "android.intent.action.MAIN"
                      Category: "android.intent.category.DEFAULT"
                    b2c3d4 $PACKAGE/.ui.StartActivity filter e5f6
                      Action: "android.intent.action.MAIN"
                      Category: "android.intent.category.LAUNCHER"

            Receiver Resolver Table:
              Non-Data Actions:
                  android.intent.action.MAIN:
                    c3d4e5 $PACKAGE/.BootReceiver filter f6a7
                      Action: "android.intent.action.MAIN"
                      Category: "android.intent.category.LAUNCHER"
        """.trimIndent()
    }
}
